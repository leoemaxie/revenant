package io.github.leoemaxie.revenant.core.text

/**
 * Splits [text] into lines for comparison.
 *
 * Windows (`\r\n`) and old Mac (`\r`) line endings are treated like `\n`, so a sync tool that only
 * rewrites line endings is not reported as data loss. A trailing newline does not create an extra
 * empty line, and empty text has no lines.
 */
fun splitLines(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    return if (lines.last().isEmpty()) lines.dropLast(1) else lines
}

/** True when the line carries content worth counting, meaning it is not blank. */
internal fun String.isMeaningful(): Boolean = isNotBlank()

/**
 * Returns the elements of [source] that have no matching element in [pool], respecting how many
 * times each element occurs. For example `[a, a, b]` minus `[a]` is `[a, b]`.
 */
internal fun multisetMinus(
    source: List<String>,
    pool: List<String>,
): List<String> {
    val remaining = HashMap<String, Int>()
    for (line in pool) remaining[line] = (remaining[line] ?: 0) + 1
    val missing = ArrayList<String>()
    for (line in source) {
        val count = remaining[line] ?: 0
        if (count > 0) remaining[line] = count - 1 else missing += line
    }
    return missing
}
