package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * Tunable thresholds and scope for detection. Defaults are chosen for personal notes vaults.
 *
 * @property watchedExtensions file extensions, without the dot, that are treated as notes.
 * @property ignoredDirectories directory names skipped anywhere in a path, such as sync metadata.
 * @property maxFileBytes larger files are skipped so history stays small.
 * @property revisionsPerFile how many revisions of each file are kept for comparison and restore.
 * @property minLostLines a change must lose at least this many non blank lines to be reported,
 * except when the file is emptied.
 * @property recentEditErasedRatio share of the latest edit's added lines that must be missing for
 * the edit to count as erased.
 * @property massDeletionRatio share of a file's non blank lines that must be removed at once.
 * @property massDeletionMaxAddedRatio a mass deletion may add at most this share of the removed
 * line count; above it the change looks like a rewrite rather than a loss.
 */
data class DetectionPolicy(
    val watchedExtensions: Set<String> = setOf("md", "markdown", "txt", "org", "tex", "csv"),
    val ignoredDirectories: Set<String> =
        setOf(".git", ".obsidian", ".trash", ".stfolder", ".stversions", ".revenant", "node_modules"),
    val maxFileBytes: Int = 1_048_576,
    val revisionsPerFile: Int = 20,
    val minLostLines: Int = 1,
    val recentEditErasedRatio: Double = 0.8,
    val massDeletionRatio: Double = 0.5,
    val massDeletionMaxAddedRatio: Double = 0.2,
) {
    init {
        require(revisionsPerFile >= 2) { "At least two revisions per file are needed to compare" }
        require(maxFileBytes > 0) { "maxFileBytes must be positive" }
        require(recentEditErasedRatio in 0.0..1.0) { "recentEditErasedRatio must be within 0 and 1" }
        require(massDeletionRatio in 0.0..1.0) { "massDeletionRatio must be within 0 and 1" }
    }

    /** True when [path] should be tracked under this policy. */
    fun watches(path: VaultPath): Boolean {
        val directories = path.value.split('/').dropLast(1)
        return path.extension in watchedExtensions && directories.none { it in ignoredDirectories }
    }
}
