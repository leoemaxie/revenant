package io.github.leoemaxie.revenant.core.store

import io.github.leoemaxie.revenant.core.canary.CanaryState
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath

/** Thrown when stored data cannot be read. The message says where reading failed. */
class StoreFormatException(
    message: String,
) : IllegalArgumentException(message)

/**
 * The result of [StoreCodec.decodeSplit].
 *
 * @property problems plain sentences about blobs that were missing, unreadable or out of step with
 * the index. Loading carries on without them instead of failing.
 */
data class SplitDecodeResult(
    val store: RevisionStore,
    val problems: List<String>,
)

/**
 * Converts a [RevisionStore] to and from plain text that every platform can save.
 *
 * Format version 2: a header line, then one record per line. Every field is written as
 * `<length>:<value>` and fields are separated by a space, so values may contain spaces, newlines and
 * any Unicode text without escaping. Version 1 snapshots are still read. See
 * `docs/architecture.md` for the record layout.
 *
 * A store can be written as one snapshot ([encode]) or split into an index ([encodeIndex]) and one
 * blob per file ([encodeFile]), so a save only rewrites what changed.
 */
object StoreCodec {
    /** The format version this code writes. */
    const val VERSION: Int = 2

    /** The header of a version 2 snapshot. */
    const val HEADER: String = "revenant-store 2"

    private const val HEADER_PREFIX = "revenant-store "
    private const val REVISION = "REV"
    private const val MISSING = "MISSING"
    private const val FINDING = "FINDING"
    private const val EXPECT = "EXPECT"
    private const val CANARY = "CANARY"
    private const val STATS = "STATS"
    private const val FILE = "FILE"
    private const val EXPECT_WRITE = "WRITE"
    private const val EXPECT_DELETE = "DELETE"

    /** Serializes the whole store as one snapshot. */
    fun encode(store: RevisionStore): String =
        buildString {
            append(HEADER).append('\n')
            for (path in store.trackedPaths()) store.history(path).forEach { revisionRecord(it) }
            indexRecords(store)
        }

    /**
     * Serializes everything except revisions, plus one `FILE` record per tracked path naming its
     * latest revision hash and revision count.
     */
    fun encodeIndex(store: RevisionStore): String =
        buildString {
            append(HEADER).append('\n')
            for (path in store.trackedPaths()) {
                val history = store.history(path)
                record(FILE, path.value, history.last().hash.hex, history.size.toString())
            }
            indexRecords(store)
        }

    /** Serializes the revisions of one [path]. */
    fun encodeFile(
        store: RevisionStore,
        path: VaultPath,
    ): String =
        buildString {
            append(HEADER).append('\n')
            store.history(path).forEach { revisionRecord(it) }
        }

    /**
     * Rebuilds a store from a snapshot written by [encode], in format version 1 or 2.
     *
     * @throws StoreFormatException when the snapshot is not valid.
     */
    fun decode(
        snapshot: String,
        revisionsPerFile: Int = RevisionStore.DEFAULT_REVISIONS_PER_FILE,
    ): RevisionStore {
        val parsed = parse(snapshot)
        return build(parsed, parsed.revisions, revisionsPerFile)
    }

    /**
     * Rebuilds a store from an [index] written by [encodeIndex] and the blobs written by
     * [encodeFile], keyed by any name used in problem reports.
     *
     * The index decides which paths exist; blobs for other paths are ignored. A path listed in
     * the index with no readable blob loses its history and is reported, instead of failing the
     * whole load. A blob whose latest revision differs from the index is still used, because every
     * revision verifies its own hash, and the difference is reported.
     *
     * @throws StoreFormatException when the index itself is not valid.
     */
    fun decodeSplit(
        index: String,
        files: Map<String, String>,
        revisionsPerFile: Int = RevisionStore.DEFAULT_REVISIONS_PER_FILE,
    ): SplitDecodeResult {
        val parsedIndex = parse(index)
        val listed = parsedIndex.files
        val problems = ArrayList<String>()
        val byPath = LinkedHashMap<VaultPath, List<Revision>>()
        for ((key, blob) in files.entries.sortedBy { it.key }) {
            val parsed =
                try {
                    parse(blob)
                } catch (error: StoreFormatException) {
                    problems += "Could not read $key: ${error.message}"
                    continue
                }
            for ((path, revisions) in parsed.revisions.groupBy { it.path }) {
                if (path !in listed) continue
                byPath[path] = revisions
            }
        }
        val revisions = ArrayList<Revision>()
        for ((path, entry) in listed) {
            val history = byPath[path]
            if (history.isNullOrEmpty()) {
                problems += "History for $path was missing and has been dropped."
                continue
            }
            if (history.last().hash != entry.latestHash) {
                problems += "History for $path did not match the index. The saved revisions were used."
            }
            revisions += history
        }
        return SplitDecodeResult(build(parsedIndex, revisions, revisionsPerFile), problems)
    }

    private class IndexEntry(
        val latestHash: ContentHash,
        val revisionCount: Int,
    )

    private class Parsed {
        val revisions = ArrayList<Revision>()
        val missing = ArrayList<VaultPath>()
        val findings = ArrayList<Finding>()
        val expectations = ArrayList<PendingExpectation>()
        val canaries = ArrayList<CanaryState>()
        val stats = LinkedHashMap<String, Long>()
        val files = LinkedHashMap<VaultPath, IndexEntry>()
    }

    private fun parse(text: String): Parsed {
        val reader = Reader(text)
        val version = reader.readHeader()
        val parsed = Parsed()
        while (!reader.atEnd()) {
            val type = reader.field()
            if (version == 1 && type !in V1_RECORDS) reader.fail("unknown record type '$type'")
            when (type) {
                REVISION -> parsed.revisions += readRevision(reader)
                MISSING -> parsed.missing += reader.path()
                FINDING -> parsed.findings += readFinding(reader, version)
                EXPECT -> parsed.expectations += readExpectation(reader)
                CANARY -> parsed.canaries += readCanary(reader)
                STATS -> repeat(reader.int()) { parsed.stats[reader.field()] = reader.long() }
                FILE -> parsed.files[reader.path()] = IndexEntry(reader.hash(), reader.int())
                else -> reader.fail("unknown record type '$type'")
            }
            reader.endRecord()
        }
        return parsed
    }

    private fun build(
        parsed: Parsed,
        revisions: List<Revision>,
        revisionsPerFile: Int,
    ): RevisionStore {
        val store = RevisionStore(revisionsPerFile)
        parsed.missing.forEach { store.setMissing(it, true) }
        // Findings are loaded first so their revisions are protected while histories are rebuilt.
        parsed.findings.forEach(store::putFinding)
        parsed.expectations.forEach(store::restoreExpectation)
        store.setCanaryStates(parsed.canaries)
        parsed.stats.forEach { (key, value) -> store.restorePrunedCount(key, value) }
        revisions.forEach(store::append)
        store.drainDirty()
        return store
    }

    private val V1_RECORDS = setOf(REVISION, MISSING, FINDING)

    private fun StringBuilder.revisionRecord(revision: Revision) {
        record(
            REVISION,
            revision.path.value,
            revision.id,
            revision.hash.hex,
            revision.observedAtMillis.toString(),
            revision.modifiedAtMillis.toString(),
            revision.text,
        )
    }

    private fun StringBuilder.indexRecords(store: RevisionStore) {
        for (path in store.missingPaths().sorted()) record(MISSING, path.value)
        for (pending in store.expectations()) {
            when (val change = pending.change) {
                is ExpectedChange.Write -> {
                    record(EXPECT, change.path.value, EXPECT_WRITE, change.hash.hex, pending.scansWaited.toString())
                }

                is ExpectedChange.Delete -> {
                    record(EXPECT, change.path.value, EXPECT_DELETE, "", pending.scansWaited.toString())
                }
            }
        }
        for (state in store.canaryStates()) {
            record(
                CANARY,
                state.deviceId,
                state.label,
                state.highestCounter.toString(),
                state.lastCounterSeen.toString(),
                state.lastSeenAtMillis.toString(),
                state.lastWrittenAtMillis?.toString().orEmpty(),
                state.reportedBelow?.toString().orEmpty(),
            )
        }
        val stats = store.prunedCounts()
        if (stats.isNotEmpty()) {
            val fields = mutableListOf(STATS, stats.size.toString())
            stats.entries.sortedBy { it.key }.forEach { (key, value) ->
                fields += key
                fields += value.toString()
            }
            record(*fields.toTypedArray())
        }
        for (finding in store.findings().asReversed()) {
            val resolution = finding.resolution
            val fields =
                mutableListOf(
                    FINDING,
                    finding.id,
                    finding.path.value,
                    finding.kind.name,
                    finding.severity.name,
                    finding.status.name,
                    finding.detectedAtMillis.toString(),
                    finding.overwrittenRevisionId,
                    finding.incomingRevisionId.orEmpty(),
                    finding.baseRevisionId.orEmpty(),
                    finding.relatedPath?.value.orEmpty(),
                    resolution?.reason?.name.orEmpty(),
                    resolution?.note.orEmpty(),
                    resolution?.atMillis?.toString().orEmpty(),
                    finding.signals.size.toString(),
                )
            finding.signals.forEach { fields += encodeSignal(it) }
            fields += finding.lostLines.size.toString()
            fields += finding.lostLines
            record(*fields.toTypedArray())
        }
    }

    private fun readRevision(reader: Reader): Revision {
        val path = reader.path()
        val id = reader.field()
        val hash = reader.hash()
        val observedAt = reader.long()
        val modifiedAt = reader.long()
        val text = reader.field()
        if (ContentHash.of(text) != hash) reader.fail("revision $id of $path does not match its hash")
        return Revision(path, id, hash, text, observedAt, modifiedAt)
    }

    private fun readFinding(
        reader: Reader,
        version: Int,
    ): Finding {
        val id = reader.field()
        val path = reader.path()
        val kind = reader.enumField<FindingKind>()
        val severity = reader.enumField<Severity>()
        val status = reader.enumField<FindingStatus>()
        val detectedAt = reader.long()
        val overwritten = reader.field()
        val incoming = reader.field().ifEmpty { null }
        val base = reader.field().ifEmpty { null }
        var related: VaultPath? = null
        var resolution: Resolution? = null
        if (version >= 2) {
            related = reader.field().ifEmpty { null }?.let { reader.toPath(it) }
            val reasonName = reader.field()
            val note = reader.field()
            val resolvedAt = reader.field()
            if (reasonName.isNotEmpty()) {
                val reason =
                    ResolutionReason.entries.firstOrNull { it.name == reasonName }
                        ?: reader.fail("unknown value '$reasonName'")
                val at = resolvedAt.toLongOrNull() ?: reader.fail("expected a number")
                resolution = Resolution(reason, note.ifEmpty { null }, at)
            }
        }
        val signals = List(reader.int()) { decodeSignal(reader) }
        val lostLines = List(reader.int()) { reader.field() }
        return Finding(
            id = id,
            path = path,
            kind = kind,
            severity = severity,
            detectedAtMillis = detectedAt,
            overwrittenRevisionId = overwritten,
            incomingRevisionId = incoming,
            baseRevisionId = base,
            signals = signals,
            lostLines = lostLines,
            status = status,
            relatedPath = related,
            resolution = resolution,
        )
    }

    private fun readExpectation(reader: Reader): PendingExpectation {
        val path = reader.path()
        val kind = reader.field()
        val hash = reader.field()
        val waited = reader.int()
        val change =
            when (kind) {
                EXPECT_WRITE -> ExpectedChange.Write(path, reader.toHash(hash))
                EXPECT_DELETE -> ExpectedChange.Delete(path)
                else -> reader.fail("unknown expectation '$kind'")
            }
        return PendingExpectation(change, waited)
    }

    private fun readCanary(reader: Reader): CanaryState =
        CanaryState(
            deviceId = reader.field(),
            label = reader.field(),
            highestCounter = reader.long(),
            lastCounterSeen = reader.long(),
            lastSeenAtMillis = reader.long(),
            lastWrittenAtMillis = reader.optionalLong(),
            reportedBelow = reader.optionalLong(),
        )

    private fun encodeSignal(signal: Signal): String =
        when (signal) {
            is Signal.MatchesOlderRevision -> {
                "MATCHES_OLDER|${signal.revisionsBack}|${signal.revisionId}"
            }

            is Signal.ClockWentBackwards -> {
                "CLOCK_BACKWARDS|${signal.byMillis}"
            }

            is Signal.RecentEditErased -> {
                "RECENT_EDIT_ERASED|${signal.erasedLines}|${signal.addedLines}"
            }

            is Signal.MassDeletion -> {
                "MASS_DELETION|${signal.removedLines}|${signal.previousLines}"
            }

            Signal.Emptied -> {
                "EMPTIED"
            }

            Signal.Vanished -> {
                "VANISHED"
            }

            is Signal.ResemblesOlderRevision -> {
                "RESEMBLES|${signal.revisionsBack}|${signal.percent}|${signal.revisionId}"
            }

            is Signal.TextMovedTo -> {
                "TEXT_MOVED|${signal.movedLines}|${signal.lostLines}|${signal.paths.size}|" +
                    pieces(signal.paths.map { it.value })
            }

            is Signal.TasksReopened -> {
                "TASKS_REOPENED|${signal.count}"
            }

            is Signal.HeadingsLost -> {
                "HEADINGS_LOST|${signal.headings.size}|${pieces(signal.headings)}"
            }

            is Signal.FrontMatterDateWentBack -> {
                "FRONT_MATTER_DATE|${pieces(listOf(signal.key, signal.from, signal.to))}"
            }

            is Signal.ConflictCopy -> {
                "CONFLICT_COPY|${pieces(listOf(signal.tool))}"
            }

            is Signal.CanaryWentBackwards -> {
                "CANARY_BACKWARDS|${signal.from}|${signal.to}|${pieces(listOf(signal.deviceId, signal.label))}"
            }
        }

    private fun decodeSignal(reader: Reader): Signal {
        val raw = reader.field()
        val name = raw.substringBefore('|')
        val rest = raw.substringAfter('|', missingDelimiterValue = "")

        fun bad(): Nothing = reader.fail("bad signal '$raw'")

        fun parts(limit: Int): List<String> = rest.split('|', limit = limit)

        fun List<String>.number(index: Int): Long = getOrNull(index)?.toLongOrNull() ?: bad()

        fun List<String>.countAt(index: Int): Int = number(index).toInt().takeIf { it >= 0 } ?: bad()

        fun piecesOf(
            text: String,
            expected: Int,
        ): List<String> = readPieces(text, ::bad).takeIf { it.size == expected } ?: bad()

        return when (name) {
            "MATCHES_OLDER" -> {
                val p = parts(2)
                Signal.MatchesOlderRevision(p.getOrNull(1) ?: bad(), p.countAt(0))
            }

            "CLOCK_BACKWARDS" -> {
                Signal.ClockWentBackwards(parts(1).number(0))
            }

            "RECENT_EDIT_ERASED" -> {
                val p = parts(2)
                Signal.RecentEditErased(p.countAt(0), p.countAt(1))
            }

            "MASS_DELETION" -> {
                val p = parts(2)
                Signal.MassDeletion(p.countAt(0), p.countAt(1))
            }

            "EMPTIED" -> {
                Signal.Emptied
            }

            "VANISHED" -> {
                Signal.Vanished
            }

            "RESEMBLES" -> {
                val p = parts(3)
                Signal.ResemblesOlderRevision(p.getOrNull(2) ?: bad(), p.countAt(0), p.countAt(1))
            }

            "TEXT_MOVED" -> {
                val p = parts(4)
                val paths = piecesOf(p.getOrNull(3) ?: bad(), p.countAt(2)).map { reader.toPath(it) }
                Signal.TextMovedTo(paths, p.countAt(0), p.countAt(1))
            }

            "TASKS_REOPENED" -> {
                Signal.TasksReopened(parts(1).countAt(0))
            }

            "HEADINGS_LOST" -> {
                val p = parts(2)
                Signal.HeadingsLost(piecesOf(p.getOrNull(1) ?: bad(), p.countAt(0)))
            }

            "FRONT_MATTER_DATE" -> {
                val (key, from, to) = piecesOf(rest, 3)
                Signal.FrontMatterDateWentBack(key, from, to)
            }

            "CONFLICT_COPY" -> {
                Signal.ConflictCopy(piecesOf(rest, 1).single())
            }

            "CANARY_BACKWARDS" -> {
                val p = parts(3)
                val (deviceId, label) = piecesOf(p.getOrNull(2) ?: bad(), 2)
                Signal.CanaryWentBackwards(deviceId, label, p.number(0), p.number(1))
            }

            else -> {
                reader.fail("unknown signal '$raw'")
            }
        }
    }

    /** Joins [values] as `<length>:<value>` pieces, so they may contain any character. */
    private fun pieces(values: List<String>): String = values.joinToString("") { "${it.length}:$it" }

    private fun readPieces(
        text: String,
        bad: () -> Nothing,
    ): List<String> {
        val out = ArrayList<String>()
        var index = 0
        while (index < text.length) {
            val colon = text.indexOf(':', index)
            if (colon < 0) bad()
            val length = text.substring(index, colon).toIntOrNull() ?: bad()
            val start = colon + 1
            val end = start + length
            if (length < 0 || end > text.length) bad()
            out += text.substring(start, end)
            index = end
        }
        return out
    }

    private fun StringBuilder.record(vararg fields: String) {
        fields.forEachIndexed { index, value ->
            if (index > 0) append(' ')
            append(value.length).append(':').append(value)
        }
        append('\n')
    }

    private class Reader(
        private val text: String,
    ) {
        private var position = 0
        private var line = 1

        fun atEnd(): Boolean = position >= text.length

        /** Reads the header line and returns the format version. */
        fun readHeader(): Int {
            val end = text.indexOf('\n')
            val header = if (end < 0) "" else text.substring(0, end)
            if (!header.startsWith(HEADER_PREFIX)) fail("expected header '$HEADER'")
            val version = header.removePrefix(HEADER_PREFIX).toIntOrNull() ?: fail("expected header '$HEADER'")
            if (version !in 1..VERSION) {
                fail("unsupported store version $version. This app reads versions 1 to $VERSION")
            }
            position = end + 1
            line++
            return version
        }

        fun field(): String {
            if (position < text.length && text[position] == ' ') position++
            val colon = text.indexOf(':', position)
            if (colon < 0) fail("expected a field")
            val length = text.substring(position, colon).toIntOrNull() ?: fail("expected a field length")
            val start = colon + 1
            val end = start + length
            if (length < 0 || end > text.length) fail("field runs past the end of the data")
            position = end
            return text.substring(start, end).also { value -> line += value.count { it == '\n' } }
        }

        fun long(): Long = field().toLongOrNull() ?: fail("expected a number")

        fun optionalLong(): Long? = field().ifEmpty { null }?.let { it.toLongOrNull() ?: fail("expected a number") }

        fun int(): Int = field().toIntOrNull()?.takeIf { it >= 0 } ?: fail("expected a count")

        fun path(): VaultPath = toPath(field())

        fun hash(): ContentHash = toHash(field())

        fun toPath(raw: String): VaultPath =
            try {
                VaultPath.of(raw)
            } catch (error: IllegalArgumentException) {
                fail("bad path: ${error.message}")
            }

        fun toHash(raw: String): ContentHash =
            try {
                ContentHash(raw)
            } catch (error: IllegalArgumentException) {
                fail("bad hash: ${error.message}")
            }

        inline fun <reified T : Enum<T>> enumField(): T {
            val name = field()
            return enumValues<T>().firstOrNull { it.name == name } ?: fail("unknown value '$name'")
        }

        fun endRecord() {
            if (position >= text.length || text[position] != '\n') fail("expected end of record")
            position++
            line++
        }

        fun fail(reason: String): Nothing = throw StoreFormatException("Line $line: $reason")
    }
}
