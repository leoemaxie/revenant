package io.github.leoemaxie.revenant.core.store

import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath

/** Thrown when stored data cannot be read. The message says where reading failed. */
class StoreFormatException(
    message: String,
) : IllegalArgumentException(message)

/**
 * Converts a [RevisionStore] to and from a plain text snapshot that every platform can save, for
 * example in a file on desktop and Android or in local storage on the web.
 *
 * Format version 1: a header line, then one record per line. Every field is written as
 * `<length>:<value>` and fields are separated by a space, so values may contain spaces, newlines and
 * any Unicode text without escaping. See `docs/architecture.md` for the record layout.
 */
object StoreCodec {
    const val HEADER: String = "revenant-store 1"

    private const val REVISION = "REV"
    private const val MISSING = "MISSING"
    private const val FINDING = "FINDING"

    /** Serializes the whole store. */
    fun encode(store: RevisionStore): String =
        buildString {
            append(HEADER).append('\n')
            for (path in store.trackedPaths()) {
                for (revision in store.history(path)) {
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
            }
            for (path in store.missingPaths().sorted()) record(MISSING, path.value)
            for (finding in store.findings().asReversed()) {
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
                        finding.signals.size.toString(),
                    )
                finding.signals.forEach { fields += encodeSignal(it) }
                fields += finding.lostLines.size.toString()
                fields += finding.lostLines
                record(*fields.toTypedArray())
            }
        }

    /**
     * Rebuilds a store from [snapshot].
     *
     * @throws StoreFormatException when the snapshot is not a valid version 1 snapshot.
     */
    fun decode(
        snapshot: String,
        revisionsPerFile: Int = RevisionStore.DEFAULT_REVISIONS_PER_FILE,
    ): RevisionStore {
        val reader = Reader(snapshot)
        reader.expectHeader()
        val store = RevisionStore(revisionsPerFile)
        val revisions = ArrayList<Revision>()
        while (!reader.atEnd()) {
            when (val type = reader.field()) {
                REVISION -> revisions += readRevision(reader)
                MISSING -> store.setMissing(VaultPath.of(reader.field()), true)
                FINDING -> store.putFinding(readFinding(reader))
                else -> reader.fail("unknown record type '$type'")
            }
            reader.endRecord()
        }
        // Findings are loaded first so their revisions are protected while histories are rebuilt.
        revisions.forEach(store::append)
        return store
    }

    private fun readRevision(reader: Reader): Revision {
        val path = VaultPath.of(reader.field())
        val id = reader.field()
        val hash = ContentHash(reader.field())
        val observedAt = reader.long()
        val modifiedAt = reader.long()
        val text = reader.field()
        if (ContentHash.of(text) != hash) reader.fail("revision $id of $path does not match its hash")
        return Revision(path, id, hash, text, observedAt, modifiedAt)
    }

    private fun readFinding(reader: Reader): Finding {
        val id = reader.field()
        val path = VaultPath.of(reader.field())
        val kind = reader.enumField<FindingKind>()
        val severity = reader.enumField<Severity>()
        val status = reader.enumField<FindingStatus>()
        val detectedAt = reader.long()
        val overwritten = reader.field()
        val incoming = reader.field().ifEmpty { null }
        val base = reader.field().ifEmpty { null }
        val signals = List(reader.int()) { decodeSignal(reader) }
        val lostLines = List(reader.int()) { reader.field() }
        return Finding(id, path, kind, severity, detectedAt, overwritten, incoming, base, signals, lostLines, status)
    }

    private fun encodeSignal(signal: Signal): String =
        when (signal) {
            is Signal.MatchesOlderRevision -> "MATCHES_OLDER|${signal.revisionsBack}|${signal.revisionId}"
            is Signal.ClockWentBackwards -> "CLOCK_BACKWARDS|${signal.byMillis}"
            is Signal.RecentEditErased -> "RECENT_EDIT_ERASED|${signal.erasedLines}|${signal.addedLines}"
            is Signal.MassDeletion -> "MASS_DELETION|${signal.removedLines}|${signal.previousLines}"
            Signal.Emptied -> "EMPTIED"
            Signal.Vanished -> "VANISHED"
        }

    private fun decodeSignal(reader: Reader): Signal {
        val raw = reader.field()
        val parts = raw.split('|', limit = 3)

        fun number(index: Int): Long = parts.getOrNull(index)?.toLongOrNull() ?: reader.fail("bad signal '$raw'")
        return when (parts[0]) {
            "MATCHES_OLDER" -> {
                Signal.MatchesOlderRevision(parts.getOrNull(2) ?: reader.fail("bad signal '$raw'"), number(1).toInt())
            }

            "CLOCK_BACKWARDS" -> {
                Signal.ClockWentBackwards(number(1))
            }

            "RECENT_EDIT_ERASED" -> {
                Signal.RecentEditErased(number(1).toInt(), number(2).toInt())
            }

            "MASS_DELETION" -> {
                Signal.MassDeletion(number(1).toInt(), number(2).toInt())
            }

            "EMPTIED" -> {
                Signal.Emptied
            }

            "VANISHED" -> {
                Signal.Vanished
            }

            else -> {
                reader.fail("unknown signal '$raw'")
            }
        }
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

        fun expectHeader() {
            val end = text.indexOf('\n')
            if (end < 0 || text.substring(0, end) != HEADER) fail("expected header '$HEADER'")
            position = end + 1
            line++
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

        fun int(): Int = field().toIntOrNull()?.takeIf { it >= 0 } ?: fail("expected a count")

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
