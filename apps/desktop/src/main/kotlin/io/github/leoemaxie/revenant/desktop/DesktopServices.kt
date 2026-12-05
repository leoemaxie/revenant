package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.readText

/** Stores snapshots as files in [directory], one file per key, written atomically. */
class FileSnapshotStorage(
    private val directory: Path,
) : SnapshotStorage {
    override suspend fun load(key: String): String? =
        withContext(Dispatchers.IO) {
            fileFor(key).takeIf { it.exists() }?.readText()
        }

    override suspend fun save(
        key: String,
        snapshot: String,
    ) {
        withContext(Dispatchers.IO) {
            Files.createDirectories(directory)
            val target = fileFor(key)
            val temporary = Files.createTempFile(directory, ".snapshot-", ".tmp")
            try {
                Files.writeString(temporary, snapshot)
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }

    private fun fileFor(key: String): Path = directory.resolve(key.replace(UNSAFE_CHARACTERS, "_") + ".rvn")

    private companion object {
        val UNSAFE_CHARACTERS = Regex("[^A-Za-z0-9._-]")
    }
}

/** Desktop implementation of the platform services. State lives in `~/.revenant`. */
class DesktopServices(
    private val home: Path = Path(System.getProperty("user.home"), ".revenant"),
) : PlatformServices {
    override val platformName: String = "desktop (${System.getProperty("os.name")})"
    override val supportsVaults: Boolean = true
    override val storage: SnapshotStorage = FileSnapshotStorage(home)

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
}
