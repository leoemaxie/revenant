package io.github.leoemaxie.revenant.presentation

import io.github.leoemaxie.revenant.core.canary.CanaryFormat
import io.github.leoemaxie.revenant.core.canary.CanaryState
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.detect.PolicyCodec
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.engine.RevenantEngine
import io.github.leoemaxie.revenant.core.engine.ScanReport
import io.github.leoemaxie.revenant.core.engine.TimelineEntry
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.stats.VaultStats
import io.github.leoemaxie.revenant.platform.PlatformServices
import io.github.leoemaxie.revenant.platform.SealedSnapshotException
import io.github.leoemaxie.revenant.platform.VaultAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Summary of the most recent scan, for the status line. */
data class ScanSummary(
    val atMillis: Long,
    val tracked: Int,
    val changed: Int,
    val skipped: Int,
)

/** What happened when a fix was applied. */
sealed interface ApplyResult {
    /**
     * The fix was written.
     *
     * @property leftBehind a file the fix should have removed but could not, such as a conflict copy.
     */
    data class Written(
        val path: VaultPath,
        val reason: ResolutionReason,
        val leftBehind: VaultPath? = null,
    ) : ApplyResult {
        /** The status the finding now has. */
        val status: FindingStatus get() = reason.status
    }

    /** Nothing was changed, because the write failed. The finding is open again. */
    data class Failed(
        val message: String,
    ) : ApplyResult

    /** The fix does not apply to the finding, or the finding is gone. */
    data object NothingToDo : ApplyResult
}

/**
 * One open vault: its engine, store, settings and persistence. Safe to call from any coroutine:
 * a mutex guards every engine call, so two scans, or a scan and a fix, never run at once on one
 * store. Scanning needs no Compose code, so background workers and the tray use it directly.
 */
class VaultSession private constructor(
    val access: VaultAccess,
    internal val services: PlatformServices,
    private val persistence: StorePersistence,
    private val notifier: Notifier,
    policy: DetectionPolicy,
    settings: AppSettings,
    private var engine: RevenantEngine,
    loadMessages: List<String>,
) {
    private val mutex = Mutex()
    private var fullReadNeeded = true
    private var scansSinceFullRead = 0

    private val mutableFindings = MutableStateFlow(engine.store.findings())
    private val mutableLastScan = MutableStateFlow<ScanSummary?>(null)
    private val mutablePolicy = MutableStateFlow(policy)
    private val mutableSettings = MutableStateFlow(settings)
    private val mutableDevices = MutableStateFlow(engine.store.canaryStates())
    private val mutableProblem = MutableStateFlow(loadMessages.takeIf { it.isNotEmpty() }?.joinToString(" "))

    /** Every finding, newest first. */
    val findings: StateFlow<List<Finding>> = mutableFindings.asStateFlow()

    /** The most recent scan, or null before the first one. */
    val lastScan: StateFlow<ScanSummary?> = mutableLastScan.asStateFlow()

    /** Detection settings as the user chose them. */
    val policy: StateFlow<DetectionPolicy> = mutablePolicy.asStateFlow()

    /** Other settings for this vault. */
    val settings: StateFlow<AppSettings> = mutableSettings.asStateFlow()

    /** Every device whose canary has been seen. */
    val devices: StateFlow<List<CanaryState>> = mutableDevices.asStateFlow()

    /** A plain sentence about the last thing that went wrong in the background, or null. */
    val problem: StateFlow<String?> = mutableProblem.asStateFlow()

    /** Clears [problem]. */
    fun clearProblem() {
        mutableProblem.value = null
    }

    /**
     * Reads the vault, records what changed, checks canaries, saves, and notifies about new
     * findings. Throws when the vault cannot be read; nothing is recorded then.
     */
    suspend fun scanOnce(): ScanReport =
        mutex.withLock {
            val effective = effectivePolicy()
            val full = fullReadNeeded || scansSinceFullRead + 1 >= effective.fullReadEvery
            val input = access.read(effective, full)
            val now = services.nowMillis()
            val report = engine.scan(input.files, now, input.unchanged)
            scansSinceFullRead = if (full) 0 else scansSinceFullRead + 1
            fullReadNeeded = report.needsFullRead.isNotEmpty()
            val canaryFindings = if (mutableSettings.value.canaryEnabled) checkCanaries(now) else emptyList()
            persist()
            mutableLastScan.value = ScanSummary(now, report.tracked, report.changed.size, report.skipped.size)
            publish()
            notifier.afterScan(
                candidates = report.newFindings + canaryFindings,
                minimum = mutableSettings.value.notifyMinimumSeverity,
                current = { engine.store.finding(it) },
                send = services::notify,
            )
            report
        }

    /** Prepares the restore and merge options for a finding. */
    suspend fun plan(findingId: String): RestorePlan? = mutex.withLock { engine.plan(findingId) }

    /**
     * Applies [choice] to a finding: registers the expected changes, writes, then deletes. A failed
     * write reopens the finding. A failed delete keeps the finding resolved and reports the file
     * that was left behind.
     */
    suspend fun apply(
        findingId: String,
        choice: FixChoice,
    ): ApplyResult =
        mutex.withLock {
            val action =
                engine.prepare(findingId, choice, services.nowMillis()) ?: return@withLock ApplyResult.NothingToDo
            engine.commit(action)
            persistQuietly()
            val path = action.writePath
            val text = action.writeText
            if (path != null && text != null) {
                val failure = attempt { access.write(path, text) }
                if (failure != null) {
                    engine.writeFailed(action)
                    persistQuietly()
                    publish()
                    return@withLock ApplyResult.Failed("Could not write $path: $failure")
                }
            }
            var leftBehind: VaultPath? = null
            action.deletePath?.let { delete ->
                if (attempt { access.delete(delete) } != null) {
                    engine.deleteFailed(action)
                    leftBehind = delete
                }
            }
            persistQuietly()
            publish()
            ApplyResult.Written(action.finding.path, action.resolution.reason, leftBehind)
        }

    /**
     * Resolves a finding without writing anything. With [stopWatching], the finding's file is also
     * added to the policy's ignored paths, so it raises no further findings.
     */
    suspend fun dismiss(
        findingId: String,
        resolution: Resolution,
        stopWatching: Boolean = false,
    ): Finding? =
        mutex.withLock {
            val finding = engine.dismiss(findingId, resolution) ?: return@withLock null
            if (stopWatching) {
                setPolicy(mutablePolicy.value.copy(ignoredPaths = mutablePolicy.value.ignoredPaths + finding.path))
            }
            persistQuietly()
            publish()
            finding
        }

    /** Reopens a dismissed finding. Returns null when its fix wrote to the vault. */
    suspend fun reopen(findingId: String): Finding? =
        mutex.withLock {
            val finding = engine.reopen(findingId) ?: return@withLock null
            persistQuietly()
            publish()
            finding
        }

    /**
     * Changes the detection settings, saves them, and applies them from the next scan. Throws
     * [IllegalArgumentException] when [transform] produces an invalid policy.
     */
    suspend fun updatePolicy(transform: (DetectionPolicy) -> DetectionPolicy): DetectionPolicy =
        mutex.withLock {
            val updated = transform(mutablePolicy.value)
            setPolicy(updated)
            persistQuietly()
            updated
        }

    /** Changes the other settings, saves them, and applies them at once. */
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings): AppSettings =
        mutex.withLock {
            val before = mutableSettings.value
            val updated = transform(before)
            services.storage.save(settingsKey(access.id), AppSettingsCodec.encode(updated))
            mutableSettings.value = updated
            if (updated.canaryDirectory != before.canaryDirectory) rebuildEngine()
            if (updated.keepWatchingWhenClosed != before.keepWatchingWhenClosed) {
                services.backgroundWatchChanged(access, updated.keepWatchingWhenClosed)
            }
            updated
        }

    /** Every tracked note, sorted. */
    suspend fun trackedPaths(): List<VaultPath> = mutex.withLock { engine.store.trackedPaths() }

    /** Every stored version of [path], oldest first. */
    suspend fun timeline(path: VaultPath): List<TimelineEntry> = mutex.withLock { engine.timeline(path) }

    /** The text of one stored version, or null when it is unknown. */
    suspend fun revisionText(
        path: VaultPath,
        revisionId: String,
    ): String? = mutex.withLock { engine.store.revision(path, revisionId)?.text }

    /** Writes an earlier stored version of [path] back. The new version appears in the timeline. */
    suspend fun restoreRevision(
        path: VaultPath,
        revisionId: String,
    ): ApplyResult =
        mutex.withLock {
            val text = engine.restoreRevision(path, revisionId) ?: return@withLock ApplyResult.NothingToDo
            persistQuietly()
            val failure = attempt { access.write(path, text) }
            if (failure != null) {
                engine.clearExpectation(path)
                persistQuietly()
                return@withLock ApplyResult.Failed("Could not write $path: $failure")
            }
            ApplyResult.Written(path, ResolutionReason.RESTORED)
        }

    /** Notes to check first after a sync rollback. */
    suspend fun suspects(findingId: String): List<VaultPath> = mutex.withLock { engine.suspects(findingId) }

    /** Numbers for the health page. */
    suspend fun stats(): VaultStats =
        mutex.withLock {
            val now = services.nowMillis()
            VaultStats.compute(
                engine.store.findings(),
                now,
                services.utcOffsetMinutes(now),
                engine.store.prunedCounts(),
            )
        }

    private suspend fun checkCanaries(now: Long): List<Finding> {
        val settings = mutableSettings.value
        val problem =
            attempt {
                val deviceId = services.deviceId()
                val files = access.readControlFiles(settings.canaryDirectory)
                val report = engine.observeCanaries(files, deviceId, now)
                val label = settings.deviceLabel ?: services.platformName
                engine.nextOwnCanary(deviceId, label, now, settings.canaryIntervalMillis)?.let { text ->
                    val failure =
                        attempt {
                            access.writeControlFile(
                                settings.canaryDirectory,
                                CanaryFormat.fileName(deviceId),
                                text,
                            )
                        }
                    if (failure != null) {
                        engine.ownCanaryNotWritten(deviceId)
                        mutableProblem.value = "Could not write the canary file: $failure"
                    }
                }
                lastCanaryFindings = report.findings
            }
        if (problem != null) {
            mutableProblem.value = "Could not check the canary: $problem"
            return emptyList()
        }
        return lastCanaryFindings
    }

    private var lastCanaryFindings: List<Finding> = emptyList()

    /** The user's policy plus the canary directory, which must never be watched as notes. */
    private fun effectivePolicy(): DetectionPolicy = effectivePolicy(mutablePolicy.value, mutableSettings.value)

    private suspend fun setPolicy(policy: DetectionPolicy) {
        // Save before publishing, so anyone who sees the new value can rely on it being stored.
        services.storage.save(policyKey(access.id), PolicyCodec.encode(policy))
        mutablePolicy.value = policy
        engine.store.setRevisionsPerFile(policy.revisionsPerFile)
        rebuildEngine()
    }

    private fun rebuildEngine() {
        engine = RevenantEngine(engine.store, effectivePolicy())
        fullReadNeeded = true
    }

    private suspend fun persist() {
        val failure = attempt { persistence.save(engine.store) }
        if (failure != null) mutableProblem.value = "Could not save history: $failure"
    }

    private suspend fun persistQuietly() = persist()

    private fun publish() {
        mutableFindings.value = engine.store.findings()
        mutableDevices.value = engine.store.canaryStates()
    }

    companion object {
        /** Storage key of the detection policy of a vault. */
        fun policyKey(vaultId: String): String = "policy:$vaultId"

        /** Storage key of the other settings of a vault. */
        fun settingsKey(vaultId: String): String = "settings:$vaultId"

        /**
         * [policy] with the canary directory added to the ignored directories when it is not
         * already inside one.
         */
        fun effectivePolicy(
            policy: DetectionPolicy,
            settings: AppSettings,
        ): DetectionPolicy {
            val segments = settings.canaryDirectory.split('/').filter { it.isNotEmpty() }
            if (segments.isEmpty() || segments.any { it in policy.ignoredDirectories }) return policy
            return policy.copy(ignoredDirectories = policy.ignoredDirectories + segments.last())
        }

        /** Loads the store, policy and settings of [access] from [services] storage. */
        suspend fun load(
            access: VaultAccess,
            services: PlatformServices,
        ): VaultSession {
            val messages = ArrayList<String>()
            val policy =
                loadOrNull(services, policyKey(access.id))?.let { text ->
                    PolicyCodec.decode(text).also { messages += it.warnings }.policy
                } ?: DetectionPolicy()
            val settings = loadOrNull(services, settingsKey(access.id))?.let(AppSettingsCodec::decode) ?: AppSettings()
            val persistence = StorePersistence(services.storage, access.id)
            val loaded = persistence.load(policy.revisionsPerFile)
            messages += loaded.messages
            if (VaultStats.prune(loaded.store, services.nowMillis()) > 0) {
                attempt { persistence.save(loaded.store) }
            }
            return VaultSession(
                access = access,
                services = services,
                persistence = persistence,
                notifier = Notifier(services.storage, access.id),
                policy = policy,
                settings = settings,
                engine = RevenantEngine(loaded.store, effectivePolicy(policy, settings)),
                loadMessages = messages,
            )
        }

        /** A stored value, or null when it is absent or cannot be decrypted. */
        private suspend fun loadOrNull(
            services: PlatformServices,
            key: String,
        ): String? =
            try {
                services.storage.load(key)
            } catch (_: SealedSnapshotException) {
                null
            }

        /** Runs [block] and returns null, or the error's message when it failed. Cancellation passes through. */
        internal suspend fun attempt(block: suspend () -> Unit): String? =
            try {
                block()
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (
                @Suppress("TooGenericExceptionCaught") error: Exception,
            ) {
                error.message ?: error::class.simpleName ?: "unknown error"
            }
    }
}

/**
 * Keeps one session per vault and platform for the life of the process, so an Android background
 * worker, the activity and the desktop tray share one store and never scan it twice at once.
 */
object Sessions {
    private val mutex = Mutex()
    private val open = ArrayList<VaultSession>()

    /** Returns the open session for [access], loading it the first time. */
    suspend fun open(
        access: VaultAccess,
        services: PlatformServices,
    ): VaultSession =
        mutex.withLock {
            open.firstOrNull { it.access.id == access.id && it.services === services }
                ?: VaultSession.load(access, services).also { open += it }
        }

    /** Forgets [session], so the next [open] loads from storage again. */
    suspend fun close(session: VaultSession) {
        mutex.withLock { open.remove(session) }
    }
}
