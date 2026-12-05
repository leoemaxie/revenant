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

    @Test
    fun requiresHistoryOfTheSameFile() {
        assertFailsWith<IllegalArgumentException> { detector.inspect(emptyList(), revision("a\n")) }
        val other = Revision.create(VaultPath.of("other.md"), "x\n", 1, 1)
        assertFailsWith<IllegalArgumentException> { detector.inspect(listOf(other), revision("a\n")) }
    }
}
