package io.github.leoemaxie.revenant.core.store

import io.github.leoemaxie.revenant.core.canary.CanaryState
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * What changed in a store since the last [RevisionStore.drainDirty].
 *
 * @property paths files whose history changed or was created.
 * @property removedPaths files whose history was dropped or moved away.
 * @property index true when anything other than histories changed: findings, missing files,
 * expectations, canary state or pruned counts.
 */
data class DirtySet(
    val paths: Set<VaultPath>,
    val removedPaths: Set<VaultPath>,
    val index: Boolean,
) {
    /** True when nothing changed. */
    val isEmpty: Boolean get() = paths.isEmpty() && removedPaths.isEmpty() && !index
}

/**
 * Everything Revenant remembers about one vault: file histories, files known to be missing,
 * findings, changes Revenant is about to make itself, canary state and counts of pruned findings.
 *
 * The store is in memory. Platforms persist it with [StoreCodec], either as one snapshot or split
 * into an index and one blob per file, so every target shares one storage format.
 *
 * This class is not thread safe. Call it from one coroutine or thread at a time.
 */
class RevisionStore(
    revisionsPerFile: Int = DEFAULT_REVISIONS_PER_FILE,
) {
    /** How many revisions of each file are kept, not counting revisions pinned by open findings. */
    var revisionsPerFile: Int = revisionsPerFile
        private set

    private val histories = LinkedHashMap<VaultPath, ArrayDeque<Revision>>()
    private val missing = LinkedHashSet<VaultPath>()
    private val findings = LinkedHashMap<String, Finding>()
    private val expectations = LinkedHashMap<VaultPath, PendingExpectation>()
    private val canaries = LinkedHashMap<String, CanaryState>()
    private val prunedCounts = LinkedHashMap<String, Long>()

    private val dirtyPaths = LinkedHashSet<VaultPath>()
    private val removedPaths = LinkedHashSet<VaultPath>()
    private var indexDirty = false

    init {
        require(revisionsPerFile >= 2) { "At least two revisions per file are needed to compare" }
    }

    /**
     * Changes how many revisions are kept per file and trims every history to the new limit.
     * Revisions pinned by open findings are kept.
     */
    fun setRevisionsPerFile(limit: Int) {
        require(limit >= 2) { "At least two revisions per file are needed to compare" }
        if (limit == revisionsPerFile) return
        revisionsPerFile = limit
        histories.forEach { (path, history) -> trim(path, history) }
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
        dirtyPaths += revision.path
        removedPaths -= revision.path
        trim(revision.path, history)
    }

    /** True when [path] was tracked and is currently missing from the vault. */
    fun isMissing(path: VaultPath): Boolean = path in missing

    /** Records whether [path] is currently missing from the vault. */
    fun setMissing(
        path: VaultPath,
        isMissing: Boolean,
    ) {
        val changed = if (isMissing) missing.add(path) else missing.remove(path)
        if (changed) indexDirty = true
    }

    /**
     * Stops tracking [path]: drops its history, its missing flag and any expectation. When an open
     * finding still needs the history, the history is kept and the path is marked missing instead.
     *
     * @return true when the history was dropped.
     */
    fun forget(path: VaultPath): Boolean {
        if (expectations.remove(path) != null) indexDirty = true
        if (pinnedIds(path).isNotEmpty()) {
            setMissing(path, true)
            return false
        }
        if (histories.remove(path) != null) {
            dirtyPaths -= path
            removedPaths += path
        }
        setMissing(path, false)
        return true
    }

    /**
     * Moves the history of [from] to [to], for a note that was renamed or moved.
     *
     * Revisions keep their ids. If [to] already has revisions, which happens when the rename is
     * noticed after [to] was baselined, they are appended after the moved ones, skipping any that
     * repeat the last moved content. Findings, conflict copy links and expectations on [from] move
     * to [to] as well, so finding ids and links keep working.
     */
    fun rename(
        from: VaultPath,
        to: VaultPath,
    ) {
        if (from == to) return
        val moved = histories.remove(from) ?: return
        val merged = ArrayDeque<Revision>()
        moved.forEach { merged.addLast(it.copy(path = to)) }
        histories[to]?.forEach { revision -> if (merged.lastOrNull()?.hash != revision.hash) merged.addLast(revision) }
        histories[to] = merged
        missing.remove(from)
        missing.remove(to)
        for ((id, finding) in findings.entries.toList()) {
            val newPath = if (finding.path == from) to else finding.path
            val newRelated = if (finding.relatedPath == from) to else finding.relatedPath
            if (newPath != finding.path || newRelated != finding.relatedPath) {
                findings[id] = finding.copy(path = newPath, relatedPath = newRelated)
            }
        }
        expectations.remove(from)?.let { pending ->
            if (to !in expectations) {
                val change =
                    when (val old = pending.change) {
                        is ExpectedChange.Write -> old.copy(path = to)
                        is ExpectedChange.Delete -> old.copy(path = to)
                    }
                expectations[to] = pending.copy(change = change)
            }
        }
        dirtyPaths -= from
        removedPaths += from
        dirtyPaths += to
        removedPaths -= to
        indexDirty = true
        trim(to, merged)
    }

    /** All findings, newest first. */
    fun findings(): List<Finding> = findings.values.sortedByDescending { it.detectedAtMillis }

    /** Looks up a finding by id. */
    fun finding(id: String): Finding? = findings[id]

    /** Adds [finding], replacing any finding with the same id. */
    fun putFinding(finding: Finding) {
        findings[finding.id] = finding
        indexDirty = true
    }

    /** Removes the findings with [ids]. Their revisions are no longer pinned. */
    fun removeFindings(ids: Collection<String>) {
        val touched = ids.mapNotNull { findings.remove(it) }
        if (touched.isEmpty()) return
        indexDirty = true
        touched.flatMap { listOfNotNull(it.path, it.relatedPath) }.distinct().forEach { path ->
            histories[path]?.let { trim(path, it) }
        }
    }

    /** Changes the status of a finding. Returns the updated finding, or null when it is unknown. */
    fun updateStatus(
        id: String,
        status: FindingStatus,
    ): Finding? = resolveFinding(id, findings[id]?.resolution.takeIf { status != FindingStatus.OPEN }, status)

    /**
     * Sets the [resolution] of a finding and its [status], which defaults to the status that
     * belongs to the resolution's reason. A null resolution with [FindingStatus.OPEN] reopens it.
     * Returns the updated finding, or null when it is unknown.
     */
    fun resolveFinding(
        id: String,
        resolution: Resolution?,
        status: FindingStatus = resolution?.reason?.status ?: FindingStatus.OPEN,
    ): Finding? {
        val updated = findings[id]?.copy(status = status, resolution = resolution) ?: return null
        findings[id] = updated
        indexDirty = true
        listOfNotNull(updated.path, updated.relatedPath).forEach { path -> histories[path]?.let { trim(path, it) } }
        return updated
    }

    /** Registers a change Revenant is about to make, replacing any earlier one for the same path. */
    fun expect(change: ExpectedChange) {
        expectations[change.path] = PendingExpectation(change, scansWaited = 0)
        indexDirty = true
    }

    /** The change Revenant expects at [path], if any. */
    fun expectation(path: VaultPath): ExpectedChange? = expectations[path]?.change

    /** Forgets the expectation for [path]. */
    fun clearExpectation(path: VaultPath) {
        if (expectations.remove(path) != null) indexDirty = true
    }

    /** Every pending expectation, in registration order. */
    fun expectations(): List<PendingExpectation> = expectations.values.toList()

    /**
     * Counts one more scan for every pending expectation and drops those that have waited [ttlScans]
     * scans or more. Returns the dropped changes.
     */
    fun ageExpectations(ttlScans: Int): List<ExpectedChange> {
        if (expectations.isEmpty()) return emptyList()
        val dropped = ArrayList<ExpectedChange>()
        for ((path, pending) in expectations.entries.toList()) {
            val waited = pending.scansWaited + 1
            if (waited >= ttlScans) {
                expectations.remove(path)
                dropped += pending.change
            } else {
                expectations[path] = pending.copy(scansWaited = waited)
            }
        }
        indexDirty = true
        return dropped
    }

    /** What is known about every device's canary. */
    fun canaryStates(): List<CanaryState> = canaries.values.toList()

    /**
     * Replaces the canary states. A change that only moves `lastSeenAtMillis` forward by less than
     * [seenGranularityMillis] does not mark the store dirty, so a quiet canary does not cause a save
     * after every scan.
     */
    fun setCanaryStates(
        states: List<CanaryState>,
        seenGranularityMillis: Long = DEFAULT_SEEN_GRANULARITY_MILLIS,
    ) {
        val before = canaries.toMap()
        canaries.clear()
        states.forEach { canaries[it.deviceId] = it }
        val meaningful =
            before.keys != canaries.keys ||
                canaries.values.any { state ->
                    val old = before[state.deviceId] ?: return@any true
                    val sameExceptSeen = old.copy(lastSeenAtMillis = state.lastSeenAtMillis) == state
                    !sameExceptSeen || state.lastSeenAtMillis - old.lastSeenAtMillis >= seenGranularityMillis
                }
        if (meaningful) indexDirty = true
    }

    /** Totals kept from findings that were pruned, keyed by a name chosen by the caller. */
    fun prunedCounts(): Map<String, Long> = prunedCounts.toMap()

    /** Adds [counts] to the pruned totals. */
    fun addPrunedCounts(counts: Map<String, Long>) {
        if (counts.isEmpty()) return
        counts.forEach { (key, value) -> prunedCounts[key] = (prunedCounts[key] ?: 0L) + value }
        indexDirty = true
    }

    /** Returns what changed since the previous call and starts tracking afresh. */
    fun drainDirty(): DirtySet {
        val result = DirtySet(dirtyPaths.toSet(), removedPaths.toSet(), indexDirty)
        dirtyPaths.clear()
        removedPaths.clear()
        indexDirty = false
        return result
    }

    /** Marks everything as changed, for example after a migration that must rewrite every blob. */
    fun markAllDirty() {
        dirtyPaths += histories.keys
        indexDirty = true
    }

    internal fun missingPaths(): Set<VaultPath> = missing.toSet()

    internal fun restoreExpectation(pending: PendingExpectation) {
        expectations[pending.change.path] = pending
    }

    internal fun restorePrunedCount(
        key: String,
        value: Long,
    ) {
        prunedCounts[key] = value
    }

    /** Revision ids of [path] that an open finding needs, including conflict copies stored there. */
    private fun pinnedIds(path: VaultPath): Set<String> =
        findings.values
            .filter { it.status == FindingStatus.OPEN && (it.path == path || it.relatedPath == path) }
            .flatMap { listOfNotNull(it.overwrittenRevisionId, it.incomingRevisionId, it.baseRevisionId) }
            .toSet()

    private fun trim(
        path: VaultPath,
        history: ArrayDeque<Revision>,
    ) {
        if (history.size <= revisionsPerFile) return
        val pinned = pinnedIds(path)
        val iterator = history.iterator()
        var excess = history.size - revisionsPerFile
        // The newest revision is never dropped; it is the reference for the next change.
        val newest = history.last()
        var trimmed = false
        while (excess > 0 && iterator.hasNext()) {
            val revision = iterator.next()
            if (revision !== newest && revision.id !in pinned) {
                iterator.remove()
                excess--
                trimmed = true
            }
        }
        if (trimmed) dirtyPaths += path
    }

    companion object {
        const val DEFAULT_REVISIONS_PER_FILE: Int = 20

        /** How far `lastSeenAtMillis` of a canary must move before it alone is worth a save. */
        const val DEFAULT_SEEN_GRANULARITY_MILLIS: Long = 10 * 60_000L
    }
}
