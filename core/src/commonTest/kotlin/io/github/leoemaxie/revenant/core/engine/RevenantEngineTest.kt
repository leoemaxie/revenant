package io.github.leoemaxie.revenant.core.engine

import io.github.leoemaxie.revenant.core.canary.CanaryFormat
import io.github.leoemaxie.revenant.core.canary.CanaryRecord
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.UnchangedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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

    private fun lines(vararg values: String) = values.joinToString("\n", postfix = "\n")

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
    fun aNoteThatComesBackUnchangedResolvesItsVanishedFinding() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "keep me\n"))
        val finding = engine.scanAt().newFindings.single()

        val back = engine.scanAt(file(note, "keep me\n"))

        assertEquals(finding.id, back.resolved.single().id)
        assertEquals(
            ResolutionReason.ALREADY_FIXED,
            engine.store
                .finding(finding.id)
                ?.resolution
                ?.reason,
        )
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
    fun aRestoreWrittenBeforeARestartIsNotReportedAfterIt() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\nc\n"))
        val finding = engine.scanAt(file(note, "a\n")).newFindings.single()
        val action = assertNotNull(engine.prepare(finding.id, FixChoice.Restore, now))
        engine.commit(action)

        val restarted = RevenantEngine(StoreCodec.decode(StoreCodec.encode(engine.store)))
        val after = restarted.scanAt(file(note, assertNotNull(action.writeText)))

        assertTrue(after.newFindings.isEmpty())
        assertNull(restarted.store.expectation(note))
    }

    @Test
    fun anExpectedDeleteIsNotReportedAndTheNoteIsForgotten() {
        val engine = RevenantEngine(RevisionStore())
        val other = VaultPath.of("notes/other.md")
        engine.scanAt(file(note, "a\n"), file(other, "b\n"))
        engine.expectDelete(other)

        val report = engine.scanAt(file(note, "a\n"))

        assertTrue(report.newFindings.isEmpty())
        assertEquals(listOf(other), report.expectedDeletes)
        assertFalse(other in engine.store.trackedPaths())
    }

    @Test
    fun anExpectedDeleteThatNeverHappensExpires() {
        val engine = RevenantEngine(RevisionStore(), DetectionPolicy(expectationTtlScans = 10))
        engine.scanAt(file(note, "a\n"))
        engine.expectDelete(note)

        repeat(9) { engine.scanAt(file(note, "a\n")) }
        assertNotNull(engine.store.expectation(note))
        val last = engine.scanAt(file(note, "a\n"))

        assertNull(engine.store.expectation(note))
        assertEquals(1, last.droppedExpectations.size)
    }

    @Test
    fun filesThePolicyNoLongerWatchesDoNotVanish() {
        val store = RevisionStore()
        val log = VaultPath.of("notes/log.txt")
        RevenantEngine(store).scanAt(file(note, "a\n"), file(log, "entry\n"))

        val narrower = RevenantEngine(store, DetectionPolicy(watchedExtensions = setOf("md")))
        val report = narrower.scanAt(file(note, "a\n"))

        assertTrue(report.newFindings.isEmpty())
        assertFalse(store.isMissing(log))
        assertTrue(store.history(log).isNotEmpty())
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
        assertEquals(listOf(Fix.RESTORE), plan.options)
        assertTrue(plan.hunks.isEmpty())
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

    // Renames (T10)

    private val draft = lines("# Draft", "first paragraph of the draft", "second paragraph of the draft")

    @Test
    fun aRenameInOneScanIsNotAFinding() {
        val engine = RevenantEngine(RevisionStore())
        val renamedTo = VaultPath.of("notes/final plan.md")
        engine.scanAt(file(note, draft))

        val report = engine.scanAt(file(renamedTo, draft))

        assertTrue(report.newFindings.isEmpty())
        assertEquals(mapOf(note to renamedTo), report.renamed)
        assertTrue(engine.store.history(note).isEmpty())
        assertEquals(1, engine.store.history(renamedTo).size)
    }

    @Test
    fun aMoveIntoASubfolderIsARename() {
        val engine = RevenantEngine(RevisionStore())
        val moved = VaultPath.of("notes/archive/2026/plan.md")
        engine.scanAt(file(note, draft))
        engine.scanAt(file(note, draft + "more\n"))

        val report = engine.scanAt(file(moved, draft + "more\n"))

        assertEquals(mapOf(note to moved), report.renamed)
        assertEquals(2, engine.store.history(moved).size)
    }

    @Test
    fun twoIdenticalNewFilesMakeTheRenameAmbiguous() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, draft))

        val report = engine.scanAt(file(VaultPath.of("a.md"), draft), file(VaultPath.of("b.md"), draft))

        assertTrue(report.renamed.isEmpty())
        assertEquals(FindingKind.VANISHED, report.newFindings.single().kind)
    }

    @Test
    fun aRenameNoticedInALaterScanResolvesTheVanishedFinding() {
        val engine = RevenantEngine(RevisionStore())
        val renamedTo = VaultPath.of("archive/plan.md")
        engine.scanAt(file(note, draft))
        val vanished = engine.scanAt().newFindings.single()

        val report = engine.scanAt(file(renamedTo, draft))

        assertEquals(mapOf(note to renamedTo), report.renamed)
        val resolved = assertNotNull(engine.store.finding(vanished.id))
        assertEquals(renamedTo, resolved.path)
        assertEquals(ResolutionReason.FOUND_ELSEWHERE, resolved.resolution?.reason)
        assertEquals("Now at $renamedTo", resolved.resolution?.note)
        assertFalse(engine.store.isMissing(renamedTo))
    }

    @Test
    fun aRenameWithChangedContentIsMovedTextNotARename() {
        val engine = RevenantEngine(RevisionStore())
        val renamedTo = VaultPath.of("notes/plan v2.md")
        engine.scanAt(file(note, draft))

        val report = engine.scanAt(file(renamedTo, draft + "a new closing paragraph\n"))

        assertTrue(report.renamed.isEmpty())
        assertTrue(report.newFindings.isEmpty())
        assertEquals(listOf(MovedText(note, listOf(renamedTo), 3)), report.movedText)
    }

    @Test
    fun historyAndFindingsSurviveARoundTripAfterARename() {
        val engine = RevenantEngine(RevisionStore())
        val renamedTo = VaultPath.of("archive/plan.md")
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\nc\n"))
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(renamedTo, "a\n"))

        val reloaded = StoreCodec.decode(StoreCodec.encode(engine.store))

        assertEquals(engine.store.history(renamedTo), reloaded.history(renamedTo))
        assertEquals(renamedTo, reloaded.findings().single().path)
    }

    // Moved text (T11)

    private val keep = listOf("# Project", "a line that stays put")
    private val section = (1..8).map { "moved section line number $it" }

    @Test
    fun aSectionMovedToAnotherNoteIsNotAFinding() {
        val engine = RevenantEngine(RevisionStore())
        val other = VaultPath.of("notes/other.md")
        engine.scanAt(file(note, lines(*(keep + section).toTypedArray())), file(other, lines("# Other")))

        val report =
            engine.scanAt(
                file(note, lines(*keep.toTypedArray())),
                file(
                    other,
                    lines(
                        *(
                            listOf("# Other") +
                                section
                        ).toTypedArray(),
                    ),
                ),
            )

        assertTrue(report.newFindings.isEmpty(), report.newFindings.toString())
        assertEquals(listOf(MovedText(note, listOf(other), 8)), report.movedText)
    }

    @Test
    fun aSectionMovedToANewNoteIsNotAFinding() {
        val engine = RevenantEngine(RevisionStore())
        val created = VaultPath.of("notes/section.md")
        engine.scanAt(file(note, lines(*(keep + section).toTypedArray())))

        val report =
            engine.scanAt(
                file(note, lines(*keep.toTypedArray())),
                file(created, lines(*section.toTypedArray())),
            )

        assertTrue(report.newFindings.isEmpty())
        assertEquals(
            created,
            report.movedText
                .single()
                .to
                .single(),
        )
    }

    @Test
    fun halfMovedLowersTheSeverityAndNamesTheReceiver() {
        val engine = RevenantEngine(RevisionStore())
        val other = VaultPath.of("notes/other.md")
        engine.scanAt(file(note, lines(*(keep + section).toTypedArray())), file(other, lines("# Other")))

        val report =
            engine.scanAt(
                file(note, lines(*keep.toTypedArray())),
                file(other, lines(*(listOf("# Other") + section.take(4)).toTypedArray())),
            )

        val finding = report.newFindings.single()
        assertEquals(FindingKind.MASS_DELETION, finding.kind)
        assertEquals(Severity.LOW, finding.severity)
        assertEquals(other, finding.relatedPath)
        assertEquals(
            Signal.TextMovedTo(listOf(other), 4, 8),
            finding.signals.filterIsInstance<Signal.TextMovedTo>().single(),
        )
    }

    @Test
    fun trivialLinesDoNotCountAsMoved() {
        val engine = RevenantEngine(RevisionStore())
        val other = VaultPath.of("notes/other.md")
        val rules = (1..8).map { if (it % 2 == 0) "---" else "-" + "*".repeat(it % 3) }
        engine.scanAt(file(note, lines(*(keep + rules).toTypedArray())), file(other, lines("# Other")))

        val report =
            engine.scanAt(
                file(note, lines(*keep.toTypedArray())),
                file(other, lines(*(listOf("# Other") + rules).toTypedArray())),
            )

        val finding = report.newFindings.single()
        assertEquals(Severity.MEDIUM, finding.severity)
        assertTrue(finding.signals.none { it is Signal.TextMovedTo })
    }

    @Test
    fun aStaleCopyIsStillReportedWhenItsLostLinesTurnUpElsewhere() {
        val engine = RevenantEngine(RevisionStore())
        val created = VaultPath.of("notes/section.md")
        engine.scanAt(file(note, lines(*keep.toTypedArray())))
        engine.scanAt(file(note, lines(*(keep + section).toTypedArray())))

        val report =
            engine.scanAt(
                file(note, lines(*keep.toTypedArray())),
                file(created, lines(*section.toTypedArray())),
            )

        val finding = report.newFindings.single()
        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(Severity.MEDIUM, finding.severity)
        assertTrue(finding.signals.any { it is Signal.TextMovedTo })
    }

    // Conflict copies (T14)

    private val copy = VaultPath.of("notes/plan.sync-conflict-20261205-101500-ABCDEF1.md")

    @Test
    fun aConflictCopyFoundAtTheFirstScanIsLow() {
        val engine = RevenantEngine(RevisionStore())

        val report = engine.scanAt(file(note, lines("a", "b")), file(copy, lines("a", "b", "from the phone")))

        val finding = report.newFindings.single()
        assertEquals(FindingKind.CONFLICT_COPY, finding.kind)
        assertEquals(Severity.LOW, finding.severity)
        assertEquals(note, finding.path)
        assertEquals(copy, finding.relatedPath)
        assertEquals(listOf<Signal>(Signal.ConflictCopy("Syncthing")), finding.signals)
    }

    @Test
    fun aConflictCopyWithNewLinesIsMedium() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, lines("a", "b")))

        val report = engine.scanAt(file(note, lines("a", "b")), file(copy, lines("a", "b", "from the phone")))

        val finding = report.newFindings.single()
        assertEquals(Severity.MEDIUM, finding.severity)
        assertEquals(listOf("from the phone"), finding.lostLines)
    }

    @Test
    fun anIdenticalConflictCopyIsLow() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, lines("a", "b")))

        val report = engine.scanAt(file(note, lines("a", "b")), file(copy, lines("a", "b")))

        assertEquals(Severity.LOW, report.newFindings.single().severity)
        assertTrue(report.renamed.isEmpty())
    }

    @Test
    fun anOrdinaryNoteThatLooksLikeACopyIsLeftAlone() {
        val engine = RevenantEngine(RevisionStore())
        val chapter2 = VaultPath.of("book/Chapter 2.md")
        val chapter = VaultPath.of("book/Chapter.md")

        val alone = engine.scanAt(file(chapter2, lines("It was a dark night", "and the wind howled")))
        assertTrue(alone.newFindings.isEmpty())

        val other = RevenantEngine(RevisionStore())
        other.scanAt(file(chapter, lines("Table of contents", "1. The beginning")))
        val dissimilar =
            other.scanAt(
                file(chapter, lines("Table of contents", "1. The beginning")),
                file(chapter2, lines("It was a dark night", "and the wind howled")),
            )
        assertTrue(dissimilar.newFindings.isEmpty())

        val similar =
            other.scanAt(
                file(chapter, lines("Table of contents", "1. The beginning")),
                file(chapter2, lines("It was a dark night", "and the wind howled")),
                file(
                    VaultPath.of("book/Chapter 3.md"),
                    lines("Table of contents", "1. The beginning", "2. The middle"),
                ),
            )
        assertEquals(FindingKind.CONFLICT_COPY, similar.newFindings.single().kind)
        assertEquals(
            Signal.ConflictCopy("iCloud Drive"),
            similar.newFindings
                .single()
                .signals
                .single(),
        )
    }

    @Test
    fun aConflictCopyWithNoSharedHistoryMergesWithoutRepeatingTheOriginal() {
        val engine = RevenantEngine(RevisionStore())
        val finding =
            engine
                .scanAt(
                    file(note, lines("x1", "x2", "shared")),
                    file(copy, lines("shared", "y1")),
                ).newFindings
                .single()

        val plan = assertNotNull(engine.plan(finding.id))

        assertEquals(lines("x1", "x2", "shared", "y1"), plan.mergedText)
        assertEquals(copy, plan.deletePath)
        assertEquals(listOf(Fix.MERGE, Fix.KEEP_ORIGINAL, Fix.KEEP_COPY), plan.options)
        assertEquals(listOf("x1", "x2"), plan.currentOnlyLines)
    }

    @Test
    fun mergingAConflictCopyWritesTheOriginalDeletesTheCopyAndStaysQuiet() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, lines("a", "b")))
        val finding =
            engine
                .scanAt(
                    file(note, lines("a", "b", "from laptop")),
                    file(copy, lines("a", "b", "from phone")),
                ).newFindings
                .single()

        val action = assertNotNull(engine.prepare(finding.id, FixChoice.Merge, now))
        engine.commit(action)
        val merged = assertNotNull(action.writeText)
        val after = engine.scanAt(file(note, merged))

        assertEquals(note, action.writePath)
        assertEquals(copy, action.deletePath)
        assertTrue("from laptop" in merged && "from phone" in merged)
        assertTrue(after.newFindings.isEmpty())
        assertEquals(listOf(copy), after.expectedDeletes)
        assertEquals(
            ResolutionReason.CONFLICT_MERGED,
            engine.store
                .finding(finding.id)
                ?.resolution
                ?.reason,
        )
    }

    @Test
    fun keepingTheOriginalOnlyDeletesTheCopy() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, lines("a")))
        val finding = engine.scanAt(file(note, lines("a")), file(copy, lines("a", "b"))).newFindings.single()

        val action = assertNotNull(engine.prepare(finding.id, FixChoice.KeepOriginal, now))
        engine.commit(action)
        val after = engine.scanAt(file(note, lines("a")))

        assertNull(action.writePath)
        assertTrue(after.newFindings.isEmpty())
        assertEquals(FindingStatus.DISMISSED, engine.store.finding(finding.id)?.status)
    }

    @Test
    fun restoreDoesNotApplyToAConflictCopy() {
        val engine = RevenantEngine(RevisionStore())
        val finding = engine.scanAt(file(note, lines("a")), file(copy, lines("a", "b"))).newFindings.single()
        assertNull(engine.prepare(finding.id, FixChoice.Restore, now))
    }

    @Test
    fun aConflictCopyDeletedByHandKeepsItsOpenFindingInsteadOfVanishing() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, lines("a")))
        val finding = engine.scanAt(file(note, lines("a")), file(copy, lines("a", "b"))).newFindings.single()

        val after = engine.scanAt(file(note, lines("a")))

        assertTrue(after.newFindings.isEmpty())
        assertEquals(lines("a", "b"), engine.plan(finding.id)?.restoreText)
    }

    // Partial restore (T17)

    @Test
    fun aPartialRestoreBringsBackChosenBlocksAndStaysQuiet() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, lines("h", "a", "m", "b", "t")))
        engine.scanAt(file(note, lines("h", "A", "m", "B", "t")))
        val finding = engine.scanAt(file(note, lines("h", "a", "m", "b", "t"))).newFindings.single()

        val plan = assertNotNull(engine.plan(finding.id))
        assertEquals(2, plan.hunks.size)
        val action = assertNotNull(engine.prepare(finding.id, FixChoice.Partial(setOf(0)), now))
        engine.commit(action)
        val after = engine.scanAt(file(note, assertNotNull(action.writeText)))

        assertEquals(lines("h", "A", "m", "b", "t"), action.writeText)
        assertEquals("1 of 2 blocks brought back", action.resolution.note)
        assertEquals(
            ResolutionReason.PARTIAL_RESTORE,
            engine.store
                .finding(finding.id)
                ?.resolution
                ?.reason,
        )
        assertTrue(after.newFindings.isEmpty())
    }

    @Test
    fun anEmptyPartialSelectionDoesNothing() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\nc\n"))
        val finding = engine.scanAt(file(note, "a\n")).newFindings.single()
        assertNull(engine.prepare(finding.id, FixChoice.Partial(emptySet()), now))
    }

    // Dismissal and undo (T31)

    @Test
    fun aDismissalCanBeUndoneButARestoreCannot() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\nc\n"))
        val finding = engine.scanAt(file(note, "a\n")).newFindings.single()

        engine.dismiss(finding.id, Resolution(ResolutionReason.FALSE_ALARM, null, now))
        assertEquals(FindingStatus.DISMISSED, engine.store.finding(finding.id)?.status)
        assertEquals(FindingStatus.OPEN, engine.reopen(finding.id)?.status)

        engine.commit(assertNotNull(engine.prepare(finding.id, FixChoice.Restore, now)))
        assertNull(engine.reopen(finding.id))
    }

    @Test
    fun aFailedWriteReopensTheFindingAndForgetsTheExpectation() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\nc\n"))
        val finding = engine.scanAt(file(note, "a\n")).newFindings.single()
        val action = assertNotNull(engine.prepare(finding.id, FixChoice.Restore, now))
        engine.commit(action)

        engine.writeFailed(action)

        assertEquals(FindingStatus.OPEN, engine.store.finding(finding.id)?.status)
        assertNull(engine.store.expectation(note))
    }

    // Timeline (T32)

    @Test
    fun theTimelineListsEveryVersionAndMarksFindings() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        engine.scanAt(file(note, "a\nb\nc\n"))
        val finding = engine.scanAt(file(note, "a\n")).newFindings.single()

        val timeline = engine.timeline(note)

        assertEquals(3, timeline.size)
        assertEquals(listOf(1, 2, 0), timeline.map { it.addedLines })
        assertEquals(listOf(0, 0, 2), timeline.map { it.removedLines })
        assertEquals(listOf(finding.id), timeline.last().findingIds)
    }

    @Test
    fun restoringAnyVersionIsNotAFinding() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "first\n"))
        engine.scanAt(file(note, "first\nsecond\n"))
        engine.scanAt(file(note, "first\nsecond\nthird\n"))
        val oldest = engine.timeline(note).first().revision

        val text = assertNotNull(engine.restoreRevision(note, oldest.id))
        val after = engine.scanAt(file(note, text))

        assertEquals("first\n", text)
        assertTrue(after.newFindings.isEmpty())
        assertEquals(4, engine.timeline(note).size)
    }

    // Cheap scans (T23)

    @Test
    fun unchangedFilesCountAsSeen() {
        val engine = RevenantEngine(RevisionStore())
        engine.scanAt(file(note, "a\n"))
        now += 60_000

        val report = engine.scan(emptyList(), now, listOf(UnchangedFile(note, 1)))

        assertEquals(1, report.unchanged)
        assertTrue(report.newFindings.isEmpty())
        assertFalse(engine.store.isMissing(note))
    }

    @Test
    fun anUnknownUnchangedFileAsksForAFullRead() {
        val engine = RevenantEngine(RevisionStore())
        val unknown = VaultPath.of("notes/new.md")
        engine.scanAt(file(note, "a\n"))
        now += 60_000

        val report = engine.scan(listOf(file(note, "a\n")), now, listOf(UnchangedFile(unknown, 1)))

        assertEquals(listOf(unknown), report.needsFullRead)
    }

    // Canary (T15)

    @Test
    fun canaryRollbacksAreStoredWithSuspects() {
        val engine = RevenantEngine(RevisionStore())
        val other = "3f9a1c22b7e04d18"
        val own = "aaaaaaaaaaaaaaaa"
        val canaryPath = VaultPath.of(".revenant/canary/$other.txt")

        fun canary(counter: Long) =
            ObservedFile(
                canaryPath,
                CanaryFormat.format(CanaryRecord(other, "Phone", counter, 1)).encodeToByteArray(),
                0,
            )
        engine.scanAt(file(note, "a\n"))
        engine.observeCanaries(listOf(canary(10)), own, now)
        engine.scanAt(file(note, "a\nb\n"))

        val report = engine.observeCanaries(listOf(canary(8)), own, now)

        val finding = report.findings.single()
        assertEquals(finding, engine.store.finding(finding.id))
        assertEquals(listOf(note), engine.suspects(finding.id))
        val plan = assertNotNull(engine.plan(finding.id))
        assertTrue(plan.options.isEmpty())
    }

    @Test
    fun ownCanaryTextIsRateLimited() {
        val engine = RevenantEngine(RevisionStore())
        val own = "aaaaaaaaaaaaaaaa"
        assertNotNull(engine.nextOwnCanary(own, "Laptop", 1_000, 600_000))
        assertNull(engine.nextOwnCanary(own, "Laptop", 2_000, 600_000))
        assertEquals(
            1,
            engine.store
                .canaryStates()
                .single()
                .highestCounter,
        )
    }
}
