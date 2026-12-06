package io.github.leoemaxie.revenant.core.text

/**
 * A contiguous region where the overwritten text differs from the current text.
 *
 * @property index position of the hunk in the list, used to select it.
 * @property currentStart index in the current lines where the region starts. For a region that
 * only adds lines back, it is where they are inserted.
 * @property currentLines the lines that replaced the lost ones, possibly none.
 * @property overwrittenLines the lost lines that selecting this hunk brings back, possibly none.
 */
data class Hunk(
    val index: Int,
    val currentStart: Int,
    val currentLines: List<String>,
    val overwrittenLines: List<String>,
)

/** Splits a restore into blocks, so the user can bring back only some of the lost text. */
object Hunks {
    /**
     * The regions where [overwritten] differs from [current], in order. Built from a [LineDiff]:
     * consecutive deletions and insertions between kept lines form one hunk. When the texts are
     * too different to diff precisely, the whole text is one hunk.
     */
    fun between(
        current: List<String>,
        overwritten: List<String>,
    ): List<Hunk> {
        val diff = LineDiff.compute(current, overwritten)
        val hunks = ArrayList<Hunk>()
        var consumed = 0
        var start = -1
        val removed = ArrayList<String>()
        val inserted = ArrayList<String>()

        fun close() {
            if (start < 0) return
            hunks += Hunk(hunks.size, start, removed.toList(), inserted.toList())
            start = -1
            removed.clear()
            inserted.clear()
        }

        for (edit in diff.edits) {
            when (edit) {
                is Edit.Keep -> {
                    close()
                    consumed = edit.oldIndex + 1
                }

                is Edit.Delete -> {
                    if (start < 0) start = consumed
                    removed += current[edit.oldIndex]
                    consumed = edit.oldIndex + 1
                }

                is Edit.Insert -> {
                    if (start < 0) start = consumed
                    inserted += overwritten[edit.newIndex]
                }
            }
        }
        close()
        return hunks
    }

    /**
     * The [current] text with the [selected] hunks replaced by their overwritten lines.
     *
     * No selection returns the current text and selecting every hunk returns the overwritten text.
     * Lines are joined with `\n`, with a trailing newline when [trailingNewline] is true and the
     * result is not empty.
     */
    fun apply(
        current: List<String>,
        hunks: List<Hunk>,
        selected: Set<Int>,
        trailingNewline: Boolean = true,
    ): String {
        val out = ArrayList<String>(current.size)
        var index = 0
        for (hunk in hunks.sortedBy { it.currentStart }) {
            while (index < hunk.currentStart && index < current.size) out += current[index++]
            out += if (hunk.index in selected) hunk.overwrittenLines else hunk.currentLines
            index += hunk.currentLines.size
        }
        while (index < current.size) out += current[index++]
        if (out.isEmpty()) return ""
        return out.joinToString("\n", postfix = if (trailingNewline) "\n" else "")
    }
}
