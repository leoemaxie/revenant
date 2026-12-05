package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.engine.RevenantEngine
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import io.github.leoemaxie.revenant.core.store.StoreFormatException
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Summary of the most recent scan, for the status line. */
data class ScanSummary(
    val atMillis: Long,
    val tracked: Int,
    val changed: Int,
    val skipped: Int,
)

/** Everything the vault screens render. */
data class VaultUiState(
    val supportsVaults: Boolean,
    val vaultLabel: String? = null,
    val scanning: Boolean = false,
    val lastScan: ScanSummary? = null,
    val findings: List<Finding> = emptyList(),
    val message: String? = null,
) {
    val openFindings: Int get() = findings.count { it.status == FindingStatus.OPEN }
}

/** The two ways a finding can be fixed by writing to the file. */
enum class Fix { RESTORE, MERGE }

/**
 * Watches the user's vault: polls it, runs the engine, persists history and applies fixes.
 *
 * All engine access runs on [engineDispatcher], which must be serial because the engine is not
 * thread safe. The default is a single threaded view of [Dispatchers.Default].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VaultController(
    private val services: PlatformServices,
    private val scope: CoroutineScope,
    private val policy: DetectionPolicy = DetectionPolicy(),
    private val pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MILLIS,
    private val engineDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    private val mutableState = MutableStateFlow(VaultUiState(supportsVaults = services.supportsVaults))

    /** The current screen state. */
    val state: StateFlow<VaultUiState> = mutableState.asStateFlow()

    private var engine = RevenantEngine(RevisionStore(policy.revisionsPerFile), policy)
    private var vault: VaultAccess? = null
    private var pollJob: Job? = null

    /** Reopens the previous vault, if any, and starts watching it. */
    fun start() {
        scope.launch { services.restoreVault()?.let { attach(it) } }
    }

    /** Lets the user choose a vault folder and starts watching it. */
    fun chooseVault() {
        scope.launch {
            val chosen = runCatchingUserAction("Could not open that folder") { services.pickVault() }
            chosen?.let { attach(it) }
        }
    }

    /** Scans immediately instead of waiting for the next poll. */
    fun scanNow() {
        scope.launch { scanOnce() }
    }

    /** Clears the transient message. */
    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
    }

    /** Prepares the restore and merge options for a finding. */
    suspend fun plan(findingId: String): RestorePlan? = withContext(engineDispatcher) { engine.plan(findingId) }

    /** Writes the chosen [fix] for a finding to the vault and marks it resolved. */
    fun apply(
        findingId: String,
        fix: Fix,
    ) {
        scope.launch {
            val target = vault ?: return@launch
            val plan = plan(findingId) ?: return@launch
            val text =
                when (fix) {
                    Fix.RESTORE -> plan.restoreText
                    Fix.MERGE -> plan.mergedText ?: return@launch
                }
            val status = if (fix == Fix.RESTORE) FindingStatus.RESTORED else FindingStatus.MERGED
            // Register the expected content before writing, so a scan that runs between the write
            // and the bookkeeping does not report our own write as an overwrite.
            withContext(engineDispatcher) { engine.resolve(findingId, status, text) }
            val written =
                runCatchingUserAction("Could not write ${plan.finding.path}") {
                    target.write(plan.finding.path, text)
                    true
                }
            if (written != true) {
                withContext(engineDispatcher) { engine.resolve(findingId, FindingStatus.OPEN, writtenText = null) }
                persistAndPublish()
                return@launch
            }
            persistAndPublish(message = "${plan.finding.path} was ${status.resolutionLabel()?.lowercase()}.")
        }
    }

    /** Marks a finding as an intentional change. Nothing is written to the vault. */
    fun dismiss(findingId: String) {
        scope.launch {
            withContext(engineDispatcher) { engine.resolve(findingId, FindingStatus.DISMISSED, writtenText = null) }
            persistAndPublish()
        }
    }

    private suspend fun attach(access: VaultAccess) {
        pollJob?.cancel()
        vault = access
        engine = RevenantEngine(loadStore(access), policy)
        mutableState.update { it.copy(vaultLabel = access.label, findings = engine.store.findings()) }
        pollJob =
            scope.launch {
                while (isActive) {
                    scanOnce()
                    delay(pollIntervalMillis)
                }
            }
    }

    private suspend fun loadStore(access: VaultAccess): RevisionStore {
        val snapshot = services.storage.load(storageKey(access)) ?: return RevisionStore(policy.revisionsPerFile)
        return try {
            withContext(engineDispatcher) { StoreCodec.decode(snapshot, policy.revisionsPerFile) }
        } catch (error: StoreFormatException) {
            services.storage.save(storageKey(access) + BACKUP_SUFFIX, snapshot)
            mutableState.update {
                it.copy(
                    message = "Saved history was unreadable and has been reset. ${error.message}",
                )
            }
            RevisionStore(policy.revisionsPerFile)
        }
    }

    private suspend fun scanOnce() {
        val target = vault ?: return
        if (mutableState.value.scanning) return
        mutableState.update { it.copy(scanning = true) }
        try {
            val files = runCatchingUserAction("Could not read ${target.label}") { target.readAll(policy) } ?: return
            val report = withContext(engineDispatcher) { engine.scan(files, services.nowMillis()) }
            val summary = ScanSummary(report.scannedAtMillis, report.tracked, report.changed.size, report.skipped.size)
            val dirty = report.baselined.isNotEmpty() || report.changed.isNotEmpty() || report.newFindings.isNotEmpty()
            if (dirty) persist(target)
            mutableState.update { it.copy(lastScan = summary, findings = engine.store.findings()) }
        } finally {
            mutableState.update { it.copy(scanning = false) }
        }
    }

    private suspend fun persistAndPublish(message: String? = null) {
        vault?.let { persist(it) }
        mutableState.update { it.copy(findings = engine.store.findings(), message = message ?: it.message) }
    }

    private suspend fun persist(target: VaultAccess) {
        val snapshot = withContext(engineDispatcher) { StoreCodec.encode(engine.store) }
        runCatchingUserAction("Could not save history") { services.storage.save(storageKey(target), snapshot) }
    }

    /** Runs [block] and turns a failure into a message for the user instead of a crash. */
    private suspend fun <T> runCatchingUserAction(
        failure: String,
        block: suspend () -> T,
    ): T? =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (
            @Suppress("TooGenericExceptionCaught") error: Exception,
        ) {
            mutableState.update { it.copy(message = "$failure: ${error.message ?: error::class.simpleName}") }
            null
        }

    private fun storageKey(access: VaultAccess): String = "store:${access.id}"

    companion object {
        const val DEFAULT_POLL_INTERVAL_MILLIS: Long = 4_000L
        private const val BACKUP_SUFFIX = ":unreadable-backup"
    }
}
