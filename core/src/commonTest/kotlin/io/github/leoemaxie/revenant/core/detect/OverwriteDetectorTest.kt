package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OverwriteDetectorTest {
    private val detector = OverwriteDetector()
    private val path = VaultPath.of("notes/plan.md")
    private var clock = 1_000L

    private fun revision(
        text: String,
        modifiedAt: Long = clock,
    ): Revision {
        clock += 1_000
        return Revision.create(path, text, observedAtMillis = clock, modifiedAtMillis = modifiedAt)
    }

    @Test
    fun ordinaryAppendIsNotReported() {
        val v1 = revision("a\nb\n")
        val v2 = revision("a\nb\nc\n")
        assertNull(detector.inspect(listOf(v1), v2))
    }

    @Test
    fun ordinaryRewordingIsNotReported() {
        val v1 = revision("intro\nfirst point\nsecond point\nthird point\n")
        val v2 = revision("intro\nfirst point, clearer\nsecond point\nthird point\n")
        val v3 = revision("intro\nfirst point, clearer\nsecond point\nthird point, final\n")
        assertNull(detector.inspect(listOf(v1, v2), v3))
    }

    @Test
    fun identicalContentIsNotReported() {
        val v1 = revision("a\n")
        assertNull(detector.inspect(listOf(v1), revision("a\n")))
    }

    @Test
    fun returnToAnOlderVersionIsResurrected() {
        val v1 = revision("title\none\n")
        val v2 = revision("title\none\ntwo\nthree\n")
        val back = revision("title\none\n", modifiedAt = 500)

        val finding = assertNotNull(detector.inspect(listOf(v1, v2), back))

        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(Severity.HIGH, finding.severity)
        assertEquals(listOf("two", "three"), finding.lostLines)
        assertEquals(v2.id, finding.overwrittenRevisionId)
        assertEquals(v1.id, finding.baseRevisionId)
        assertTrue(finding.signals.any { it is Signal.MatchesOlderRevision && it.revisionsBack == 1 })
        assertTrue(finding.signals.any { it is Signal.ClockWentBackwards })
    }

    @Test
    fun divergedEditThatDropsTheLatestEditIsALostUpdate() {
        val base = revision("- rice\n- tomatoes\n")
        val ours = revision("- rice\n- tomatoes\n- palm oil\n- crayfish\n")
        val theirs = revision("- rice\n- tomatoes\n- bread\n")

        val finding = assertNotNull(detector.inspect(listOf(base, ours), theirs))

        assertEquals(FindingKind.LOST_UPDATE, finding.kind)
        assertEquals(Severity.HIGH, finding.severity)
        assertEquals(listOf("- palm oil", "- crayfish"), finding.lostLines)
        assertEquals(base.id, finding.baseRevisionId)
    }

    @Test
    fun emptiedFileIsReportedWithEveryLostLine() {
        val v1 = revision("# Journal\n\nMonday\n")
        val finding = assertNotNull(detector.inspect(listOf(v1), revision("\n\n")))
        assertEquals(FindingKind.EMPTIED, finding.kind)
        assertEquals(Severity.HIGH, finding.severity)
        assertEquals(listOf("# Journal", "Monday"), finding.lostLines)
    }

    @Test
    fun largeDeletionWithoutOtherEvidenceIsMedium() {
        val v1 = revision((1..10).joinToString("\n", postfix = "\n") { "line $it" })
        val v2 = revision("line 1\nline 2\nline 3\n")
        val finding = assertNotNull(detector.inspect(listOf(v1), v2))
        assertEquals(FindingKind.MASS_DELETION, finding.kind)
        assertEquals(Severity.MEDIUM, finding.severity)
        assertEquals(7, finding.lostLines.size)
    }

    @Test
    fun smallDeliberateDeletionIsNotReported() {
        val v1 = revision((1..10).joinToString("\n", postfix = "\n") { "line $it" })
        val v2 = revision((1..9).joinToString("\n", postfix = "\n") { "line $it" })
        assertNull(detector.inspect(listOf(v1), v2))
    }

    @Test
    fun lineEndingChangesAloneAreNotReported() {
        val v1 = revision("a\nb\nc\n")
        val v2 = revision("a\r\nb\r\nc\r\n")
        assertNull(detector.inspect(listOf(v1), v2))
    }

    @Test
    fun deletionWithAnOlderTimestampIsResurrected() {
        val v1 = revision("a\nb\nc\nd\n", modifiedAt = 10_000)
        val v2 = revision("a\nb\nc\n", modifiedAt = 4_000)
        val finding = assertNotNull(detector.inspect(listOf(v1), v2))
        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(Severity.MEDIUM, finding.severity)
    }

    @Test
    fun minLostLinesPolicyFiltersSmallLosses() {
        val strict = OverwriteDetector(DetectionPolicy(minLostLines = 3))
        val v1 = revision("a\nb\n")
        val v2 = revision("a\nb\nc\nd\n")
        val back = revision("a\nb\n")
        assertNull(strict.inspect(listOf(v1, v2), back))
    }

    private val body = (1..20).map { "line $it" }
    private val extra = (1..10).map { "extra $it" }

    private fun text(lines: List<String>) = lines.joinToString("\n", postfix = "\n")

    @Test
    fun aStaleCopyWithOneExtraLineResemblesAnOlderVersion() {
        val v1 = revision(text(body))
        val v2 = revision(text(body + extra))
        val v3 = revision(text(listOf("tags: x") + body + extra))
        val incoming = revision(text(listOf("tags: x") + body))

        val finding = assertNotNull(detector.inspect(listOf(v1, v2, v3), incoming))

        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(Severity.MEDIUM, finding.severity)
        val signal = finding.signals.filterIsInstance<Signal.ResemblesOlderRevision>().single()
        assertEquals(v1.id, signal.revisionId)
        assertEquals(2, signal.revisionsBack)
        assertEquals(97, signal.percent)
        assertEquals(v1.id, finding.baseRevisionId)
        assertTrue(finding.signals.none { it is Signal.RecentEditErased })
    }

    @Test
    fun deletingOneLineFromALongNoteDoesNotResembleAnOlderVersion() {
        val v1 = revision(text(body))
        val v2 = revision(text(body + "Z"))
        val incoming = revision(text(body.filterNot { it == "line 3" } + "Z"))

        assertNull(detector.inspect(listOf(v1, v2), incoming))
    }

    @Test
    fun theNewerOfTwoEquallySimilarRevisionsWins() {
        val v1 = revision(text(body))
        val v2 = revision(text(body))
        val v3 = revision(text(listOf("tags: x") + body + extra))
        val incoming = revision(text(listOf("tags: x") + body))

        val finding = assertNotNull(detector.inspect(listOf(v1, v2, v3), incoming))

        val signal = finding.signals.filterIsInstance<Signal.ResemblesOlderRevision>().single()
        assertEquals(v2.id, signal.revisionId)
        assertEquals(1, signal.revisionsBack)
    }

    private val tasks = listOf("# Tasks", "- [x] write intro", "- [x] book venue", "- [ ] send invites") + body

    @Test
    fun oneReopenedTaskAloneIsNotReported() {
        val v1 = revision(text(tasks))
        val incoming = revision(text(tasks.map { if (it == "- [x] write intro") "- [ ] write intro" else it }))
        assertNull(detector.inspect(listOf(v1), incoming))
    }

    @Test
    fun twoReopenedTasksAreLow() {
        val v1 = revision(text(tasks))
        val incoming = revision(text(tasks.map { it.replace("- [x]", "- [ ]") }))

        val finding = assertNotNull(detector.inspect(listOf(v1), incoming))

        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(Severity.LOW, finding.severity)
        assertEquals(Signal.TasksReopened(2), finding.signals.filterIsInstance<Signal.TasksReopened>().single())
    }

    @Test
    fun reopenedTasksRaiseAnotherRule() {
        val v1 = revision(text(tasks), modifiedAt = 50_000)
        val incoming = revision(text(tasks.map { it.replace("- [x]", "- [ ]") }), modifiedAt = 10_000)

        val finding = assertNotNull(detector.inspect(listOf(v1), incoming))

        assertTrue(finding.signals.any { it is Signal.ClockWentBackwards })
        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(Severity.HIGH, finding.severity)
    }

    @Test
    fun reopenedTasksAlongsideAnErasedEditAreReported() {
        val v1 = revision(text(tasks))
        val v2 = revision(text(tasks + listOf("new idea one", "new idea two")))
        val incoming = revision(text(tasks.map { it.replace("- [x]", "- [ ]") }))

        val finding = assertNotNull(detector.inspect(listOf(v1, v2), incoming))

        assertEquals(FindingKind.LOST_UPDATE, finding.kind)
        assertEquals(Severity.HIGH, finding.severity)
        assertTrue(finding.signals.any { it is Signal.RecentEditErased })
        assertTrue(finding.signals.any { it is Signal.TasksReopened })
    }

    @Test
    fun aHeadingRenamedInPlaceIsNotEvidence() {
        val note = listOf("# Plan", "## Ideas") + body
        val v1 = revision(text(note))
        val incoming = revision(text(listOf("# Plan", "## Better ideas") + body.take(5)))

        val finding = assertNotNull(detector.inspect(listOf(v1), incoming))

        assertEquals(FindingKind.MASS_DELETION, finding.kind)
        assertEquals(Severity.MEDIUM, finding.severity)
        assertTrue(finding.signals.none { it is Signal.HeadingsLost })
    }

    @Test
    fun aLostHeadingRaisesMassDeletion() {
        val note = listOf("# Plan", "## Ideas") + body
        val v1 = revision(text(note))
        val incoming = revision(text(listOf("# Plan") + body.take(5)))

        val finding = assertNotNull(detector.inspect(listOf(v1), incoming))

        assertEquals(Severity.HIGH, finding.severity)
        assertEquals(
            Signal.HeadingsLost(listOf("Ideas")),
            finding.signals.filterIsInstance<Signal.HeadingsLost>().single(),
        )
    }

    private val frontMatter = listOf("---", "updated: 2026-12-05", "---") + body
    private val olderFrontMatter = listOf("---", "updated: 2026-11-01", "---") + body

    @Test
    fun aFrontMatterDateGoingBackIsMedium() {
        val finding =
            assertNotNull(detector.inspect(listOf(revision(text(frontMatter))), revision(text(olderFrontMatter))))

        assertEquals(FindingKind.RESURRECTED, finding.kind)
        assertEquals(Severity.MEDIUM, finding.severity)
        assertEquals(
            Signal.FrontMatterDateWentBack("updated", "2026-12-05", "2026-11-01"),
            finding.signals.filterIsInstance<Signal.FrontMatterDateWentBack>().single(),
        )
    }

    @Test
    fun frontMatterThatIsNotAtTheTopIsIgnored() {
        val v1 = revision(text(listOf("intro") + frontMatter))
        val incoming = revision(text(listOf("intro") + olderFrontMatter))
        assertNull(detector.inspect(listOf(v1), incoming))
    }

    @Test
    fun markdownSignalsCanBeTurnedOff() {
        val plain = OverwriteDetector(DetectionPolicy(markdownSignals = false))
        assertNull(plain.inspect(listOf(revision(text(frontMatter))), revision(text(olderFrontMatter))))
        val v1 = revision(text(tasks))
        assertNull(plain.inspect(listOf(v1), revision(text(tasks.map { it.replace("- [x]", "- [ ]") }))))
    }

    @Test
    fun markdownSignalsDoNotApplyToTextFiles() {
        val txt = VaultPath.of("notes/plan.txt")

        fun plain(text: String) = Revision.create(txt, text, observedAtMillis = ++clock, modifiedAtMillis = clock)
        assertNull(detector.inspect(listOf(plain(text(frontMatter))), plain(text(olderFrontMatter))))
        assertNull(
            detector.inspect(listOf(plain(text(tasks))), plain(text(tasks.map { it.replace("- [x]", "- [ ]") }))),
        )
    }

    @Test
    fun examineReportsAddedLinesEvenWithoutAFinding() {
        val v1 = revision("a\n")
        val inspection = detector.examine(listOf(v1), revision("a\nb\n"))
        assertNull(inspection.finding)
        assertEquals(listOf("b"), inspection.addedLines)
    }

    @Test
    fun requiresHistoryOfTheSameFile() {
        assertFailsWith<IllegalArgumentException> { detector.inspect(emptyList(), revision("a\n")) }
        val other = Revision.create(VaultPath.of("other.md"), "x\n", 1, 1)
        assertFailsWith<IllegalArgumentException> { detector.inspect(listOf(other), revision("a\n")) }
    }
}
