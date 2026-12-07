package io.github.leoemaxie.revenant.ui.platform

import androidx.compose.material3.ColorScheme
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.UnchangedFile
import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * What a platform read from the vault for one scan.
 *
 * @property files files that were opened and read.
 * @property unchanged files skipped because their size and modified time match the previous read.
 */
data class ScanInput(
    val files: List<ObservedFile>,
    val unchanged: List<UnchangedFile> = emptyList(),
)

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
     * Reads every file under the vault that [policy] watches. With [full] false, a file whose size
     * and modified time match the previous read may be listed in [ScanInput.unchanged] without
     * being opened.
     *
     * Must return the complete listing or throw. A partial listing would make missing files look
     * like they vanished.
     */
    suspend fun read(
        policy: DetectionPolicy,
        full: Boolean,
    ): ScanInput

    /** Reads every watched file in full. */
    suspend fun readAll(policy: DetectionPolicy): List<ObservedFile> = read(policy, full = true).files

    /** Replaces the content of [path] with [text], encoded as UTF-8. Creates the file if needed. */
    suspend fun write(
        path: VaultPath,
        text: String,
    )

    /** Deletes [path]. Does nothing if it is already gone. */
    suspend fun delete(path: VaultPath)

    /**
     * Reads every file directly inside [directory], relative to the vault root, ignoring the
     * policy. Returns an empty list when the directory does not exist. Used for canary files.
     */
    suspend fun readControlFiles(directory: String): List<ObservedFile>

    /** Writes [text] to [directory]/[name], creating the directory. Used for canary files. */
    suspend fun writeControlFile(
        directory: String,
        name: String,
        text: String,
    )
}

/**
 * Checks a control file location and returns it as a vault path.
 *
 * @throws IllegalArgumentException when [directory] or [name] contains a `..` segment, or [name]
 * contains a separator.
 */
fun controlPath(
    directory: String,
    name: String? = null,
): VaultPath {
    val segments = directory.replace('\\', '/').split('/')
    require(segments.none { it == ".." }) { "A control directory must stay inside the vault: '$directory'" }
    if (name != null) {
        require(name.isNotBlank() && '/' !in name && '\\' !in name && name != "..") { "Bad control file name: '$name'" }
    }
    return VaultPath.of(if (name == null) directory else "$directory/$name")
}

/** Durable key value storage for snapshots, settings and small markers. */
interface SnapshotStorage {
    /** The value saved under [key], or null when there is none. */
    suspend fun load(key: String): String?

    /** Saves [snapshot] under [key], replacing any earlier value. */
    suspend fun save(
        key: String,
        snapshot: String,
    )

    /** Removes [key]. Does nothing when it is absent. */
    suspend fun delete(key: String)

    /** Every saved key that starts with [prefix], sorted. */
    suspend fun keys(prefix: String): List<String>
}

/**
 * A system notification about findings.
 *
 * @property findingId set when the notice is about one finding, so opening it can show that
 * finding.
 */
data class Notice(
    val title: String,
    val body: String,
    val findingId: String?,
)

/** Starts the app when the user logs in. Only offered where the platform supports it. */
interface StartAtLogin {
    /** True when the app is registered to start at login. */
    suspend fun isEnabled(): Boolean

    /** Registers or removes the app from starting at login. */
    suspend fun setEnabled(enabled: Boolean)
}

/**
 * Optional protection of the history Revenant keeps, for platforms where it is not on by default.
 * See `docs/adr/0004-encryption-at-rest.md`.
 */
interface HistoryProtection {
    /** True when saved history is encrypted. */
    val enabled: Boolean

    /** One line that explains what turning it on means on this platform. */
    val explanation: String

    /** Turns protection on, asking the user for anything it needs. Returns a message for the user. */
    suspend fun enable(): String

    /** Turns protection off and saves history in plain text again. Returns a message for the user. */
    suspend fun disable(): String
}

/** Everything the shared UI needs from the platform it runs on. */
interface PlatformServices {
    /** Shown in the footer, for example "Desktop" or "Web". */
    val platformName: String

    /** False on platforms that cannot open a local folder, such as the web build. */
    val supportsVaults: Boolean

    /**
     * True on a desktop with a mouse and keyboard. The UI then uses a denser layout, smaller text,
     * and the arrow cursor on buttons, as native desktop apps do.
     */
    val desktopStyle: Boolean get() = false

    /**
     * The system's own colors for the dark or light appearance, such as Material You on Android 12
     * and later, or null when the platform has none. The user can switch it off in Settings.
     */
    fun systemColorScheme(dark: Boolean): ColorScheme? = null

    val storage: SnapshotStorage

    /** The app version, for the About section. */
    val appVersion: String get() = "dev"

    /** Start at login, or null when this platform or install cannot offer it. */
    val startAtLogin: StartAtLogin? get() = null

    /** History protection that the user can turn on, or null when it is not offered. */
    val historyProtection: HistoryProtection? get() = null

    /** Asks the user to choose a vault folder. Returns null when the user cancels. */
    suspend fun pickVault(): VaultAccess?

    /** Reopens the vault chosen in a previous session, if it is still accessible. */
    suspend fun restoreVault(): VaultAccess?

    /** Current wall clock time in Unix epoch milliseconds. */
    fun nowMillis(): Long

    /** The local time zone's offset from UTC at [atMillis], in minutes. */
    fun utcOffsetMinutes(atMillis: Long): Int = 0

    /**
     * A random identifier for this install, 16 lower case hex characters, created from a secure
     * random source on first use and kept afterwards. Never derived from hardware or account data.
     */
    suspend fun deviceId(): String

    /** Shows a system notification. Platforms without notifications ignore it. */
    fun notify(notice: Notice) {}

    /** False when the system does not allow this app to show notifications. */
    fun notificationsAllowed(): Boolean = true

    /** Asks the system for permission to show notifications. Returns true when allowed. */
    suspend fun requestNotifications(): Boolean = true

    /** Called when the user turns watching while closed on or off for [vault]. */
    fun backgroundWatchChanged(
        vault: VaultAccess,
        enabled: Boolean,
    ) {}
}
