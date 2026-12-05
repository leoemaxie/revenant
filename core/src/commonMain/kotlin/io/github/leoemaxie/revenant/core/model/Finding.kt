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
}

/** How urgently a finding needs attention. Ordered from least to most severe. */
enum class Severity {
    LOW,
    MEDIUM,
    HIGH,
    ;

    /** The next level up, capped at [HIGH]. */
    fun raised(): Severity = entries[minOf(ordinal + 1, entries.lastIndex)]
}

/** Where the user is with a finding. */
enum class FindingStatus {
    OPEN,
    RESTORED,
    MERGED,
    DISMISSED,
}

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

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}

/**
 * A suspected silent overwrite or loss, with everything needed to explain and undo it.
 *
 * @property overwrittenRevisionId the revision whose content was lost and can be restored.
 * @property incomingRevisionId the revision that replaced it, or null when the file vanished.
 * @property baseRevisionId the best known common ancestor, used for a three way merge.
 * @property lostLines lines present in the overwritten revision but missing afterwards.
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
)
