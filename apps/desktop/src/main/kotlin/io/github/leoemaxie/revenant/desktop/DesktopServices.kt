package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.core.canary.CanaryFormat
import io.github.leoemaxie.revenant.files.AtomicFileWriter
import io.github.leoemaxie.revenant.ui.platform.HistoryProtection
import io.github.leoemaxie.revenant.ui.platform.Notice
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.SealedSnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.SnapshotCipher
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.StartAtLogin
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.readText

/** Keeps this install's random device id in a file, creating it on first use. */
object DeviceIdFile {
    private const val BYTES = 8

    /** The id in [file], or a new one from [SecureRandom] written there. Never derived from hardware. */
    fun loadOrCreate(file: Path): String {
        if (file.exists()) {
            val saved = file.readText().trim()
            if (CanaryFormat.isValidDeviceId(saved)) return saved
        }
        val bytes = ByteArray(BYTES).also(SecureRandom()::nextBytes)
        val id = bytes.joinToString("") { "%02x".format(it) }
        AtomicFileWriter.writeText(file, id + "\n")
        return id
    }
}

/**
 * Desktop implementation of the platform services. State lives in `~/.revenant`.
 *
 * @param cipher set when history protection is on and the user unlocked it at start.
 */
class DesktopServices(
    private val home: Path = defaultHome(),
    cipher: SnapshotCipher? = null,
    passphrasePrompt: PassphrasePrompt = SwingPassphrases,
) : PlatformServices {
    override val platformName: String = "desktop (${System.getProperty("os.name")})"
    override val supportsVaults: Boolean = true

    private val plainStorage = FileSnapshotStorage(home)
    private val switchable = SwitchableSnapshotStorage(cipher?.let { SealedSnapshotStorage(plainStorage, it) } ?: plainStorage)
    override val storage: SnapshotStorage = switchable

    override val appVersion: String =
        System.getProperty("revenant.version")
            ?: DesktopServices::class.java.`package`?.implementationVersion
            ?: "dev"

    override val startAtLogin: StartAtLogin? = DesktopStartAtLogin.forThisInstall(home.parent ?: home)

    override val historyProtection: HistoryProtection = PassphraseProtection(home, plainStorage, switchable, passphrasePrompt)

    /** Shows notices; set by the tray once it exists. Null when the system has no tray. */
    @Volatile var notifier: ((Notice) -> Unit)? = null

    private val lastVaultKey = "last-vault"

    override suspend fun pickVault(): VaultAccess? {
        val chosen = chooseDirectory() ?: return null
        val vault = FileVault(chosen)
        storage.save(lastVaultKey, vault.location.toString())
        return vault
    }

    override suspend fun restoreVault(): VaultAccess? {
        val saved = storage.load(lastVaultKey)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val path = Path(saved)
        return if (path.isDirectory()) FileVault(path) else null
    }

    override fun nowMillis(): Long = System.currentTimeMillis()

    override fun utcOffsetMinutes(atMillis: Long): Int =
        ZoneId
            .systemDefault()
            .rules
            .getOffset(Instant.ofEpochMilli(atMillis))
            .totalSeconds / SECONDS_PER_MINUTE

    override suspend fun deviceId(): String = withContext(Dispatchers.IO) { DeviceIdFile.loadOrCreate(home.resolve("device-id")) }

    override fun notify(notice: Notice) {
        notifier?.invoke(notice)
    }

    override fun notificationsAllowed(): Boolean = notifier != null

    /** Shows a folder chooser on the Swing event thread and waits for the answer. */
    private suspend fun chooseDirectory(): Path? =
        withContext(Dispatchers.IO) {
            var result: Path? = null
            SwingUtilities.invokeAndWait {
                val chooser =
                    JFileChooser().apply {
                        dialogTitle = "Choose the folder your notes sync to"
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        isAcceptAllFileFilterUsed = false
                    }
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    result = chooser.selectedFile.toPath()
                }
            }
            result
        }

    companion object {
        private const val SECONDS_PER_MINUTE = 60

        /** `~/.revenant`, where the desktop app keeps its state. */
        fun defaultHome(): Path = Path(System.getProperty("user.home"), ".revenant")
    }
}
