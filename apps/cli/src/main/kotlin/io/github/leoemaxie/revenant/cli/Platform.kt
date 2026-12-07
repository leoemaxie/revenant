package io.github.leoemaxie.revenant.cli

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.files.AtomicFileWriter
import io.github.leoemaxie.revenant.files.DeviceIdFile
import io.github.leoemaxie.revenant.files.FileStateStore
import io.github.leoemaxie.revenant.files.FileTreeReader
import io.github.leoemaxie.revenant.platform.PlatformServices
import io.github.leoemaxie.revenant.platform.ScanInput
import io.github.leoemaxie.revenant.platform.SnapshotStorage
import io.github.leoemaxie.revenant.platform.VaultAccess
import io.github.leoemaxie.revenant.platform.controlPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId

/**
 * Key value storage in a folder, one file per key. The same folder holds the history for the plain
 * commands and for `revenant tui`, so both see one store.
 */
internal class DirectoryStorage(
    directory: Path,
) : SnapshotStorage {
    private val store = FileStateStore(directory)

    override suspend fun load(key: String): String? = withContext(Dispatchers.IO) { store.load(key) }

    override suspend fun save(
        key: String,
        snapshot: String,
    ) {
        withContext(Dispatchers.IO) { store.save(key, snapshot) }
    }

    override suspend fun delete(key: String) {
        withContext(Dispatchers.IO) { store.delete(key) }
    }

    override suspend fun keys(prefix: String): List<String> = withContext(Dispatchers.IO) { store.keys(prefix) }
}

/**
 * A vault backed by a folder. The id is the same short hash of the path that earlier versions of
 * the command line tool used, so existing history is found and migrated.
 *
 * The desktop app has a similar class. They are kept apart on purpose: `adapters` may not depend on
 * `presentation`, where [VaultAccess] lives.
 */
internal class FolderVault(
    root: Path,
) : VaultAccess {
    private val root: Path = root.toAbsolutePath().normalize()
    private val reader = FileTreeReader(this.root)

    override val id: String = vaultId(this.root)
    override val label: String = this.root.fileName?.toString() ?: this.root.toString()

    override suspend fun read(
        policy: DetectionPolicy,
        full: Boolean,
    ): ScanInput =
        withContext(Dispatchers.IO) {
            val tree = reader.read(policy, full)
            ScanInput(tree.files, tree.unchanged)
        }

    override suspend fun write(
        path: VaultPath,
        text: String,
    ) {
        withContext(Dispatchers.IO) { AtomicFileWriter.write(root, path, text) }
    }

    override suspend fun delete(path: VaultPath) {
        withContext(Dispatchers.IO) { AtomicFileWriter.delete(root, path) }
    }

    override suspend fun readControlFiles(directory: String): List<ObservedFile> =
        withContext(Dispatchers.IO) { AtomicFileWriter.readDirectory(root, controlPath(directory)) }

    override suspend fun writeControlFile(
        directory: String,
        name: String,
        text: String,
    ) {
        withContext(Dispatchers.IO) { AtomicFileWriter.write(root, controlPath(directory, name), text) }
    }

    companion object {
        /** The storage id of the vault at [root]. */
        fun vaultId(root: Path): String = ContentHash.of(root.toString()).short
    }
}

/**
 * Platform services for the terminal. State lives in [stateDir]. There is no folder picker, no
 * notifications and no start at login, so those keep their defaults.
 */
internal class CliServices(
    private val stateDir: Path,
    private val vault: VaultAccess,
    private val clock: () -> Long = System::currentTimeMillis,
) : PlatformServices {
    override val platformName: String = "terminal"
    override val supportsVaults: Boolean = true
    override val storage: SnapshotStorage = DirectoryStorage(stateDir)

    override val appVersion: String = System.getProperty("revenant.version") ?: "dev"

    override suspend fun pickVault(): VaultAccess = vault

    override suspend fun restoreVault(): VaultAccess = vault

    override fun nowMillis(): Long = clock()

    override fun utcOffsetMinutes(atMillis: Long): Int =
        ZoneId
            .systemDefault()
            .rules
            .getOffset(Instant.ofEpochMilli(atMillis))
            .totalSeconds / SECONDS_PER_MINUTE

    override suspend fun deviceId(): String =
        withContext(Dispatchers.IO) { DeviceIdFile.loadOrCreate(stateDir.resolve("device-id")) }

    private companion object {
        const val SECONDS_PER_MINUTE = 60
    }
}
