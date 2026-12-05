package io.github.leoemaxie.revenant.core.engine

import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RevenantEngineTest {
    private val note = VaultPath.of("notes/plan.md")
    private var now = 10_000L

    private fun file(
        path: VaultPath,
        text: String,
        modifiedAt: Long = now,
    ) = ObservedFile(path, text.encodeToByteArray(), modifiedAt)

    private fun RevenantEngine.scanAt(vararg files: ObservedFile): ScanReport {
        now += 60_000
        return scan(files.toList(), now)
    }

    @Test
    fun firstSightingBaselinesAndSecondSightingIsUnchanged() {
        val engine = RevenantEngine(RevisionStore())
        val first = engine.scanAt(file(note, "a\n"))
        val second = engine.scanAt(file(note, "a\n"))

        assertEquals(listOf(note), first.baselined)
        assertEquals(1, second.unchanged)
        assertTrue(first.newFindings.isEmpty() && second.newFindings.isEmpty())
    }

    @Test
    fun detectsAStaleCopyComingBack() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n", modifiedAt = 1))
        engine.scanAt(file(note, "a\nb\nc\n", modifiedAt = 2))
        val report = engine.scanAt(file(note, "a\n", modifiedAt = 1))

        val finding = report.newFindings.single()
        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(finding, engine.store.findings().single())
    }

    @Test
    fun skipsUnwatchedLargeAndBinaryFiles() {
        val engine = RevenantEngine(RevisionStore())
        val image = VaultPath.of("assets/photo.png")
        val binary = VaultPath.of("notes/corrupt.md")
        val config = VaultPath.of(".obsidian/workspace.md")
        val report =
            engine.scanAt(
                file(image, "png"),
                ObservedFile(binary, byteArrayOf(0x41, 0x00, 0x42), now),
                file(config, "x"),
                ObservedFile(VaultPath.of("big.txt"), ByteArray(2_000_000) { 'a'.code.toByte() }, now),
            )

        assertEquals(SkipReason.NOT_WATCHED, report.skipped[image])
        assertEquals(SkipReason.NOT_TEXT, report.skipped[binary])
        assertEquals(SkipReason.NOT_WATCHED, report.skipped[config])
        assertEquals(SkipReason.TOO_LARGE, report.skipped[VaultPath.of("big.txt")])
        assertEquals(0, report.tracked)
    }

    @Test
    fun reportsAVanishedFileOnceAndTracksItAgainWhenItReturns() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "keep me\n"))

        val gone = engine.scanAt()
        val stillGone = engine.scanAt()
        val back = engine.scanAt(file(note, "keep me\n"))

        assertEquals(FindingKind.VANISHED, gone.newFindings.single().kind)
        assertTrue(stillGone.newFindings.isEmpty())
        assertEquals(1, back.unchanged)
        assertEquals(false, engine.store.isMissing(note))
    }

    @Test
    fun restoringDoesNotRaiseANewFinding() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\nc\n"))
        val finding = engine.scanAt(file(note, "a\n")).newFindings.single()

        val plan = assertNotNull(engine.plan(finding.id))
        assertEquals("a\nb\nc\n", plan.restoreText)
        engine.resolve(finding.id, FindingStatus.RESTORED, plan.restoreText)
        val after = engine.scanAt(file(note, plan.restoreText))

        assertTrue(after.newFindings.isEmpty())
        assertEquals(FindingStatus.RESTORED, engine.store.finding(finding.id)?.status)
    }

    @Test
    fun planForAVanishedFileOffersRestoreButNoMerge() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "keep me\n"))
        val finding = engine.scanAt().newFindings.single()

        val plan = assertNotNull(engine.plan(finding.id))

        assertEquals("keep me\n", plan.restoreText)
        assertEquals(null, plan.mergedText)
        assertEquals(null, plan.currentText)
    }

    @Test
    fun stateSurvivesASaveAndLoadCycle() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\n"))

        val reloaded = RevenantEngine(StoreCodec.decode(StoreCodec.encode(engine.store)))
        val report = reloaded.scanAt(file(note, "a\n"))

        assertEquals(FindingKind.RESURRECTED, report.newFindings.single().kind)
    }
}
