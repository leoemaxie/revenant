package io.github.leoemaxie.revenant.core.engine

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.VaultPath

/** The ways a finding can be fixed by changing files. */
enum class Fix {
    /** Write the overwritten version back. */
    RESTORE,

    /** Write a three way merge of both versions. For a conflict copy, merge it into the original. */
    MERGE,

    /** Write the current text with only some lost blocks brought back. */
    PARTIAL,

    /** Keep the original note and remove the conflict copy. */
    KEEP_ORIGINAL,

    /** Replace the original with the conflict copy and remove the copy. */
    KEEP_COPY,
}

/** A fix the user chose, with whatever detail it needs. */
sealed interface FixChoice {
    /** The kind of fix. */
    val fix: Fix

    /** See [Fix.RESTORE]. */
    data object Restore : FixChoice {
        override val fix: Fix get() = Fix.RESTORE
    }

    /** See [Fix.MERGE]. */
    data object Merge : FixChoice {
        override val fix: Fix get() = Fix.MERGE
    }

    /** See [Fix.PARTIAL]. [selected] holds the indexes of the hunks to bring back. */
    data class Partial(
        val selected: Set<Int>,
    ) : FixChoice {
        override val fix: Fix get() = Fix.PARTIAL
    }

    /** See [Fix.KEEP_ORIGINAL]. */
    data object KeepOriginal : FixChoice {
        override val fix: Fix get() = Fix.KEEP_ORIGINAL
    }

    /** See [Fix.KEEP_COPY]. */
    data object KeepCopy : FixChoice {
        override val fix: Fix get() = Fix.KEEP_COPY
    }

    companion object {
        /** The choice for a [fix] that needs no detail, or null for [Fix.PARTIAL]. */
        fun of(fix: Fix): FixChoice? =
            when (fix) {
                Fix.RESTORE -> Restore
                Fix.MERGE -> Merge
                Fix.PARTIAL -> null
                Fix.KEEP_ORIGINAL -> KeepOriginal
                Fix.KEEP_COPY -> KeepCopy
            }
    }
}

/**
 * Exactly what applying a fix changes in the vault. Platform code performs it in this order:
 * register it with [RevenantEngine.commit], write [writeText] to [writePath], then delete
 * [deletePath].
 */
data class FixAction(
    val finding: Finding,
    val writePath: VaultPath?,
    val writeText: String?,
    val deletePath: VaultPath?,
    val resolution: Resolution,
)
