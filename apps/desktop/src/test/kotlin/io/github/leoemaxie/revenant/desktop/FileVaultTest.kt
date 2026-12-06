package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.files.DeviceIdFile
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileVaultTest {
    private val root: Path = Files.createTempDirectory("revenant-vault")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun readsWatchedNotesAndSkipsIgnoredFolders() =
        runBlocking {
            root
                .resolve("notes")
                .createDirectories()
                .resolve("plan.md")
                .writeText("plan\n")
            root.resolve("photo.png").writeText("not a note")
            root
                .resolve(".obsidian")
                .createDirectories()
                .resolve("workspace.md")
                .writeText("{}")

            val files = FileVault(root).readAll(DetectionPolicy())

            assertEquals(listOf("notes/plan.md"), files.map { it.path.value })
            assertEquals("plan\n", files.single().bytes.decodeToString())
        }

    @Test
    fun aSecondQuickReadListsUnchangedFiles() =
        runBlocking {
            root.resolve("a.md").writeText("a\n")
            val vault = FileVault(root)
            vault.read(DetectionPolicy(), full = true)

            val quick = vault.read(DetectionPolicy(), full = false)

            assertTrue(quick.files.isEmpty())
            assertEquals(listOf("a.md"), quick.unchanged.map { it.path.value })
        }

    @Test
    fun writesAtomicallyAndCreatesFolders() =
        runBlocking {
            val vault = FileVault(root)

            vault.write(VaultPath.of("new/folder/note.md"), "restored\n")

            assertEquals("restored\n", root.resolve("new/folder/note.md").readText())
            assertTrue(Files.list(root.resolve("new/folder")).use { it.count() } == 1L)
        }

    @Test
    fun deleteRemovesTheFileAndIsQuietWhenItIsGone() =
        runBlocking {
            val vault = FileVault(root)
            val note = root.resolve("copy.md").apply { writeText("x") }

            vault.delete(VaultPath.of("copy.md"))
            vault.delete(VaultPath.of("copy.md"))

            assertFalse(note.exists())
        }

    @Test
    fun vaultPathsCannotEscapeTheRoot() {
        assertFailsWith<IllegalArgumentException> { VaultPath.of("../outside.md") }
    }

    @Test
    fun controlFilesRoundTrip() =
        runBlocking {
            val vault = FileVault(root)
            assertTrue(vault.readControlFiles(".revenant/canary").isEmpty())

            vault.writeControlFile(".revenant/canary", "abc.txt", "counter\n")

            val files = vault.readControlFiles(".revenant/canary")
            assertEquals(listOf(".revenant/canary/abc.txt"), files.map { it.path.value })
            assertEquals("counter\n", files.single().bytes.decodeToString())
            assertFalse(vault.readAll(DetectionPolicy()).any { it.path.value.startsWith(".revenant") })
        }

    @Test
    fun controlFilesRefuseToLeaveTheVault() {
        runBlocking {
            val vault = FileVault(root)
            assertFailsWith<IllegalArgumentException> { vault.writeControlFile("../outside", "a.txt", "x") }
            assertFailsWith<IllegalArgumentException> { vault.writeControlFile(".revenant", "../a.txt", "x") }
            assertFailsWith<IllegalArgumentException> { vault.readControlFiles("..") }
        }
    }

    @Test
    fun storageRoundTripsSnapshotsAndListsKeys() =
        runBlocking {
            val storage = FileSnapshotStorage(root.resolve("state"))

            storage.save("store:ab12:index", "index")
            storage.save("store:ab12:file:00ff", "blob")

            assertEquals("index", storage.load("store:ab12:index"))
            assertEquals(null, storage.load("missing"))
            assertEquals(listOf("store:ab12:file:00ff"), storage.keys("store:ab12:file:"))
            assertTrue(Files.exists(root.resolve("state/store-ab12/index.rvn")))
            storage.delete("store:ab12:index")
            assertEquals(null, storage.load("store:ab12:index"))
        }

    @Test
    fun theDeviceIdIsMadeOnceAndKept() {
        val file = root.resolve("device-id")
        val first = DeviceIdFile.loadOrCreate(file)
        assertTrue(Regex("[0-9a-f]{16}").matches(first))
        assertEquals(first, DeviceIdFile.loadOrCreate(file))
    }
}
