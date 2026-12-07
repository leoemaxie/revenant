package io.github.leoemaxie.revenant.presentation

import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import io.github.leoemaxie.revenant.presentation.testing.MemoryStorage
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorePersistenceTest {
    private val a = VaultPath.of("a.md")
    private val b = VaultPath.of("folder/b.md")

    private fun store(): RevisionStore =
        RevisionStore().apply {
            append(Revision.create(a, "a1\n", 1, 1))
            append(Revision.create(a, "a2\n", 2, 2))
            append(Revision.create(b, "b1\n", 3, 3))
            setMissing(VaultPath.of("gone.md"), true)
        }

    @Test
    fun splitSaveLoadsLikeTheFullSnapshot() =
        runBlocking<Unit> {
            val storage = MemoryStorage()
            val persistence = StorePersistence(storage, "v")
            val original = store()

            persistence.save(original)
            val loaded = persistence.load(20)

            assertTrue(loaded.messages.isEmpty())
            assertEquals(StoreCodec.encode(original), StoreCodec.encode(loaded.store))
        }

    @Test
    fun onlyDirtyFilesAreWritten() =
        runBlocking<Unit> {
            val storage = MemoryStorage()
            val persistence = StorePersistence(storage, "v")
            val store = store()
            persistence.save(store)
            storage.writes.clear()

            store.append(Revision.create(b, "b2\n", 4, 4))
            persistence.save(store)
            persistence.save(store)

            assertEquals(listOf(persistence.fileKey(b), persistence.indexKey), storage.writes.toList())
        }

    @Test
    fun aForgottenFileLosesItsBlob() =
        runBlocking<Unit> {
            val storage = MemoryStorage()
            val persistence = StorePersistence(storage, "v")
            val store = store()
            persistence.save(store)

            store.forget(b)
            persistence.save(store)

            assertNull(storage.saved[persistence.fileKey(b)])
            assertNotNull(storage.saved[persistence.fileKey(a)])
        }

    @Test
    fun aSingleSnapshotIsMigrated() =
        runBlocking<Unit> {
            val storage = MemoryStorage()
            val original = store()
            val legacy = StoreCodec.encode(original)
            storage.saved["store:v"] = legacy

            val loaded = StorePersistence(storage, "v").load(20)

            assertEquals(StoreCodec.encode(original), StoreCodec.encode(loaded.store))
            assertNull(storage.saved["store:v"])
            assertEquals(legacy, storage.saved["store:v:v1-backup"])
            assertNotNull(storage.saved["store:v:index"])
        }

    @Test
    fun aMissingBlobDropsThatHistoryAndSaysSo() =
        runBlocking<Unit> {
            val storage = MemoryStorage()
            val persistence = StorePersistence(storage, "v")
            persistence.save(store())
            storage.saved.remove(persistence.fileKey(b))

            val loaded = persistence.load(20)

            assertEquals(listOf(a), loaded.store.trackedPaths())
            assertTrue(loaded.messages.single().contains(b.value))
        }

    @Test
    fun anUnreadableIndexIsBackedUpAndReset() =
        runBlocking<Unit> {
            val storage = MemoryStorage()
            storage.saved["store:v:index"] = "garbage"

            val loaded = StorePersistence(storage, "v").load(20)

            assertTrue(loaded.store.trackedPaths().isEmpty())
            assertEquals("garbage", storage.saved["store:v:unreadable-backup"])
            assertTrue(loaded.messages.single().startsWith("Saved history was unreadable"))
        }
}
