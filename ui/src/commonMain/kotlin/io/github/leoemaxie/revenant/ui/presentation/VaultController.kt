package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.canary.CanaryState
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.engine.Fix
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.engine.TimelineEntry
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.stats.VaultStats
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Everything the vault screens render. */
data class VaultUiState(
    val supportsVaults: Boolean,
    val ready: Boolean = false,
    val vaultLabel: String? = null,
    val scanning: Boolean = false,
    val paused: Boolean = false,
    val lastScan: ScanSummary? = null,
    val findings: List<Finding> = emptyList(),
    val message: String? = null,
    val policy: DetectionPolicy = DetectionPolicy(),
    val settings: AppSettings = AppSettings(),
    val devices: List<CanaryState> = emptyList(),
) {
    val openFindings: Int get() = findings.count { it.status == FindingStatus.OPEN }

    /** True when a vault is open and the user has not yet answered the canary question. */
    val canaryQuestionPending: Boolean get() = vaultLabel != null && !settings.canaryAsked
}

/**
 * Drives the vault screens: polls the vault through its [VaultSession] and turns results into
 * screen state and messages. Scanning, saving and fixing live in the session, so the tray and
 * background workers can do them without this controller.
 *
 * @param pollIntervalMillis overrides the interval from the settings, for tests.
 * @param openSession how a vault becomes a session. The default shares one per vault per process.
 */
class VaultController(
    private val services: PlatformServices,
    private val scope: CoroutineScope,
    private val pollIntervalMillis: Long? = null,
    private val openSession: suspend (VaultAccess) -> VaultSession = { Sessions.open(it, services) },
) {
    private val mutableState = MutableStateFlow(VaultUiState(supportsVaults = services.supportsVaults))
    private val mutableSelection = MutableStateFlow<String?>(null)

    /** The current screen state. */
    val state: StateFlow<VaultUiState> = mutableState.asStateFlow()

    /** A finding the screens should open, for example after a notification was clicked. */
    val selection: StateFlow<String?> = mutableSelection.asStateFlow()

    /** The open session, or null before a vault is chosen. */
    var session: VaultSession? = null
        private set

    private var pollJob: Job? = null
    private var collectJob: Job? = null

    private var started = false

    /**
     * Reopens the previous vault, if any, and starts watching it. Calling it again does nothing, so
     * a platform can start watching before the window exists.
     */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            val restored = runCatchingUserAction("Could not reopen the notes folder") { services.restoreVault() }
            restored?.let { attach(it) }
            mutableState.update { it.copy(ready = true) }
        }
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

    /** Stops or resumes polling. Fixes still work while paused. */
    fun setPaused(paused: Boolean) {
        mutableState.update { it.copy(paused = paused) }
    }

    /** Clears the transient message. */
    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
        session?.clearProblem()
    }

    /** Asks the screens to open the finding with [findingId]. */
    fun openFinding(findingId: String?) {
        mutableSelection.value = findingId
    }

    /** Prepares the restore and merge options for a finding. */
    suspend fun plan(findingId: String): RestorePlan? = session?.plan(findingId)

    /** Writes the chosen [fix] for a finding to the vault. */
    fun apply(
        findingId: String,
        fix: Fix,
    ) {
        FixChoice.of(fix)?.let { apply(findingId, it) }
    }

    /** Writes the chosen fix for a finding to the vault and marks it resolved. */
    fun apply(
        findingId: String,
        choice: FixChoice,
    ) {
        scope.launch {
            val current = session ?: return@launch
            val result =
                runCatchingUserAction("Could not apply the fix") { current.apply(findingId, choice) } ?: return@launch
            mutableState.update { it.copy(message = messageFor(result)) }
        }
    }

    /**
     * Marks a finding as resolved without writing anything. With [stopWatching], the file is no
     * longer watched.
     */
    fun dismiss(
        findingId: String,
        reason: ResolutionReason = ResolutionReason.INTENTIONAL,
        stopWatching: Boolean = false,
    ) {
        scope.launch {
            val current = session ?: return@launch
            val note = if (stopWatching) "Stopped watching this file" else null
            runCatchingUserAction("Could not update the finding") {
                current.dismiss(findingId, Resolution(reason, note, services.nowMillis()), stopWatching)
            }
        }
    }

    /** Reopens a finding that was dismissed. */
    fun undo(findingId: String) {
        scope.launch {
            val current = session ?: return@launch
            val reopened = runCatchingUserAction("Could not reopen the finding") { current.reopen(findingId) }
            if (reopened ==
                null
            ) {
                mutableState.update {
                    it.copy(
                        message = "That fix wrote to the note, so it cannot be undone here.",
                    )
                }
            }
        }
    }

    /** Changes detection settings and saves them. */
    fun updatePolicy(transform: (DetectionPolicy) -> DetectionPolicy) {
        scope.launch {
            val current = session ?: return@launch
            runCatchingUserAction("That setting is not valid") { current.updatePolicy(transform) }
        }
    }

    /** Changes the other settings and saves them. */
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        scope.launch {
            val current = session ?: return@launch
            runCatchingUserAction("Could not save settings") { current.updateSettings(transform) }
            if (pollIntervalMillis == null) restartPolling()
        }
    }

    /** Records the answer to the one time canary question. */
    fun answerCanary(enable: Boolean) {
        scope.launch {
            val current = session ?: return@launch
            runCatchingUserAction("Could not save settings") {
                current.updateSettings { it.copy(canaryEnabled = enable, canaryAsked = true) }
            }
            if (enable) scanOnce()
        }
    }

    /** Every tracked note, for the All notes list. */
    suspend fun trackedPaths(): List<VaultPath> = session?.trackedPaths().orEmpty()

    /** Every stored version of [path]. */
    suspend fun timeline(path: VaultPath): List<TimelineEntry> = session?.timeline(path).orEmpty()

    /** The text of one stored version. */
    suspend fun revisionText(
        path: VaultPath,
        revisionId: String,
    ): String? = session?.revisionText(path, revisionId)

    /** Writes an earlier version of [path] back. */
    fun restoreRevision(
        path: VaultPath,
        revisionId: String,
    ) {
        scope.launch {
            val current = session ?: return@launch
            val result =
                runCatchingUserAction("Could not restore that version") { current.restoreRevision(path, revisionId) }
            result?.let { outcome -> mutableState.update { it.copy(message = messageFor(outcome)) } }
        }
    }

    /** Notes to check first after a sync rollback. */
    suspend fun suspects(findingId: String): List<VaultPath> = session?.suspects(findingId).orEmpty()

    /** Numbers for the health page, or null before a vault is open. */
    suspend fun stats(): VaultStats? = session?.stats()

    /** True once the first run walkthrough was finished or skipped. */
    suspend fun walkthroughDone(): Boolean = services.storage.load(WALKTHROUGH_KEY) == DONE

    /** Remembers that the walkthrough was finished or skipped. */
    fun finishWalkthrough() {
        scope.launch {
            runCatchingUserAction(
                "Could not save settings",
            ) { services.storage.save(WALKTHROUGH_KEY, DONE) }
        }
    }

    private suspend fun attach(access: VaultAccess) {
        pollJob?.cancel()
        collectJob?.cancel()
        val opened = runCatchingUserAction("Could not open ${access.label}") { openSession(access) } ?: return
        session = opened
        mutableState.update { it.copy(vaultLabel = access.label, message = opened.problem.value ?: it.message) }
        collectJob =
            scope.launch {
                launch {
                    combine(
                        opened.findings,
                        opened.lastScan,
                        opened.policy,
                        opened.settings,
                        opened.devices,
                    ) { findings, scan, policy, settings, devices ->
                        UiSnapshot(findings, scan, policy, settings, devices)
                    }.collect { snapshot ->
                        mutableState.update {
                            it.copy(
                                findings = snapshot.findings,
                                lastScan = snapshot.scan,
                                policy = snapshot.policy,
                                settings = snapshot.settings,
                                devices = snapshot.devices,
                            )
                        }
                    }
                }
                launch {
                    opened.problem.collect { problem ->
                        if (problem != null) mutableState.update { it.copy(message = problem) }
                    }
                }
            }
        restartPolling()
    }

    private fun restartPolling() {
        val current = session ?: return
        pollJob?.cancel()
        pollJob =
            scope.launch {
                while (isActive) {
                    if (!mutableState.value.paused) scanOnce()
                    delay(pollIntervalMillis ?: current.settings.value.pollIntervalMillis)
                }
            }
    }

    private suspend fun scanOnce() {
        val current = session ?: return
        if (mutableState.value.scanning) return
        mutableState.update { it.copy(scanning = true) }
        try {
            runCatchingUserAction("Could not read ${current.access.label}") { current.scanOnce() }
        } finally {
            mutableState.update { it.copy(scanning = false) }
        }
    }

    private fun messageFor(result: ApplyResult): String? =
        when (result) {
            is ApplyResult.Written -> {
                val done = "${result.path} was ${result.reason.label().lowercase()}."
                if (result.leftBehind != null) {
                    "$done The copy ${result.leftBehind} could not be removed and is still there."
                } else {
                    done
                }
            }

            is ApplyResult.Failed -> {
                result.message
            }

            ApplyResult.NothingToDo -> {
                null
            }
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

    private class UiSnapshot(
        val findings: List<Finding>,
        val scan: ScanSummary?,
        val policy: DetectionPolicy,
        val settings: AppSettings,
        val devices: List<CanaryState>,
    )

    companion object {
        const val DEFAULT_POLL_INTERVAL_MILLIS: Long = AppSettings.DEFAULT_POLL_INTERVAL_MILLIS
        private const val WALKTHROUGH_KEY = "app:walkthrough"
        private const val DONE = "done"
    }
}
