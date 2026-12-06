package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.files.AtomicFileWriter
import io.github.leoemaxie.revenant.files.FileStateStore
import io.github.leoemaxie.revenant.files.FileTreeReader
import io.github.leoemaxie.revenant.ui.platform.ScanInput
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import io.github.leoemaxie.revenant.ui.platform.controlPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path

/** A vault backed by a folder on the local file system. A thin wrapper over `adapters/jvm-files`. */
class FileVault(
    root: Path,
) : VaultAccess {
    private val root: Path = root.toAbsolutePath().normalize()
    private val reader = FileTreeReader(this.root)

    override val id: String = ContentHash.of(this.root.toString()).short
    override val label: String = this.root.fileName?.toString() ?: this.root.toString()

    /** Absolute location of the vault, for display and for remembering the choice. */
    val location: Path get() = root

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
}

/** Stores snapshots as files in [directory], one file per key, written atomically. */
class FileSnapshotStorage(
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
 * Storage whose backing can be swapped while the app runs, so history protection can be turned on
 * or off without reopening every vault.
 */
class SwitchableSnapshotStorage(
    @Volatile var inner: SnapshotStorage,
) : SnapshotStorage {
    override suspend fun load(key: String): String? = inner.load(key)

    override suspend fun save(
        key: String,
        snapshot: String,
    ) = inner.save(key, snapshot)

    override suspend fun delete(key: String) = inner.delete(key)

    override suspend fun keys(prefix: String): List<String> = inner.keys(prefix)
}
