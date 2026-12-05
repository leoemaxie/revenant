package io.github.leoemaxie.revenant.core.store

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * Everything Revenant remembers about one vault: file histories, files known to be missing, and
 * findings.
 *
 * The store is in memory. Platforms persist it by saving [StoreCodec.encode] output and loading it
 * back with [StoreCodec.decode], so every target shares one storage format.
 *
 * This class is not thread safe. Call it from one coroutine or thread at a time.
 */
class RevisionStore(
    private val revisionsPerFile: Int = DEFAULT_REVISIONS_PER_FILE,
) {
    private val histories = LinkedHashMap<VaultPath, ArrayDeque<Revision>>()
    private val missing = LinkedHashSet<VaultPath>()
    private val findings = LinkedHashMap<String, Finding>()

    init {
        require(revisionsPerFile >= 2) { "At least two revisions per file are needed to compare" }
    }

    /** Paths with at least one recorded revision, sorted. */
    fun trackedPaths(): List<VaultPath> = histories.keys.sorted()

    /** Revisions of [path], oldest first. Empty when the path is unknown. */
    fun history(path: VaultPath): List<Revision> = histories[path]?.toList().orEmpty()

    /** The newest revision of [path], or null when the path is unknown. */
    fun latest(path: VaultPath): Revision? = histories[path]?.lastOrNull()

    /** Looks up a revision of [path] by its id. */
    fun revision(
        path: VaultPath,
        id: String,
    ): Revision? = histories[path]?.firstOrNull { it.id == id }

    /**
     * Appends [revision] to its file's history and drops the oldest revisions beyond the limit.
     *
     * Revisions referenced by an open finding are never dropped, so a restore is always possible.
     */
    fun append(revision: Revision) {
        val history = histories.getOrPut(revision.path) { ArrayDeque() }
        history.addLast(revision)
        trim(revision.path, history)
    }

    /** True when [path] was tracked and is currently missing from the vault. */
    fun isMissing(path: VaultPath): Boolean = path in missing

    /** Records whether [path] is currently missing from the vault. */
    fun setMissing(
        path: VaultPath,
        isMissing: Boolean,
    ) {
        if (isMissing) missing += path else missing -= path
    }

    /** All findings, newest first. */
    fun findings(): List<Finding> = findings.values.sortedByDescending { it.detectedAtMillis }

    /** Looks up a finding by id. */
    fun finding(id: String): Finding? = findings[id]

    /** Adds [finding], replacing any finding with the same id. */
    fun putFinding(finding: Finding) {
        findings[finding.id] = finding
    }

    /** Changes the status of a finding. Returns the updated finding, or null when it is unknown. */
    fun updateStatus(
        id: String,
        status: FindingStatus,
    ): Finding? {
        val updated = findings[id]?.copy(status = status) ?: return null
        findings[id] = updated
        updated.path.let { path -> histories[path]?.let { trim(path, it) } }
        return updated
    }

    internal fun missingPaths(): Set<VaultPath> = missing.toSet()

    private fun trim(
        path: VaultPath,
        history: ArrayDeque<Revision>,
    ) {
        if (history.size <= revisionsPerFile) return
        val pinned =
            findings.values
                .filter { it.path == path && it.status == FindingStatus.OPEN }
                .flatMap { listOfNotNull(it.overwrittenRevisionId, it.incomingRevisionId, it.baseRevisionId) }
                .toSet()
        val iterator = history.iterator()
        var excess = history.size - revisionsPerFile
        // The newest revision is never dropped; it is the reference for the next change.
        val newest = history.last()
        while (excess > 0 && iterator.hasNext()) {
            val revision = iterator.next()
            if (revision !== newest && revision.id !in pinned) {
                iterator.remove()
                excess--
            }
        }
    }

    companion object {
        const val DEFAULT_REVISIONS_PER_FILE: Int = 20
    }
}
