package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import io.github.leoemaxie.revenant.core.store.StoreFormatException
import io.github.leoemaxie.revenant.ui.platform.SealedSnapshotException
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import kotlinx.coroutines.CancellationException

/**
 * Saves one vault's store as an index and one blob per file, so a save only rewrites what changed.
 *
 * Keys: `store:<vaultId>:index` and `store:<vaultId>:file:<first 16 hex of sha256(path)>`. Changed
 * blobs are written first, then the index, then blobs of removed files are deleted. A single
 * snapshot saved by an older version under `store:<vaultId>` is migrated on first load and kept as
 * `store:<vaultId>:v1-backup`.
 */
class StorePersistence(
    private val storage: SnapshotStorage,
    private val vaultId: String,
) {
    /** A loaded store and plain sentences about anything that could not be loaded. */
    class Loaded(
        val store: RevisionStore,
        val messages: List<String>,
    )

    /** Key of the index. */
    val indexKey: String get() = "store:$vaultId:index"

    private val filePrefix: String get() = "store:$vaultId:file:"
    private val legacyKey: String get() = "store:$vaultId"
    private val legacyBackupKey: String get() = "store:$vaultId:v1-backup"
    private val unreadableBackupKey: String get() = "store:$vaultId:unreadable-backup"

    /** Key of the blob that holds the history of [path]. */
    fun fileKey(path: VaultPath): String = filePrefix + ContentHash.of(path.value).hex.take(FILE_KEY_HEX)

    /** Loads the store, migrating a single snapshot if that is all there is. */
    suspend fun load(revisionsPerFile: Int): Loaded {
        val index =
            try {
                storage.load(indexKey)
            } catch (error: SealedSnapshotException) {
                return Loaded(RevisionStore(revisionsPerFile), listOf(undecryptable(error)))
            }
        if (index == null) {
            val legacy = storage.load(legacyKey) ?: return Loaded(RevisionStore(revisionsPerFile), emptyList())
            return migrate(legacy, revisionsPerFile)
        }
        val keys = storage.keys(filePrefix)
        val blobs = LinkedHashMap<String, String>()
        for (key in keys) {
            try {
                storage.load(key)?.let { blobs[key] = it }
            } catch (_: SealedSnapshotException) {
                // Reported by decodeSplit as missing history for the path it belonged to.
            }
        }
        return try {
            val result = StoreCodec.decodeSplit(index, blobs, revisionsPerFile)
            val expected =
                result.store
                    .trackedPaths()
                    .map { fileKey(it) }
                    .toSet()
            keys.filter { it !in expected }.forEach { storage.delete(it) }
            Loaded(result.store, result.problems)
        } catch (error: StoreFormatException) {
            storage.save(unreadableBackupKey, index)
            storage.delete(indexKey)
            keys.forEach { storage.delete(it) }
            Loaded(RevisionStore(revisionsPerFile), listOf(unreadable(error)))
        }
    }

    /**
     * Writes what changed since the last save. If writing fails, everything is marked dirty again
     * so the next save retries, and the error is rethrown.
     */
    suspend fun save(store: RevisionStore) {
        val dirty = store.drainDirty()
        if (dirty.isEmpty) return
        try {
            for (path in dirty.paths) {
                if (store.history(path).isNotEmpty()) storage.save(fileKey(path), StoreCodec.encodeFile(store, path))
            }
            storage.save(indexKey, StoreCodec.encodeIndex(store))
            for (path in dirty.removedPaths) {
                if (store.history(path).isEmpty()) storage.delete(fileKey(path))
            }
        } catch (cancelled: CancellationException) {
            store.markAllDirty()
            throw cancelled
        } catch (
            @Suppress("TooGenericExceptionCaught") error: Exception,
        ) {
            store.markAllDirty()
            throw error
        }
    }

    private suspend fun migrate(
        legacy: String,
        revisionsPerFile: Int,
    ): Loaded {
        val store =
            try {
                StoreCodec.decode(legacy, revisionsPerFile)
            } catch (error: StoreFormatException) {
                storage.save(unreadableBackupKey, legacy)
                storage.delete(legacyKey)
                return Loaded(RevisionStore(revisionsPerFile), listOf(unreadable(error)))
            }
        store.markAllDirty()
        save(store)
        storage.save(legacyBackupKey, legacy)
        storage.delete(legacyKey)
        return Loaded(store, emptyList())
    }

    private fun undecryptable(error: SealedSnapshotException): String =
        "Saved history could not be decrypted and has been reset. ${error.message}"

    private fun unreadable(error: StoreFormatException): String =
        "Saved history was unreadable and has been reset. A copy was kept. ${error.message}"

    private companion object {
        const val FILE_KEY_HEX = 16
    }
}
