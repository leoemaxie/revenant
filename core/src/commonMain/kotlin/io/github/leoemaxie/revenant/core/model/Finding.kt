package io.github.leoemaxie.revenant.core.model

/** What kind of silent data loss a [Finding] describes. */
enum class FindingKind(
    val title: String,
) {
    /** The file went back to an older version it already had. A stale copy came back. */
    RESURRECTED("A stale version came back"),

    /** Another edit replaced the latest edit instead of merging with it. */
    LOST_UPDATE("A newer edit was overwritten"),

    /** The file still exists but all of its text is gone. */
    EMPTIED("The note was emptied"),

    /** Most of the file was removed in one change, with almost nothing added. */
    MASS_DELETION("Most of the note disappeared"),

    /** The file disappeared from the vault. */
    VANISHED("The note vanished"),

    /** A sync tool saved a second copy of the note because two devices edited it at once. */
    CONFLICT_COPY("A sync conflict left a copy"),

    /** A canary counter went backwards, so the sync tool served older data than it had before. */
    SYNC_ROLLBACK("Sync served old data"),
}

/** How urgently a finding needs attention. Ordered from least to most severe. */
enum class Severity {
    LOW,
    MEDIUM,
    HIGH,
    ;

    /** The next level up, capped at [HIGH]. */
    fun raised(): Severity = entries[minOf(ordinal + 1, entries.lastIndex)]

    /** The next level down, capped at [LOW]. */
    fun lowered(): Severity = entries[maxOf(ordinal - 1, 0)]
}

/** Where the user is with a finding. */
enum class FindingStatus {
    OPEN,
    RESTORED,
    MERGED,
    DISMISSED,
}

/**
 * Why a finding stopped being open.
 *
 * @property status the status a finding takes when it is resolved for this reason.
 * @property undoable true for dismissals that wrote nothing to the vault, so the user can reopen
 * the finding.
 */
enum class ResolutionReason(
    val status: FindingStatus,
    val undoable: Boolean,
) {
    /** The overwritten version was written back. */
    RESTORED(FindingStatus.RESTORED, false),

    /** Both versions were merged and written back. */
    MERGED(FindingStatus.MERGED, false),

    /** Some of the lost blocks were written back. */
    PARTIAL_RESTORE(FindingStatus.RESTORED, false),

    /** The user made the change on purpose. */
    INTENTIONAL(FindingStatus.DISMISSED, true),

    /** The finding was wrong. Counted per kind so rules can be tuned. */
    FALSE_ALARM(FindingStatus.DISMISSED, true),

    /** The user already repaired the note some other way. */
    ALREADY_FIXED(FindingStatus.DISMISSED, true),

    /** The note turned up under another path. Set by the engine for renames across scans. */
    FOUND_ELSEWHERE(FindingStatus.DISMISSED, false),

    /** A conflict copy was merged into its original and removed. */
    CONFLICT_MERGED(FindingStatus.MERGED, false),

    /** The original was kept and the conflict copy removed. */
    KEPT_ORIGINAL(FindingStatus.DISMISSED, false),

    /** The conflict copy replaced the original and was then removed. */
    KEPT_COPY(FindingStatus.RESTORED, false),
}

/**
 * Why and when a finding stopped being open.
 *
 * @property note optional plain text shown with the resolution, such as "3 of 5 blocks brought back".
 */
data class Resolution(
    val reason: ResolutionReason,
    val note: String?,
    val atMillis: Long,
)

/**
 * A single piece of evidence behind a finding. Every signal is computed by plain, deterministic
 * code and can be explained to the user in one sentence.
 */
sealed interface Signal {
    /** A short plain sentence that explains the evidence. */
    val description: String

    /** The incoming content is byte for byte identical to an older revision. */
    data class MatchesOlderRevision(
        val revisionId: String,
        val revisionsBack: Int,
    ) : Signal {
        override val description: String
            get() = "The new content is identical to a version from $revisionsBack saves ago."
    }

    /** The incoming file reports an older modification time than the version it replaced. */
    data class ClockWentBackwards(
        val byMillis: Long,
    ) : Signal {
        override val description: String
            get() = "The file's modification time went backwards by ${byMillis / MILLIS_PER_SECOND} s."
    }

    /** Most of the lines added by the latest edit are missing from the incoming content. */
    data class RecentEditErased(
        val erasedLines: Int,
        val addedLines: Int,
    ) : Signal {
        override val description: String
            get() = "$erasedLines of the $addedLines lines added in the latest edit are gone."
    }

    /** A large share of the file was removed in one change. */
    data class MassDeletion(
        val removedLines: Int,
        val previousLines: Int,
    ) : Signal {
        override val description: String
            get() = "$removedLines of $previousLines lines were removed at once."
    }

    /** The file has no text left. */
    data object Emptied : Signal {
        override val description: String get() = "The file no longer contains any text."
    }

    /** The file is no longer present in the vault. */
    data object Vanished : Signal {
        override val description: String get() = "The file is no longer in the vault."
    }

    /** The incoming content is almost the same as an older revision, but not identical. */
    data class ResemblesOlderRevision(
        val revisionId: String,
        val revisionsBack: Int,
        val percent: Int,
    ) : Signal {
        override val description: String
            get() = "The new content is $percent% the same as a version from $revisionsBack saves ago."
    }

    /** Some of the lost lines turned up in other notes during the same scan. */
    data class TextMovedTo(
        val paths: List<VaultPath>,
        val movedLines: Int,
        val lostLines: Int,
    ) : Signal {
        override val description: String
            get() = "$movedLines of the $lostLines lost lines now appear in ${paths.joinToString(", ")}."
    }

    /** Finished Markdown tasks turned back into open tasks. */
    data class TasksReopened(
        val count: Int,
    ) : Signal {
        override val description: String
            get() = if (count == 1) "1 finished task is open again." else "$count finished tasks are open again."
    }

    /** Markdown headings disappeared without being renamed in place. */
    data class HeadingsLost(
        val headings: List<String>,
    ) : Signal {
        override val description: String
            get() =
                if (headings.size == 1) {
                    "The heading \"${headings.single()}\" is gone."
                } else {
                    "${headings.size} headings are gone: ${headings.joinToString(", ") { "\"$it\"" }}."
                }
    }

    /** A date in the note's front matter, such as `updated`, went backwards. */
    data class FrontMatterDateWentBack(
        val key: String,
        val from: String,
        val to: String,
    ) : Signal {
        override val description: String
            get() = "The \"$key\" date in the front matter went back from $from to $to."
    }

    /** A sync tool saved a conflict copy next to the original. */
    data class ConflictCopy(
        val tool: String,
    ) : Signal {
        override val description: String
            get() = "$tool saved a second copy when two devices edited this note at once."
    }

    /** A device's canary counter, which only ever goes up, was seen going down. */
    data class CanaryWentBackwards(
        val deviceId: String,
        val label: String,
        val from: Long,
        val to: Long,
    ) : Signal {
        override val description: String
            get() = "The counter written by $label went back from $from to $to."
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}

/**
 * A suspected silent overwrite or loss, with everything needed to explain and undo it.
 *
 * @property overwrittenRevisionId the revision whose content was lost and can be restored. For a
 * [FindingKind.CONFLICT_COPY] it is the copy's revision, stored under [relatedPath].
 * @property incomingRevisionId the revision that replaced it, or null when the file vanished.
 * @property baseRevisionId the best known common ancestor, used for a three way merge.
 * @property lostLines lines present in the overwritten revision but missing afterwards.
 * @property relatedPath a second file involved: the conflict copy, or the note that received the
 * most moved text.
 * @property resolution why and when the finding was resolved, or null while it is open or when it
 * was resolved before resolutions were recorded.
 */
data class Finding(
    val id: String,
    val path: VaultPath,
    val kind: FindingKind,
    val severity: Severity,
    val detectedAtMillis: Long,
    val overwrittenRevisionId: String,
    val incomingRevisionId: String?,
    val baseRevisionId: String?,
    val signals: List<Signal>,
    val lostLines: List<String>,
    val status: FindingStatus = FindingStatus.OPEN,
    val relatedPath: VaultPath? = null,
    val resolution: Resolution? = null,
)
