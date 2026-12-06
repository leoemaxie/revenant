package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * A file name pattern a sync tool uses for conflict copies.
 *
 * The [regex] is matched against the file name without its extension, and its first group is the
 * original's name without the extension. An [ambiguous] pattern also matches ordinary names, such
 * as `Chapter 2`, so the engine only trusts it when the copy is similar to the original.
 */
data class ConflictPattern(
    val tool: String,
    val regex: Regex,
    val ambiguous: Boolean,
)

/**
 * Finds the original a conflict copy belongs to. Only the directory and the extension of the
 * original must match the copy. Marker words are matched without regard to case.
 */
object ConflictCopies {
    /**
     * A possible original for a conflict copy.
     *
     * @property originalPath where the original note would be.
     * @property tool the sync tool whose naming matched, for the user.
     */
    data class Match(
        val originalPath: VaultPath,
        val tool: String,
        val ambiguous: Boolean,
    )

    private val ignoreCase = setOf(RegexOption.IGNORE_CASE)

    /** Known patterns, most specific first. */
    val patterns: List<ConflictPattern> =
        listOf(
            // Syncthing: <name>.sync-conflict-<YYYYMMDD>-<HHMMSS>-<first 7 characters of the device ID>.<ext>
            ConflictPattern(
                "Syncthing",
                Regex("""^(.+)\.sync-conflict-\d{8}-\d{6}-[A-Z0-9]{7}$""", ignoreCase),
                ambiguous = false,
            ),
            // Dropbox: <name> (<owner>'s conflicted copy <YYYY-MM-DD>).<ext>, sometimes with a counter.
            ConflictPattern(
                "Dropbox",
                Regex(
                    """^(.+?) \([^()]*['’]s conflicted copy \d{4}-\d{2}-\d{2}(?: \d+)?\)(?: \(\d+\))?$""",
                    ignoreCase,
                ),
                ambiguous = false,
            ),
            // Nextcloud and ownCloud desktop clients: <name> (conflicted copy <YYYY-MM-DD> <HHMMSS>).<ext>
            ConflictPattern(
                "Nextcloud",
                Regex("""^(.+?) \(conflicted copy \d{4}-\d{2}-\d{2} \d{6}\)$""", ignoreCase),
                ambiguous = false,
            ),
            // Older ownCloud clients: <name>_conflict-<YYYYMMDD>-<HHMMSS>.<ext>
            ConflictPattern(
                "ownCloud",
                Regex("""^(.+)_conflict-\d{8}-\d{6}$""", ignoreCase),
                ambiguous = false,
            ),
            // Obsidian Sync with conflict files turned on: <name> (Conflicted copy <device> <timestamp>).<ext>
            ConflictPattern(
                "Obsidian Sync",
                Regex("""^(.+?) \(conflicted copy [^()]+\)$""", ignoreCase),
                ambiguous = false,
            ),
            // OneDrive: <name>-<COMPUTERNAME>.<ext>. Computer names are upper case, so this is case sensitive.
            ConflictPattern(
                "OneDrive",
                Regex("""^(.+?)-([A-Z0-9-]*[A-Z][A-Z0-9-]*)$"""),
                ambiguous = true,
            ),
            // iCloud Drive: <name> 2.<ext>
            ConflictPattern(
                "iCloud Drive",
                Regex("""^(.+) (?:[2-9]|[1-9]\d+)$"""),
                ambiguous = true,
            ),
            // Google Drive for desktop: <name> (1).<ext>
            ConflictPattern(
                "Google Drive",
                Regex("""^(.+) \(\d+\)$"""),
                ambiguous = true,
            ),
        )

    /** The first plausible original for [path], or null when no pattern matches. */
    fun match(path: VaultPath): Match? = candidates(path).firstOrNull()

    /** Every plausible original for [path], in pattern order. The engine uses the first one it tracks. */
    fun candidates(path: VaultPath): List<Match> {
        val name = path.fileName
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        val directory = path.value.substringBeforeLast('/', missingDelimiterValue = "")
        val prefix = if (directory.isEmpty()) "" else "$directory/"
        return patterns
            .mapNotNull { pattern ->
                val base =
                    pattern.regex
                        .matchEntire(stem)
                        ?.groupValues
                        ?.get(1)
                        ?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                val original =
                    try {
                        VaultPath.of(prefix + base + extension)
                    } catch (_: IllegalArgumentException) {
                        return@mapNotNull null
                    }
                if (original == path) null else Match(original, pattern.tool, pattern.ambiguous)
            }.distinctBy { it.originalPath }
    }
}
