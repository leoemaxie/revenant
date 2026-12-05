package io.github.leoemaxie.revenant.ui.platform

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * A folder of notes on the device, as exposed by the platform.
 *
 * Implementations live in the app modules: plain files on desktop, the Storage Access Framework
 * on Android. The shared code never touches a file system directly.
 */
interface VaultAccess {
    /** Stable identifier used as the storage key for this vault's history. */
    val id: String

    /** A human readable name, such as the folder name. */
    val label: String

    /**
     * Reads every file under the vault that [policy] watches.
     *
     * Must return the complete listing or throw. A partial listing would make missing files look
     * like they vanished.
     */
    suspend fun readAll(policy: DetectionPolicy): List<ObservedFile>

    /** Replaces the content of [path] with [text], encoded as UTF-8. Creates the file if needed. */
    suspend fun write(
        path: VaultPath,
        text: String,
    )
}

/** Durable key value storage for store snapshots. */
interface SnapshotStorage {
    suspend fun load(key: String): String?

    suspend fun save(
        key: String,
        snapshot: String,
    )
}

/** Everything the shared UI needs from the platform it runs on. */
interface PlatformServices {
    /** Shown in the footer, for example "Desktop" or "Web". */
    val platformName: String

    /** False on platforms that cannot open a local folder, such as the web build. */
    val supportsVaults: Boolean

    val storage: SnapshotStorage

    /** Asks the user to choose a vault folder. Returns null when the user cancels. */
    suspend fun pickVault(): VaultAccess?

    /** Reopens the vault chosen in a previous session, if it is still accessible. */
    suspend fun restoreVault(): VaultAccess?

    /** Current wall clock time in Unix epoch milliseconds. */
    fun nowMillis(): Long
}
