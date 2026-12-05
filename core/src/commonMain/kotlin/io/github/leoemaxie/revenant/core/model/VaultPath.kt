package io.github.leoemaxie.revenant.core.model

import kotlin.jvm.JvmInline

/**
 * A file location relative to the root of a watched vault.
 *
 * Paths always use `/` as the separator, never start with `/`, and never contain `.` or `..`
 * segments, so the same note has the same [VaultPath] on every platform.
 */
@JvmInline
value class VaultPath private constructor(
    val value: String,
) : Comparable<VaultPath> {
    /** The last path segment, for example `ideas.md` for `notes/ideas.md`. */
    val fileName: String get() = value.substringAfterLast('/')

    /** The extension in lower case without the dot, or an empty string when there is none. */
    val extension: String
        get() = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()

    override fun compareTo(other: VaultPath): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        /**
         * Normalizes [raw] into a [VaultPath].
         *
         * Backslashes become `/`, repeated and leading separators are removed and `.` segments are
         * dropped. A `..` segment is rejected because a vault path must never escape the vault.
         *
         * @throws IllegalArgumentException when [raw] is blank or contains a `..` segment.
         */
        fun of(raw: String): VaultPath {
            val segments =
                raw
                    .replace('\\', '/')
                    .split('/')
                    .filter { it.isNotEmpty() && it != "." }
            require(segments.isNotEmpty()) { "A vault path must name a file: '$raw'" }
            require(segments.none { it == ".." }) { "A vault path must not leave the vault: '$raw'" }
            return VaultPath(segments.joinToString("/"))
        }
    }
}
