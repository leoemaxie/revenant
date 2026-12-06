package io.github.leoemaxie.revenant.core.store

import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * A change Revenant is about to make to the vault itself. The engine treats the matching change
 * as intentional, so a restore or a cleanup is never reported as a loss. Expectations are saved
 * with the store, so they survive a restart between the write and the next scan.
 */
sealed interface ExpectedChange {
    /** The file the change applies to. */
    val path: VaultPath

    /** Revenant will write content with [hash] to [path]. */
    data class Write(
        override val path: VaultPath,
        val hash: ContentHash,
    ) : ExpectedChange

    /** Revenant will delete [path]. */
    data class Delete(
        override val path: VaultPath,
    ) : ExpectedChange
}

/**
 * An expectation and how many scans have passed without seeing it.
 *
 * @property scansWaited complete scans since the expectation was registered.
 */
data class PendingExpectation(
    val change: ExpectedChange,
    val scansWaited: Int,
)
