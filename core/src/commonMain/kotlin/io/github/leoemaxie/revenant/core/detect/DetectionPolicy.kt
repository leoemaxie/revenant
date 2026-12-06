package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * Tunable thresholds and scope for detection. Defaults are chosen for personal notes vaults.
 * Saved per vault with [PolicyCodec].
 *
 * @property watchedExtensions file extensions, without the dot, that are treated as notes.
 * @property ignoredDirectories directory names skipped anywhere in a path, such as sync metadata.
 * @property ignoredPaths exact files the user asked Revenant to stop watching.
 * @property maxFileBytes larger files are skipped so history stays small.
 * @property revisionsPerFile how many revisions of each file are kept for comparison and restore.
 * @property minLostLines a change must lose at least this many non blank lines to be reported,
 * except when the file is emptied.
 * @property recentEditErasedRatio share of the latest edit's added lines that must be missing for
 * the edit to count as erased.
 * @property massDeletionRatio share of a file's non blank lines that must be removed at once.
 * @property massDeletionMaxAddedRatio a mass deletion may add at most this share of the removed
 * line count; above it the change looks like a rewrite rather than a loss.
 * @property expectationTtlScans an expected write or delete that has not been seen after this many
 * scans is dropped without a finding.
 * @property markdownSignals whether Markdown structure (tasks, headings, front matter dates) counts
 * as evidence in `.md` and `.markdown` files.
 * @property movedTextRatio share of lost lines that must turn up in other notes for a finding to be
 * marked as moved text and lowered one severity step.
 * @property resemblanceLookback how many revisions before the latest are compared for a near match.
 * @property resemblanceRatio how similar the new content must be to an older revision to count as
 * a near match.
 * @property resemblanceMargin how much more similar to the older revision than to the latest one
 * the new content must be.
 * @property fullReadEvery a platform that skips unchanged files still reads every file at least
 * once every this many scans.
 */
data class DetectionPolicy(
    val watchedExtensions: Set<String> = DEFAULT_EXTENSIONS,
    val ignoredDirectories: Set<String> = DEFAULT_IGNORED_DIRECTORIES,
    val ignoredPaths: Set<VaultPath> = emptySet(),
    val maxFileBytes: Int = 1_048_576,
    val revisionsPerFile: Int = 20,
    val minLostLines: Int = 1,
    val recentEditErasedRatio: Double = 0.8,
    val massDeletionRatio: Double = 0.5,
    val massDeletionMaxAddedRatio: Double = 0.2,
    val expectationTtlScans: Int = 10,
    val markdownSignals: Boolean = true,
    val movedTextRatio: Double = 0.5,
    val resemblanceLookback: Int = 10,
    val resemblanceRatio: Double = 0.9,
    val resemblanceMargin: Double = 0.05,
    val fullReadEvery: Int = 15,
) {
    init {
        require(revisionsPerFile >= 2) { "At least two revisions per file are needed to compare" }
        require(maxFileBytes > 0) { "maxFileBytes must be positive" }
        require(minLostLines >= 1) { "minLostLines must be at least 1" }
        require(recentEditErasedRatio in 0.0..1.0) { "recentEditErasedRatio must be within 0 and 1" }
        require(massDeletionRatio in 0.0..1.0) { "massDeletionRatio must be within 0 and 1" }
        require(massDeletionMaxAddedRatio >= 0.0) { "massDeletionMaxAddedRatio must not be negative" }
        require(expectationTtlScans >= 1) { "expectationTtlScans must be at least 1" }
        require(movedTextRatio in 0.0..1.0) { "movedTextRatio must be within 0 and 1" }
        require(resemblanceLookback >= 0) { "resemblanceLookback must not be negative" }
        require(resemblanceRatio in 0.0..1.0) { "resemblanceRatio must be within 0 and 1" }
        require(resemblanceMargin in 0.0..1.0) { "resemblanceMargin must be within 0 and 1" }
        require(fullReadEvery >= 1) { "fullReadEvery must be at least 1" }
    }

    /** True when [path] should be tracked under this policy. */
    fun watches(path: VaultPath): Boolean {
        if (path in ignoredPaths) return false
        val directories = path.value.split('/').dropLast(1)
        return path.extension in watchedExtensions && directories.none { it in ignoredDirectories }
    }

    companion object {
        /** Extensions watched by default. */
        val DEFAULT_EXTENSIONS: Set<String> = setOf("md", "markdown", "txt", "org", "tex", "csv")

        /** Directories skipped by default: version control, editor state, sync metadata, Revenant. */
        val DEFAULT_IGNORED_DIRECTORIES: Set<String> =
            setOf(".git", ".obsidian", ".trash", ".stfolder", ".stversions", ".revenant", "node_modules")
    }
}
