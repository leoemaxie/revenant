package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.engine.RevenantEngine
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.store.RevisionStore
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Reproduces a sync tool replacing a note with a stale copy on a real folder, including the old
 * modification time that tools such as Syncthing preserve, then restores it.
 */
class RealFolderOverwriteTest {
    private val root: Path = Files.createTempDirectory("revenant-real")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun staleCopyWithOldTimestampIsCaughtAndRestored() =
        runBlocking {
            val vault = FileVault(root)
            val engine = RevenantEngine(RevisionStore())
            val policy = DetectionPolicy()
            val note = root.resolve("outline.md")
            var now = 1_000_000L

            suspend fun scan() = engine.scan(vault.readAll(policy), ++now)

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

            val plan = assertNotNull(engine.plan(finding.id))
            engine.resolve(finding.id, FindingStatus.RESTORED, plan.restoreText)
            vault.write(finding.path, plan.restoreText)

            assertEquals("# Outline\n1. intro\n2. demo\n3. questions\n", note.readText())
            assertTrue(scan().newFindings.isEmpty())
        }
}
