package io.github.leoemaxie.revenant.core.engine

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.detect.OverwriteDetector
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.text.ThreeWayMerge
import io.github.leoemaxie.revenant.core.text.isMeaningful
import io.github.leoemaxie.revenant.core.text.splitLines

/** Why a file was left out of a scan. */
enum class SkipReason {
    NOT_WATCHED,
    TOO_LARGE,
    NOT_TEXT,
}

/** What one scan saw and decided. */
data class ScanReport(
    val scannedAtMillis: Long,
    val baselined: List<VaultPath>,
    val unchanged: Int,
    val changed: List<VaultPath>,
    val newFindings: List<Finding>,
    val skipped: Map<VaultPath, SkipReason>,
) {
    /** Number of files that were read and compared. */
    val tracked: Int get() = baselined.size + unchanged + changed.size
}

/**
 * A ready to apply fix for a finding.
 *
 * @property restoreText the overwritten content, exactly as it was.
 * @property mergedText both versions combined by a three way merge, or null when no merge is
 * possible, for example because the file vanished.
 * @property mergeConflicts regions in [mergedText] the user must review.
 */
data class RestorePlan(
    val finding: Finding,
    val restoreText: String,
    val currentText: String?,
    val mergedText: String?,
    val mergeConflicts: Int,
)

/**
 * The entry point to Revenant's shared logic: feed it what a platform read from disk, and it records
 * history, detects silent overwrites and prepares restores.
 *
 * The engine never reads or writes files itself. Platform code reads files into [ObservedFile]
 * values, and writes back the text from a [RestorePlan] when the user asks for it. This keeps all
 * decisions in common code that runs and is tested identically on every target.
 *
 * Not thread safe: use one engine from one coroutine or thread at a time.
 */
class RevenantEngine(
    val store: RevisionStore,
    private val policy: DetectionPolicy = DetectionPolicy(),
) {
    private val detector = OverwriteDetector(policy)

    /** Hashes of content Revenant wrote itself, so writing a restore is not reported as a loss. */
    private val expectedWrites = HashMap<VaultPath, ContentHash>()

    /**
     * Records one complete listing of the vault taken at [nowMillis].
     *
     * [files] must contain every file currently in the vault. A tracked file that is absent is
     * reported as vanished once, and tracked again if it comes back.
     */
    fun scan(
        files: List<ObservedFile>,
        nowMillis: Long,
    ): ScanReport {
        val baselined = ArrayList<VaultPath>()
        val changed = ArrayList<VaultPath>()
        val findings = ArrayList<Finding>()
        val skipped = LinkedHashMap<VaultPath, SkipReason>()
        val seen = HashSet<VaultPath>()
        var unchanged = 0

        for (file in files.sortedBy { it.path }) {
            val text =
                when (val reason = admit(file)) {
                    null -> {
                        decodeText(file.bytes)
                    }

                    else -> {
                        skipped[file.path] = reason
                        continue
                    }
                }
            if (text == null) {
                skipped[file.path] = SkipReason.NOT_TEXT
                continue
            }
            seen += file.path
            store.setMissing(file.path, false)

            val revision = Revision.create(file.path, text, nowMillis, file.modifiedAtMillis)
            val history = store.history(file.path)
            when {
                history.isEmpty() -> {
                    store.append(revision)
                    baselined += file.path
                }

                history.last().hash == revision.hash -> {
                    if (expectedWrites[file.path] == revision.hash) expectedWrites.remove(file.path)
                    unchanged++
                }

                else -> {
                    val expected = expectedWrites.remove(file.path)
                    val finding = if (expected == revision.hash) null else detector.inspect(history, revision)
                    store.append(revision)
                    changed += file.path
                    finding?.let {
                        store.putFinding(it)
                        findings += it
                    }
                }
            }
        }

        for (path in store.trackedPaths()) {
            if (path in seen || path in skipped || store.isMissing(path)) continue
            store.setMissing(path, true)
            vanishedFinding(path, nowMillis)?.let {
                store.putFinding(it)
                findings += it
            }
        }

        return ScanReport(nowMillis, baselined, unchanged, changed, findings, skipped)
    }

    /** Builds the restore and merge options for the finding with [findingId]. */
    fun plan(findingId: String): RestorePlan? {
        val finding = store.finding(findingId) ?: return null
        val overwritten = store.revision(finding.path, finding.overwrittenRevisionId) ?: return null
        val current = if (store.isMissing(finding.path)) null else store.latest(finding.path)
        val base = finding.baseRevisionId?.let { store.revision(finding.path, it) }

        val merge =
            current?.let {
                ThreeWayMerge.merge(
                    base = splitLines(base?.text.orEmpty()),
                    ours = splitLines(overwritten.text),
                    theirs = splitLines(it.text),
                )
            }
        return RestorePlan(
            finding = finding,
            restoreText = overwritten.text,
            currentText = current?.text,
            mergedText = merge?.text,
            mergeConflicts = merge?.conflicts ?: 0,
        )
    }

    /**
     * Tells the engine the platform is about to write [text] to [path] to resolve a finding, and
     * marks the finding with [status]. The next scan treats that content as intentional.
     */
    fun resolve(
        findingId: String,
        status: FindingStatus,
        writtenText: String?,
    ): Finding? {
        val finding = store.updateStatus(findingId, status) ?: return null
        if (writtenText != null) expectedWrites[finding.path] = ContentHash.of(writtenText)
        return finding
    }

    private fun admit(file: ObservedFile): SkipReason? =
        when {
            !policy.watches(file.path) -> SkipReason.NOT_WATCHED
            file.bytes.size > policy.maxFileBytes -> SkipReason.TOO_LARGE
            else -> null
        }

    private fun decodeText(bytes: ByteArray): String? =
        try {
            bytes.decodeToString(throwOnInvalidSequence = true).takeUnless { '\u0000' in it }
        } catch (_: CharacterCodingException) {
            null
        }

    private fun vanishedFinding(
        path: VaultPath,
        nowMillis: Long,
    ): Finding? {
        val last = store.latest(path) ?: return null
        val lines = splitLines(last.text).filter { it.isMeaningful() }
        return Finding(
            id = "${path.value}#vanished-$nowMillis",
            path = path,
            kind = FindingKind.VANISHED,
            severity = if (lines.isEmpty()) Severity.LOW else Severity.MEDIUM,
            detectedAtMillis = nowMillis,
            overwrittenRevisionId = last.id,
            incomingRevisionId = null,
            baseRevisionId = null,
            signals = listOf(Signal.Vanished),
            lostLines = lines,
        )
    }
}
