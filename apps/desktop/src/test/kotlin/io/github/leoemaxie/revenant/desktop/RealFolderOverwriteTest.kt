package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.engine.RevenantEngine
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.store.RevisionStore
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Reproduces sync tools changing a real folder, including the old modification time that tools
 * such as Syncthing preserve and the conflict copies they create, then fixes the damage.
 */
class RealFolderOverwriteTest {
    private val root: Path = Files.createTempDirectory("revenant-real")
    private val vault = FileVault(root)
    private val engine = RevenantEngine(RevisionStore())
    private val policy = DetectionPolicy()
    private var now = 1_000_000L

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private suspend fun scan() = engine.scan(vault.readAll(policy), ++now)

    private suspend fun applyFix(
        findingId: String,
        choice: FixChoice,
    ) {
        val action = assertNotNull(engine.prepare(findingId, choice, now))
        engine.commit(action)
        val path = action.writePath
        val text = action.writeText
        if (path != null && text != null) vault.write(path, text)
        action.deletePath?.let { vault.delete(it) }
    }

    @Test
    fun staleCopyWithOldTimestampIsCaughtAndRestored() =
        runBlocking {
            val note = root.resolve("outline.md")

            note.writeText("# Outline\n1. intro\n")
            Files.setLastModifiedTime(note, FileTime.fromMillis(1_000_000_000_000))
            scan()

            note.writeText("# Outline\n1. intro\n2. demo\n3. questions\n")
            Files.setLastModifiedTime(note, FileTime.fromMillis(1_000_000_600_000))
            scan()

            // The sync tool writes the stale copy back with its original timestamp.
            note.writeText("# Outline\n1. intro\n")
            Files.setLastModifiedTime(note, FileTime.fromMillis(1_000_000_000_000))
            val finding = scan().newFindings.single()

            assertEquals(FindingKind.RESURRECTED, finding.kind)
            assertTrue(finding.signals.any { it is Signal.ClockWentBackwards })
            assertEquals(listOf("2. demo", "3. questions"), finding.lostLines)

            applyFix(finding.id, FixChoice.Restore)

            assertEquals("# Outline\n1. intro\n2. demo\n3. questions\n", note.readText())
            assertTrue(scan().newFindings.isEmpty())
        }

    @Test
    fun mergingAConflictCopyLeavesOneFileWithBothEdits() =
        runBlocking {
            val note = root.resolve("note.md")
            val copy = root.resolve("note.sync-conflict-20261205-101500-ABCDEF1.md")
            note.writeText("# Note\nshared line\n")
            scan()

            note.writeText("# Note\nshared line\nfrom the laptop\n")
            copy.writeText("# Note\nshared line\nfrom the phone\n")
            val finding = scan().newFindings.single()
            assertEquals(FindingKind.CONFLICT_COPY, finding.kind)

            applyFix(finding.id, FixChoice.Merge)

            assertFalse(copy.exists())
            val merged = note.readText()
            assertTrue("from the laptop" in merged && "from the phone" in merged, merged)
            assertTrue(scan().newFindings.isEmpty())
        }

    @Test
    fun keepingTheOriginalRemovesOnlyTheCopy() =
        runBlocking {
            val note = root.resolve("note.md")
            val copy = root.resolve("note (conflicted copy 2026-12-05 101500).md")
            note.writeText("# Note\n")
            scan()
            copy.writeText("# Note\nold idea\n")
            val finding = scan().newFindings.single()

            applyFix(finding.id, FixChoice.KeepOriginal)

            assertFalse(copy.exists())
            assertEquals("# Note\n", note.readText())
            assertTrue(scan().newFindings.isEmpty())
        }
}
