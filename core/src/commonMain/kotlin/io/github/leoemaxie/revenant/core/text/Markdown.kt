package io.github.leoemaxie.revenant.core.text

import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * The Markdown structure used as detection evidence: task items, ATX headings and front matter
 * dates. It uses plain string handling, with no parser library and no clock.
 */
object Markdown {
    /** A Markdown task item such as `- [x] buy milk`. */
    data class Task(
        val done: Boolean,
        val text: String,
    )

    /** An ATX heading such as `## Plan`. */
    data class Heading(
        val level: Int,
        val text: String,
    )

    /** A front matter date that went backwards. Values are as written in the file. */
    data class DateChange(
        val key: String,
        val from: String,
        val to: String,
    )

    /** Front matter keys that hold the time a note was last changed, in lower case. */
    val modifiedKeys: List<String> = listOf("updated", "modified", "date modified", "last_modified")

    private val TASK = Regex("""^\s*[-*+]\s+\[([ xX])\]\s+(.*\S)\s*$""")
    private val HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val FENCE = Regex("""^\s*(```|~~~)""")
    private val ISO_DATE =
        Regex("""^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?)?\s*(Z|[+-]\d{2}:?\d{2})?$""")

    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val SECONDS_PER_DAY = 86_400L
    private const val MAX_HOUR = 23
    private const val MAX_MINUTE = 59
    private const val MAX_SECOND = 60
    private const val MAX_MONTH = 12
    private const val MAX_DAY = 31

    /** True for files Markdown signals apply to. */
    fun appliesTo(path: VaultPath): Boolean = path.extension == "md" || path.extension == "markdown"

    /** Task items outside fenced code blocks. */
    fun tasks(lines: List<String>): List<Task> =
        outsideFences(lines).mapNotNull { line ->
            TASK.matchEntire(line)?.let { match ->
                Task(done = match.groupValues[1] != " ", text = match.groupValues[2])
            }
        }

    /**
     * How many tasks finished in [latest] are open again in [incoming] with the same text.
     */
    fun reopenedTasks(
        latest: List<String>,
        incoming: List<String>,
    ): Int {
        val before = tasks(latest)
        val after = tasks(incoming)
        val stillDone = after.filter { it.done }.map { it.text }
        val wasOpen = before.filterNot { it.done }.map { it.text }
        val newlyUndone = multisetMinus(before.filter { it.done }.map { it.text }, stillDone)
        val newlyOpen = multisetMinus(after.filterNot { it.done }.map { it.text }, wasOpen)
        return newlyUndone.size - multisetMinus(newlyUndone, newlyOpen).size
    }

    /** ATX headings outside fenced code blocks, in order. */
    fun headings(lines: List<String>): List<Heading> =
        outsideFences(lines).mapNotNull { line ->
            HEADING.matchEntire(line)?.let { match ->
                val text = match.groupValues[2].trim()
                if (text.isEmpty()) null else Heading(match.groupValues[1].length, text)
            }
        }

    /**
     * Headings of [latest] that are missing from [incoming], unless every one of them was renamed in
     * place: a heading counts as renamed when [incoming] has a new heading at the same level in the
     * same position. Returns an empty list when nothing was lost or everything was renamed.
     */
    fun lostHeadings(
        latest: List<String>,
        incoming: List<String>,
    ): List<Heading> {
        val before = headings(latest)
        val after = headings(incoming)
        val lostKeys = multisetMinus(before.map { key(it) }, after.map { key(it) }).toMutableList()
        if (lostKeys.isEmpty()) return emptyList()
        val beforeKeys = before.map { key(it) }.toSet()
        val lost = ArrayList<Heading>()
        var renamedAll = true
        before.forEachIndexed { position, heading ->
            if (!lostKeys.remove(key(heading))) return@forEachIndexed
            lost += heading
            val replacement = after.getOrNull(position)
            val renamed = replacement != null && replacement.level == heading.level && key(replacement) !in beforeKeys
            if (!renamed) renamedAll = false
        }
        return if (renamedAll) emptyList() else lost
    }

    /**
     * The front matter of a file that starts with a `---` line, as lower case keys and raw values,
     * or null when there is none. Only simple top level `key: value` lines are read.
     */
    fun frontMatter(lines: List<String>): Map<String, String>? {
        if (lines.firstOrNull()?.trim() != "---") return null
        val end =
            (1 until lines.size).firstOrNull { lines[it].trim() == "---" || lines[it].trim() == "..." } ?: return null
        val values = LinkedHashMap<String, String>()
        for (line in lines.subList(1, end)) {
            if (line.isEmpty() || line.first().isWhitespace()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val value =
                line
                    .substring(colon + 1)
                    .trim()
                    .removeSurrounding("\"")
                    .removeSurrounding("'")
            if (key !in values) values[key] = value
        }
        return values
    }

    /**
     * The first last modified date in front matter that is earlier in [incoming] than in [latest].
     * Both values must parse as ISO 8601 dates, or nothing is reported.
     */
    fun dateWentBack(
        latest: List<String>,
        incoming: List<String>,
    ): DateChange? {
        val before = frontMatter(latest) ?: return null
        val after = frontMatter(incoming) ?: return null
        for (key in modifiedKeys) {
            val from = before[key] ?: continue
            val to = after[key] ?: continue
            val fromSeconds = parseIsoSeconds(from) ?: continue
            val toSeconds = parseIsoSeconds(to) ?: continue
            if (toSeconds < fromSeconds) return DateChange(key, from, to)
        }
        return null
    }

    /**
     * Parses `YYYY-MM-DD`, `YYYY-MM-DDTHH:MM` or `YYYY-MM-DDTHH:MM:SS`, with an optional `Z` or
     * `+HH:MM` offset, into seconds since the Unix epoch. A value without an offset is read as UTC.
     * Returns null for anything else.
     */
    fun parseIsoSeconds(value: String): Long? {
        val match = ISO_DATE.matchEntire(value.trim()) ?: return null
        val groups = match.groupValues
        val year = groups[1].toInt()
        val month = groups[2].toInt()
        val day = groups[3].toInt()
        val hour = groups[4].ifEmpty { "0" }.toInt()
        val minute = groups[5].ifEmpty { "0" }.toInt()
        val second = groups[6].ifEmpty { "0" }.toInt()
        if (month !in 1..MAX_MONTH || day !in 1..MAX_DAY) return null
        if (hour > MAX_HOUR || minute > MAX_MINUTE || second > MAX_SECOND) return null
        val offset = offsetSeconds(groups[7]) ?: return null
        return daysFromCivil(year, month, day) * SECONDS_PER_DAY +
            hour * SECONDS_PER_HOUR + minute * SECONDS_PER_MINUTE + second - offset
    }

    private fun offsetSeconds(raw: String): Long? {
        if (raw.isEmpty() || raw == "Z") return 0L
        val sign = if (raw.startsWith("-")) -1 else 1
        val digits = raw.drop(1).replace(":", "")
        if (digits.length != 4) return null
        val hours = digits.substring(0, 2).toInt()
        val minutes = digits.substring(2, 4).toInt()
        if (hours > MAX_HOUR || minutes > MAX_MINUTE) return null
        return sign * (hours * SECONDS_PER_HOUR + minutes * SECONDS_PER_MINUTE)
    }

    /** Days since 1970-01-01 in the proleptic Gregorian calendar. */
    private fun daysFromCivil(
        year: Int,
        month: Int,
        day: Int,
    ): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yearOfEra = y - era * 400
        val shiftedMonth = (month + 9) % 12
        val dayOfYear = (153 * shiftedMonth + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097 + dayOfEra - 719_468
    }

    private fun key(heading: Heading): String = "${heading.level} ${heading.text}"

    private fun outsideFences(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        var inFence = false
        for (line in lines) {
            if (FENCE.containsMatchIn(line)) {
                inFence = !inFence
                continue
            }
            if (!inFence) out += line
        }
        return out
    }
}
