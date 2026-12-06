package io.github.leoemaxie.revenant.core.engine

import io.github.leoemaxie.revenant.core.canary.CanaryLedger
import io.github.leoemaxie.revenant.core.canary.CanaryReport
import io.github.leoemaxie.revenant.core.detect.ConflictCopies
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.detect.OverwriteDetector
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.UnchangedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.ExpectedChange
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.text.Edit
import io.github.leoemaxie.revenant.core.text.Hunk
import io.github.leoemaxie.revenant.core.text.Hunks
import io.github.leoemaxie.revenant.core.text.LineDiff
import io.github.leoemaxie.revenant.core.text.ThreeWayMerge
import io.github.leoemaxie.revenant.core.text.isMeaningful
import io.github.leoemaxie.revenant.core.text.multisetMinus
import io.github.leoemaxie.revenant.core.text.similarity
import io.github.leoemaxie.revenant.core.text.splitLines

/** Why a file was left out of a scan. */
enum class SkipReason {
    NOT_WATCHED,
    TOO_LARGE,
    NOT_TEXT,
}

/**
 * Lines that disappeared from one note and turned up in others during the same scan, so no
 * finding was raised.
 */
data class MovedText(
    val from: VaultPath,
    val to: List<VaultPath>,
    val lines: Int,
)

/**
 * What one scan saw and decided.
 *
 * @property renamed notes recognised as renamed or moved, from old path to new path.
 * @property movedText losses dropped because every lost line turned up in another note.
 * @property needsFullRead files the platform skipped as unchanged that the engine does not know;
 * the platform should read every file on the next scan.
 * @property expectedDeletes files Revenant deleted itself and stopped tracking.
 * @property droppedExpectations expected changes that were never seen and expired.
 * @property resolved findings the engine resolved by itself, for example a vanished note found
 * under a new name.
 */
data class ScanReport(
    val scannedAtMillis: Long,
    val baselined: List<VaultPath>,
    val unchanged: Int,
    val changed: List<VaultPath>,
    val newFindings: List<Finding>,
    val skipped: Map<VaultPath, SkipReason>,
    val renamed: Map<VaultPath, VaultPath> = emptyMap(),
    val movedText: List<MovedText> = emptyList(),
    val needsFullRead: List<VaultPath> = emptyList(),
    val expectedDeletes: List<VaultPath> = emptyList(),
    val droppedExpectations: List<ExpectedChange> = emptyList(),
    val resolved: List<Finding> = emptyList(),
) {
    /** Number of files that were read and compared. */
    val tracked: Int get() = baselined.size + unchanged + changed.size
}

/**
 * A ready to apply fix for a finding.
 *
 * @property restoreText the overwritten content, exactly as it was. For a conflict copy, the
 * copy's content. Empty when nothing can be restored.
 * @property currentText the content now in the vault, or null when the file is gone.
 * @property mergedText both versions combined by a three way merge, or null when no merge is
 * possible, for example because the file vanished.
 * @property mergeConflicts regions in [mergedText] the user must review.
 * @property deletePath a file the fix removes, the conflict copy.
 * @property options the fixes that make sense for this finding. Empty when the finding can only
 * be dismissed.
 * @property hunks blocks the user can bring back one by one.
 * @property currentOnlyLines for a conflict copy, meaningful lines only in the original.
 */
data class RestorePlan(
    val finding: Finding,
    val restoreText: String,
    val currentText: String?,
    val mergedText: String?,
    val mergeConflicts: Int,
    val deletePath: VaultPath? = null,
    val options: List<Fix> = emptyList(),
    val hunks: List<Hunk> = emptyList(),
    val currentOnlyLines: List<String> = emptyList(),
)

/**
 * One stored version of a note, for the file timeline.
 *
 * @property addedLines meaningful lines added compared with the previous stored version.
 * @property removedLines meaningful lines removed compared with the previous stored version.
 * @property findingIds findings raised at this version.
 */
data class TimelineEntry(
    val revision: Revision,
    val addedLines: Int,
    val removedLines: Int,
    val findingIds: List<String>,
)

/**
 * The entry point to Revenant's shared logic: feed it what a platform read from disk, and it records
 * history, detects silent overwrites and prepares restores.
 *
 * The engine never reads or writes files itself. Platform code reads files into [ObservedFile]
 * values, and performs the [FixAction]s the engine prepares. This keeps all decisions in common code
 * that runs and is tested identically on every target.
 *
 * Not thread safe: use one engine from one coroutine or thread at a time.
 */
class RevenantEngine(
    val store: RevisionStore,
    private val policy: DetectionPolicy = DetectionPolicy(),
) {
    private val detector = OverwriteDetector(policy)

    /** The paths changed in the last few scans, newest last, for rollback suspects. Not persisted. */
    private val recentChanges = ArrayDeque<List<VaultPath>>()
    private val suspects = HashMap<String, List<VaultPath>>()

    /**
     * Records one complete listing of the vault taken at [nowMillis].
     *
     * [files] must contain every file currently in the vault that the platform read, and
     * [unchanged] every file it skipped because its size and modified time did not change. A
     * tracked file that is in neither list is reported as vanished once, unless it was renamed or
     * Revenant deleted it itself, and is tracked again if it comes back.
     */
    fun scan(
        files: List<ObservedFile>,
        nowMillis: Long,
        unchanged: List<UnchangedFile> = emptyList(),
    ): ScanReport {
        val firstScan = store.trackedPaths().isEmpty()
        val baselined = ArrayList<Revision>()
        val changed = ArrayList<VaultPath>()
        val candidates = ArrayList<Finding>()
        val resolved = ArrayList<Finding>()
        val addedByPath = LinkedHashMap<VaultPath, List<String>>()
        val skipped = LinkedHashMap<VaultPath, SkipReason>()
        val seen = HashSet<VaultPath>()
        val needsFullRead = ArrayList<VaultPath>()
        var unchangedCount = 0

        for (file in files.sortedBy { it.path }) {
            val reason = admit(file)
            if (reason != null) {
                skipped[file.path] = reason
                continue
            }
            val text = decodeText(file.bytes)
            if (text == null) {
                skipped[file.path] = SkipReason.NOT_TEXT
                continue
            }
            seen += file.path
            val wasMissing = store.isMissing(file.path)
            store.setMissing(file.path, false)

            val revision = Revision.create(file.path, text, nowMillis, file.modifiedAtMillis)
            val history = store.history(file.path)
            val expected = store.expectation(file.path)
            val expectedHere = expected is ExpectedChange.Write && expected.hash == revision.hash
            when {
                history.isEmpty() -> {
                    store.append(revision)
                    baselined += revision
                    if (expectedHere) store.clearExpectation(file.path)
                }

                history.last().hash == revision.hash -> {
                    if (expectedHere) store.clearExpectation(file.path)
                    if (wasMissing) resolved += resolveReturnedNote(file.path, nowMillis)
                    unchangedCount++
                }

                else -> {
                    if (expected is ExpectedChange.Write) store.clearExpectation(file.path)
                    val inspection = if (expectedHere) null else detector.examine(history, revision)
                    store.append(revision)
                    changed += file.path
                    if (inspection != null) {
                        addedByPath[file.path] = inspection.addedLines
                        inspection.finding?.let { candidates += it }
                    }
                }
            }
        }

        for (entry in unchanged.sortedBy { it.path }) {
            if (entry.path in seen || entry.path in skipped) continue
            if (!policy.watches(entry.path)) {
                skipped[entry.path] = SkipReason.NOT_WATCHED
                continue
            }
            if (store.history(entry.path).isNotEmpty() && !store.isMissing(entry.path)) {
                seen += entry.path
                unchangedCount++
            } else {
                needsFullRead += entry.path
            }
        }

        val vanishing =
            store.trackedPaths().filter { path ->
                path !in seen && path !in skipped && !store.isMissing(path) && policy.watches(path) &&
                    path !in needsFullRead
            }
        val baselineByHash = baselined.groupBy { it.hash }
        val vanishingByHash = vanishing.groupBy { store.latest(it)?.hash }
        val renamed = LinkedHashMap<VaultPath, VaultPath>()
        val expectedDeletes = ArrayList<VaultPath>()
        val gone = ArrayList<VaultPath>()
        // Notes whose exact content reappeared under several new paths. The rename is ambiguous,
        // so the vanished finding stands and is not explained away as moved text.
        val ambiguousRenames = HashSet<VaultPath>()

        for (path in vanishing) {
            val latest = store.latest(path) ?: continue
            if (store.expectation(path) is ExpectedChange.Delete) {
                store.clearExpectation(path)
                store.forget(path)
                expectedDeletes += path
                continue
            }
            val targets = baselineByHash[latest.hash].orEmpty()
            if (targets.size == 1 && vanishingByHash[latest.hash]?.size == 1) {
                val to = targets.single().path
                store.rename(path, to)
                renamed[path] = to
                continue
            }
            if (targets.isNotEmpty()) ambiguousRenames += path
            store.setMissing(path, true)
            gone += path
            if (isConflictCopyOfOpenFinding(path)) continue
            candidates += vanishedFinding(latest, nowMillis)
        }

        resolved += renameAcrossScans(baselined, renamed, nowMillis)

        val fresh = baselined.filter { it.path !in renamed.values }
        for (revision in fresh) conflictFinding(revision, firstScan, nowMillis)?.let { candidates += it }
        val copies = candidates.filter { it.kind == FindingKind.CONFLICT_COPY }.mapNotNull { it.relatedPath }.toSet()
        for (revision in fresh) {
            if (revision.path !in
                copies
            ) {
                addedByPath[revision.path] = splitLines(revision.text).filter { it.isMeaningful() }
            }
        }

        val moves = ArrayList<MovedText>()
        val kept = applyMovedText(candidates, addedByPath, ambiguousRenames, moves)
        val findings = kept.sortedWith(compareBy<Finding> { it.path }.thenBy { it.id })
        findings.forEach(store::putFinding)

        val dropped = store.ageExpectations(policy.expectationTtlScans)

        recentChanges.addLast(changed + gone)
        while (recentChanges.size > SUSPECT_SCANS) recentChanges.removeFirst()

        return ScanReport(
            scannedAtMillis = nowMillis,
            baselined = fresh.map { it.path },
            unchanged = unchangedCount,
            changed = changed,
            newFindings = findings,
            skipped = skipped,
            renamed = renamed,
            movedText = moves,
            needsFullRead = needsFullRead,
            expectedDeletes = expectedDeletes,
            droppedExpectations = dropped,
            resolved = resolved,
        )
    }

    /** Builds the restore and merge options for the finding with [findingId]. */
    fun plan(findingId: String): RestorePlan? {
        val finding = store.finding(findingId) ?: return null
        return when (finding.kind) {
            FindingKind.SYNC_ROLLBACK -> RestorePlan(finding, "", null, null, 0)
            FindingKind.CONFLICT_COPY -> conflictPlan(finding)
            else -> ordinaryPlan(finding)
        }
    }

    /**
     * Works out exactly what [choice] would change for the finding with [findingId], without
     * changing anything. Returns null when the choice does not apply to the finding.
     */
    fun prepare(
        findingId: String,
        choice: FixChoice,
        nowMillis: Long,
    ): FixAction? {
        val plan = plan(findingId) ?: return null
        if (choice.fix !in plan.options) return null
        val finding = plan.finding
        return when (choice) {
            FixChoice.Restore -> {
                FixAction(
                    finding,
                    finding.path,
                    plan.restoreText,
                    null,
                    Resolution(ResolutionReason.RESTORED, null, nowMillis),
                )
            }

            FixChoice.Merge -> {
                val merged = plan.mergedText ?: return null
                val note = if (plan.mergeConflicts > 0) "${plan.mergeConflicts} regions marked for review" else null
                if (finding.kind == FindingKind.CONFLICT_COPY) {
                    FixAction(
                        finding,
                        finding.path,
                        merged,
                        plan.deletePath,
                        Resolution(ResolutionReason.CONFLICT_MERGED, note, nowMillis),
                    )
                } else {
                    FixAction(finding, finding.path, merged, null, Resolution(ResolutionReason.MERGED, note, nowMillis))
                }
            }

            is FixChoice.Partial -> {
                val current = plan.currentText ?: return null
                val selected = choice.selected.filter { it in plan.hunks.indices }.toSet()
                if (selected.isEmpty()) return null
                val trailing = if (current.isEmpty()) plan.restoreText.endsWith('\n') else current.endsWith('\n')
                val text = Hunks.apply(splitLines(current), plan.hunks, selected, trailing)
                val note = "${selected.size} of ${plan.hunks.size} blocks brought back"
                FixAction(
                    finding,
                    finding.path,
                    text,
                    null,
                    Resolution(ResolutionReason.PARTIAL_RESTORE, note, nowMillis),
                )
            }

            FixChoice.KeepOriginal -> {
                FixAction(
                    finding,
                    null,
                    null,
                    plan.deletePath,
                    Resolution(ResolutionReason.KEPT_ORIGINAL, null, nowMillis),
                )
            }

            FixChoice.KeepCopy -> {
                FixAction(
                    finding,
                    finding.path,
                    plan.restoreText,
                    plan.deletePath,
                    Resolution(ResolutionReason.KEPT_COPY, null, nowMillis),
                )
            }
        }
    }

    /**
     * Registers the changes in [action] as expected and resolves its finding. Call this before
     * writing or deleting anything, so a scan that runs in between does not report Revenant's own
     * change as a loss.
     */
    fun commit(action: FixAction): Finding? {
        val path = action.writePath
        val text = action.writeText
        if (path != null && text != null) store.expect(ExpectedChange.Write(path, ContentHash.of(text)))
        action.deletePath?.let { store.expect(ExpectedChange.Delete(it)) }
        return store.resolveFinding(action.finding.id, action.resolution)
    }

    /** Undoes [commit] after the write failed: forgets the expectations and reopens the finding. */
    fun writeFailed(action: FixAction): Finding? {
        action.writePath?.let(store::clearExpectation)
        action.deletePath?.let(store::clearExpectation)
        return store.resolveFinding(action.finding.id, null, FindingStatus.OPEN)
    }

    /** Forgets the expected delete in [action] after the delete failed. The finding stays resolved. */
    fun deleteFailed(action: FixAction) {
        action.deletePath?.let(store::clearExpectation)
    }

    /** Resolves a finding without changing any file, for example a dismissal with a reason. */
    fun dismiss(
        findingId: String,
        resolution: Resolution,
    ): Finding? = store.resolveFinding(findingId, resolution)

    /**
     * Reopens a dismissed finding. Returns null when the finding is unknown or its fix wrote to the
     * vault, because a written fix cannot be undone this way.
     */
    fun reopen(findingId: String): Finding? {
        val finding = store.finding(findingId) ?: return null
        val reason = finding.resolution?.reason
        val undoable = if (reason == null) finding.status == FindingStatus.DISMISSED else reason.undoable
        if (!undoable) return null
        return store.resolveFinding(findingId, null, FindingStatus.OPEN)
    }

    /**
     * Tells the engine the platform is about to write [writtenText] to the finding's file, and
     * marks the finding with [status]. The next scan treats that content as intentional.
     * [FindingStatus.OPEN] reopens the finding and forgets the expected write.
     */
    fun resolve(
        findingId: String,
        status: FindingStatus,
        writtenText: String?,
        resolution: Resolution? = null,
    ): Finding? {
        val finding = store.finding(findingId) ?: return null
        if (status == FindingStatus.OPEN) {
            if (store.expectation(finding.path) is ExpectedChange.Write) store.clearExpectation(finding.path)
            return store.resolveFinding(findingId, null, FindingStatus.OPEN)
        }
        if (writtenText != null) store.expect(ExpectedChange.Write(finding.path, ContentHash.of(writtenText)))
        return store.resolveFinding(findingId, resolution, status)
    }

    /** Registers that the platform is about to delete [path], so its absence is not reported. */
    fun expectDelete(path: VaultPath) {
        store.expect(ExpectedChange.Delete(path))
    }

    /** Registers that the platform is about to write [text] to [path]. */
    fun expectWrite(
        path: VaultPath,
        text: String,
    ) {
        store.expect(ExpectedChange.Write(path, ContentHash.of(text)))
    }

    /** Forgets any expected change for [path], for example after a write failed. */
    fun clearExpectation(path: VaultPath) {
        store.clearExpectation(path)
    }

    /** Every stored version of [path], oldest first, with line counts and finding markers. */
    fun timeline(path: VaultPath): List<TimelineEntry> {
        val history = store.history(path)
        val findings = store.findings().filter { it.path == path }
        var previous = emptyList<String>()
        return history.mapIndexed { index, revision ->
            val lines = splitLines(revision.text)
            val diff = LineDiff.compute(previous, lines)
            previous = lines
            TimelineEntry(
                revision = revision,
                addedLines = diff.added.count { it.isMeaningful() },
                removedLines = if (index == 0) 0 else diff.removed.count { it.isMeaningful() },
                findingIds =
                    findings
                        .filter {
                            it.incomingRevisionId == revision.id ||
                                (it.kind == FindingKind.VANISHED && it.overwrittenRevisionId == revision.id)
                        }.map { it.id },
            )
        }
    }

    /**
     * The text of an arbitrary stored version, registered as an expected write so restoring it
     * raises no finding. The restored text then appears as a new version in the timeline.
     * Returns null when the version is unknown.
     */
    fun restoreRevision(
        path: VaultPath,
        revisionId: String,
    ): String? {
        val revision = store.revision(path, revisionId) ?: return null
        store.expect(ExpectedChange.Write(path, revision.hash))
        return revision.text
    }

    /**
     * Reads the canary files of every device, records findings and canary state, and returns the
     * report. [files] are the files in the canary directory.
     */
    fun observeCanaries(
        files: List<ObservedFile>,
        ownDeviceId: String,
        nowMillis: Long,
    ): CanaryReport {
        val ledger = CanaryLedger(store.canaryStates())
        val report = ledger.observe(files, ownDeviceId, nowMillis)
        store.setCanaryStates(ledger.states())
        val recent = recentChanges.flatten().distinct().sorted()
        report.findings.forEach { finding ->
            store.putFinding(finding)
            suspects[finding.id] = recent
        }
        return report
    }

    /** The canary text this device should write now, or null when it wrote recently. */
    fun nextOwnCanary(
        ownDeviceId: String,
        label: String,
        nowMillis: Long,
        intervalMillis: Long,
    ): String? {
        val ledger = CanaryLedger(store.canaryStates())
        val text = ledger.nextOwnCanary(ownDeviceId, label, nowMillis, intervalMillis) ?: return null
        pendingCanary = ledger
        store.setCanaryStates(ledger.states())
        return text
    }

    /** Undoes the last [nextOwnCanary] after the platform failed to write the file. */
    fun ownCanaryNotWritten(ownDeviceId: String) {
        val ledger = pendingCanary ?: return
        ledger.cancelOwnWrite(ownDeviceId)
        store.setCanaryStates(ledger.states(), seenGranularityMillis = 0)
        pendingCanary = null
    }

    private var pendingCanary: CanaryLedger? = null

    /**
     * Notes that changed in the scan that found a rollback or the two scans before it. They are
     * the first places to look for lost text. Kept in memory only.
     */
    fun suspects(findingId: String): List<VaultPath> = suspects[findingId].orEmpty()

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
        last: Revision,
        nowMillis: Long,
    ): Finding {
        val lines = splitLines(last.text).filter { it.isMeaningful() }
        return Finding(
            id = "${last.path.value}#vanished-$nowMillis",
            path = last.path,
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

    /** A note that vanished came back unchanged: its open vanished findings are resolved. */
    private fun resolveReturnedNote(
        path: VaultPath,
        nowMillis: Long,
    ): List<Finding> =
        store
            .findings()
            .filter { it.path == path && it.kind == FindingKind.VANISHED && it.status == FindingStatus.OPEN }
            .mapNotNull {
                store.resolveFinding(it.id, Resolution(ResolutionReason.ALREADY_FIXED, "The note came back", nowMillis))
            }

    /** True when [path] is the conflict copy of an open finding, which still holds its text. */
    private fun isConflictCopyOfOpenFinding(path: VaultPath): Boolean =
        store.findings().any {
            it.kind == FindingKind.CONFLICT_COPY && it.status == FindingStatus.OPEN && it.relatedPath == path
        }

    /**
     * A note that vanished in an earlier scan appears under a new path with the same content:
     * move its history and resolve the vanished finding. Only an unambiguous one to one match counts.
     */
    private fun renameAcrossScans(
        baselined: List<Revision>,
        renamed: MutableMap<VaultPath, VaultPath>,
        nowMillis: Long,
    ): List<Finding> {
        val fresh = baselined.filter { it.path !in renamed.values }
        if (fresh.isEmpty()) return emptyList()
        val freshByHash = fresh.groupBy { it.hash }
        val vanished =
            store
                .findings()
                .filter {
                    it.kind == FindingKind.VANISHED && it.status == FindingStatus.OPEN &&
                        store.isMissing(
                            it.path,
                        )
                }.distinctBy { it.path }
        val vanishedByHash = vanished.groupBy { store.latest(it.path)?.hash }
        val resolved = ArrayList<Finding>()
        for ((hash, group) in vanishedByHash) {
            if (hash == null) continue
            val targets = freshByHash[hash] ?: continue
            if (group.size != 1 || targets.size != 1) continue
            val finding = group.single()
            val from = finding.path
            val to = targets.single().path
            store.rename(from, to)
            renamed[from] = to
            // Every open vanished finding of the old path now lives at the new path.
            store
                .findings()
                .filter { it.path == to && it.kind == FindingKind.VANISHED && it.status == FindingStatus.OPEN }
                .forEach { open ->
                    store
                        .resolveFinding(open.id, Resolution(ResolutionReason.FOUND_ELSEWHERE, "Now at $to", nowMillis))
                        ?.let { resolved += it }
                }
        }
        return resolved
    }

    private fun conflictFinding(
        copy: Revision,
        firstScan: Boolean,
        nowMillis: Long,
    ): Finding? {
        for (match in ConflictCopies.candidates(copy.path)) {
            if (store.isMissing(match.originalPath)) continue
            val original = store.latest(match.originalPath) ?: continue
            val copyLines = splitLines(copy.text)
            val originalLines = splitLines(original.text)
            if (match.ambiguous) {
                val score = similarity(copyLines, originalLines) ?: continue
                if (score < CONFLICT_SIMILARITY) continue
            }
            val onlyInCopy = multisetMinus(copyLines.filter { it.isMeaningful() }, originalLines)
            val severity = if (onlyInCopy.isEmpty() || firstScan) Severity.LOW else Severity.MEDIUM
            return Finding(
                id = "${copy.path.value}#conflict-${copy.id}",
                path = original.path,
                kind = FindingKind.CONFLICT_COPY,
                severity = severity,
                detectedAtMillis = nowMillis,
                overwrittenRevisionId = copy.id,
                incomingRevisionId = original.id,
                baseRevisionId = null,
                signals = listOf(Signal.ConflictCopy(match.tool)),
                lostLines = onlyInCopy,
                relatedPath = copy.path,
            )
        }
        return null
    }

    /**
     * Compares each candidate's lost lines with the lines other notes gained in this scan. A loss
     * whose every line moved is dropped and recorded in [moves]; one where at least
     * [DetectionPolicy.movedTextRatio] moved is lowered one step. Stale copies that matched an
     * older version byte for byte and emptied notes are never dropped.
     */
    private fun applyMovedText(
        candidates: List<Finding>,
        addedByPath: Map<VaultPath, List<String>>,
        ambiguousRenames: Set<VaultPath>,
        moves: MutableList<MovedText>,
    ): List<Finding> {
        val pools =
            addedByPath.entries
                .sortedBy { it.key }
                .map { (path, lines) ->
                    path to
                        HashMap<String, Int>().apply {
                            lines.filter(::isMovable).forEach { this[it] = (this[it] ?: 0) + 1 }
                        }
                }.filter { it.second.isNotEmpty() }
        if (pools.isEmpty()) return candidates

        val kept = ArrayList<Finding>()
        for (finding in candidates.sortedBy { it.path }) {
            val exempt =
                finding.kind == FindingKind.CONFLICT_COPY ||
                    finding.kind == FindingKind.SYNC_ROLLBACK ||
                    (finding.kind == FindingKind.VANISHED && finding.path in ambiguousRenames)
            if (exempt) {
                kept += finding
                continue
            }
            val countable = finding.lostLines.filter(::isMovable)
            if (countable.isEmpty()) {
                kept += finding
                continue
            }
            val perPath = LinkedHashMap<VaultPath, Int>()
            var moved = 0
            for (line in countable) {
                for ((path, counts) in pools) {
                    if (path == finding.path) continue
                    val count = counts[line] ?: 0
                    if (count > 0) {
                        counts[line] = count - 1
                        perPath[path] = (perPath[path] ?: 0) + 1
                        moved++
                        break
                    }
                }
            }
            if (moved == 0) {
                kept += finding
                continue
            }
            val receivers =
                perPath.entries
                    .sortedWith(compareByDescending<Map.Entry<VaultPath, Int>> { it.value }.thenBy { it.key })
                    .map { it.key }
            val protected =
                finding.kind == FindingKind.EMPTIED ||
                    (
                        finding.kind == FindingKind.RESURRECTED &&
                            finding.signals.any { it is Signal.MatchesOlderRevision }
                    )
            val ratio = moved.toDouble() / countable.size
            when {
                moved == countable.size && !protected -> {
                    moves += MovedText(finding.path, receivers, moved)
                }

                ratio + EPSILON >= policy.movedTextRatio -> {
                    kept +=
                        finding.copy(
                            signals = finding.signals + Signal.TextMovedTo(receivers, moved, countable.size),
                            severity = finding.severity.lowered(),
                            relatedPath = finding.relatedPath ?: receivers.first(),
                        )
                }

                else -> {
                    kept += finding
                }
            }
        }
        return kept
    }

    private fun ordinaryPlan(finding: Finding): RestorePlan? {
        val overwritten = store.revision(finding.path, finding.overwrittenRevisionId) ?: return null
        val current = if (store.isMissing(finding.path)) null else store.latest(finding.path)
        val overwrittenLines = splitLines(overwritten.text)
        val merge =
            current?.let {
                val currentLines = splitLines(it.text)
                val base = finding.baseRevisionId?.let { id -> store.revision(finding.path, id) }
                val baseLines =
                    base?.let { revision -> splitLines(revision.text) } ?: sharedLines(currentLines, overwrittenLines)
                ThreeWayMerge.merge(base = baseLines, ours = overwrittenLines, theirs = currentLines)
            }
        val hunks = current?.let { Hunks.between(splitLines(it.text), overwrittenLines) }.orEmpty()
        val options =
            buildList {
                add(Fix.RESTORE)
                if (merge != null) add(Fix.MERGE)
                if (hunks.isNotEmpty()) add(Fix.PARTIAL)
            }
        return RestorePlan(
            finding = finding,
            restoreText = overwritten.text,
            currentText = current?.text,
            mergedText = merge?.text,
            mergeConflicts = merge?.conflicts ?: 0,
            options = options,
            hunks = hunks,
        )
    }

    private fun conflictPlan(finding: Finding): RestorePlan? {
        val copyPath = finding.relatedPath ?: return null
        val copy =
            (if (store.isMissing(copyPath)) null else store.latest(copyPath))
                ?: store.revision(copyPath, finding.overwrittenRevisionId)
                ?: return null
        val original = if (store.isMissing(finding.path)) null else store.latest(finding.path)
        val copyLines = splitLines(copy.text)
        val merge =
            original?.let {
                val originalLines = splitLines(it.text)
                ThreeWayMerge.merge(
                    base = conflictBase(finding.path, copyLines, originalLines),
                    ours = copyLines,
                    theirs = originalLines,
                )
            }
        val options =
            buildList {
                if (merge != null) add(Fix.MERGE)
                add(Fix.KEEP_ORIGINAL)
                add(Fix.KEEP_COPY)
            }
        return RestorePlan(
            finding = finding,
            restoreText = copy.text,
            currentText = original?.text,
            mergedText = merge?.text,
            mergeConflicts = merge?.conflicts ?: 0,
            deletePath = copyPath,
            options = options,
            currentOnlyLines =
                original
                    ?.let {
                        multisetMinus(
                            splitLines(it.text).filter { line ->
                                line.isMeaningful()
                            },
                            copyLines,
                        )
                    }.orEmpty(),
        )
    }

    /**
     * The merge base for a conflict copy: the earlier version of the original most similar to the
     * copy, or else the lines both files share in order. Never an empty base, because with one every
     * line looks inserted on both sides and the merge would repeat the whole note.
     */
    private fun conflictBase(
        originalPath: VaultPath,
        copyLines: List<String>,
        originalLines: List<String>,
    ): List<String> {
        val earlier = store.history(originalPath).dropLast(1)
        var best: List<String>? = null
        var bestScore = -1.0
        for (revision in earlier.asReversed()) {
            val lines = splitLines(revision.text)
            val score = similarity(lines, copyLines) ?: continue
            if (score > bestScore) {
                bestScore = score
                best = lines
            }
        }
        return best ?: sharedLines(originalLines, copyLines)
    }

    /** Lines both texts keep in order, used as a merge base when no common ancestor is stored. */
    private fun sharedLines(
        a: List<String>,
        b: List<String>,
    ): List<String> =
        LineDiff
            .compute(a, b)
            .edits
            .filterIsInstance<Edit.Keep>()
            .map { a[it.oldIndex] }

    private fun isMovable(line: String): Boolean = line.count { !it.isWhitespace() } >= MIN_MOVED_LINE_CHARACTERS

    private companion object {
        const val SUSPECT_SCANS = 3
        const val CONFLICT_SIMILARITY = 0.5
        const val MIN_MOVED_LINE_CHARACTERS = 4
        const val EPSILON = 1e-9
    }
}
