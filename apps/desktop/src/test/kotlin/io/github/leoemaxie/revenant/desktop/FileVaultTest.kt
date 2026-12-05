package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
            assertTrue(files.single().modifiedAtMillis > 0)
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
    fun storageRoundTripsSnapshotsUnderSafeFileNames() =
        runBlocking {
            val storage = FileSnapshotStorage(root.resolve("state"))

            storage.save("store:ab/cd", "snapshot")

            assertEquals("snapshot", storage.load("store:ab/cd"))
            assertEquals(null, storage.load("missing"))
            assertTrue(Files.exists(root.resolve("state/store_ab_cd.rvn")))
        }

    @Test
    fun vaultPathsCannotEscapeTheRoot() {
        assertFailsWith<IllegalArgumentException> { VaultPath.of("../outside.md") }
    }
}
