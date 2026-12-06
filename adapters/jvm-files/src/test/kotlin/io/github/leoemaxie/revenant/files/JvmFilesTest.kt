package io.github.leoemaxie.revenant.files

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.VaultPath
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JvmFilesTest {
    private val root: Path = Files.createTempDirectory("revenant-files")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun readsWatchedNotesAndSkipsIgnoredFolders() {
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

        val files = FileTreeReader(root).read(DetectionPolicy()).files

        assertEquals(listOf("notes/plan.md"), files.map { it.path.value })
        assertEquals("plan\n", files.single().bytes.decodeToString())
        assertTrue(files.single().modifiedAtMillis > 0)
    }

    @Test
    fun aQuickReadOpensOnlyChangedFiles() {
        val a = root.resolve("a.md").apply { writeText("a\n") }
        root.resolve("b.md").writeText("b\n")
        val reads = AtomicInteger()
        val reader =
            FileTreeReader(root) { path ->
                reads.incrementAndGet()
                Files.readAllBytes(path)
            }
        reader.read(DetectionPolicy(), full = false)
        assertEquals(2, reads.get())

        val quiet = reader.read(DetectionPolicy(), full = false)
        assertEquals(2, reads.get())
        assertEquals(setOf("a.md", "b.md"), quiet.unchanged.map { it.path.value }.toSet())

        a.writeText("a changed\n")
        Files.setLastModifiedTime(a, FileTime.fromMillis(System.currentTimeMillis() + 60_000))
        val changed = reader.read(DetectionPolicy(), full = false)
        assertEquals(3, reads.get())
        assertEquals(listOf("a.md"), changed.files.map { it.path.value })

        reader.read(DetectionPolicy(), full = true)
        assertEquals(5, reads.get())
    }

    @Test
    fun writesAtomicallyAndCreatesFolders() {
        AtomicFileWriter.write(root, VaultPath.of("new/folder/note.md"), "restored\n")

        assertEquals("restored\n", root.resolve("new/folder/note.md").readText())
        assertTrue(Files.list(root.resolve("new/folder")).use { it.count() } == 1L)
    }

    @Test
    fun deletesQuietlyAndNeverOutsideTheRoot() {
        val note = root.resolve("gone.md").apply { writeText("x") }

        AtomicFileWriter.delete(root, VaultPath.of("gone.md"))
        AtomicFileWriter.delete(root, VaultPath.of("gone.md"))

        assertFalse(note.exists())
        assertFailsWith<IllegalArgumentException> { AtomicFileWriter.delete(root, VaultPath.of("../outside.md")) }
    }

    @Test
    fun controlFilesAreReadFromOneFolderOnly() {
        assertTrue(AtomicFileWriter.readDirectory(root, VaultPath.of(".revenant/canary")).isEmpty())
        AtomicFileWriter.write(root, VaultPath.of(".revenant/canary/a.txt"), "a")
        AtomicFileWriter.write(root, VaultPath.of(".revenant/canary/deeper/b.txt"), "b")

        val files = AtomicFileWriter.readDirectory(root, VaultPath.of(".revenant/canary"))

        assertEquals(listOf(".revenant/canary/a.txt"), files.map { it.path.value })
    }

    @Test
    fun stateStoreRoundTripsAndListsKeys() {
        val store = FileStateStore(root.resolve("state"))

        store.save("store:ab/cd:index", "index")
        store.save("store:ab/cd:file:00ff", "blob")
        store.save("last-vault", "/notes")

        assertEquals("index", store.load("store:ab/cd:index"))
        assertEquals(listOf("store:ab/cd:file:00ff", "store:ab/cd:index"), store.keys("store:ab/cd:"))
        assertEquals(3, store.keys("").size)
        assertNull(store.load("missing"))

        store.delete("store:ab/cd:index")
        assertNull(store.load("store:ab/cd:index"))
    }

    @Test
    fun stateStoreFindsFilesWrittenByOlderVersions() {
        val state = root.resolve("state").createDirectories()
        state.resolve("store_ab12.rvn").writeText("old snapshot")
        val store = FileStateStore(state)

        assertEquals("old snapshot", store.load("store:ab12"))
        store.delete("store:ab12")
        assertFalse(state.resolve("store_ab12.rvn").exists())
    }

    @Test
    fun onlyOneHolderGetsTheInstanceLock() {
        val file = root.resolve("instance.lock")
        val first = assertNotNull(InstanceLock.tryAcquire(file))
        assertNull(InstanceLock.tryAcquire(file))
        first.close()
        InstanceLock.tryAcquire(file)!!.close()
    }
}
