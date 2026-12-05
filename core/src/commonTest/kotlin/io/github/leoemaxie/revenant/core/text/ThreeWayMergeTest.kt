package io.github.leoemaxie.revenant.core.text

import kotlin.test.Test
import kotlin.test.assertEquals

class ThreeWayMergeTest {
    private val base = listOf("# Plan", "intro", "middle", "end")

    @Test
    fun takesTheOnlySideThatChanged() {
        val ours = listOf("# Plan", "intro, expanded", "middle", "end")
        val result = ThreeWayMerge.merge(base, ours, base)
        assertEquals(ours, result.lines)
        assertEquals(0, result.conflicts)
    }

    @Test
    fun combinesChangesInDifferentRegions() {
        val ours = listOf("# Plan", "intro, expanded", "middle", "end")
        val theirs = listOf("# Plan", "intro", "middle", "end, rewritten")
        val result = ThreeWayMerge.merge(base, ours, theirs)
        assertEquals(listOf("# Plan", "intro, expanded", "middle", "end, rewritten"), result.lines)
        assertEquals(0, result.conflicts)
    }

    @Test
    fun keepsBothInsertionsAtTheSamePlace() {
        val ours = base + listOf("from laptop")
        val theirs = base + listOf("from phone")
        val result = ThreeWayMerge.merge(base, ours, theirs)
        assertEquals(base + listOf("from laptop", "from phone"), result.lines)
        assertEquals(0, result.conflicts)
    }

    @Test
    fun takesIdenticalChangesOnce() {
        val both = listOf("# Plan", "intro", "middle", "same new ending")
        assertEquals(both, ThreeWayMerge.merge(base, both, both).lines)
    }

    @Test
    fun marksConflictingRewritesOfTheSameLine() {
        val ours = listOf("# Plan", "intro A", "middle", "end")
        val theirs = listOf("# Plan", "intro B", "middle", "end")
        val result = ThreeWayMerge.merge(base, ours, theirs)
        assertEquals(1, result.conflicts)
        assertEquals(
            listOf(
                "# Plan",
                ThreeWayMerge.MARKER_OURS,
                "intro A",
                ThreeWayMerge.MARKER_SEPARATOR,
                "intro B",
                ThreeWayMerge.MARKER_THEIRS,
                "middle",
                "end",
            ),
            result.lines,
        )
    }

    @Test
    fun textEndsWithANewline() {
        assertEquals("a\nb\n", MergeResult(listOf("a", "b"), 0).text)
        assertEquals("", MergeResult(emptyList(), 0).text)
    }
}
