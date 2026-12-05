package io.github.leoemaxie.revenant.core.text

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LineDiffTest {
    @Test
    fun splitLinesTreatsAllLineEndingsAlike() {
        assertEquals(listOf("a", "b", "c"), splitLines("a\r\nb\rc\n"))
        assertEquals(emptyList(), splitLines(""))
        assertEquals(listOf(""), splitLines("\n"))
    }

    @Test
    fun identicalInputsProduceOnlyKeeps() {
        val lines = listOf("a", "b", "c")
        val diff = LineDiff.compute(lines, lines)
        assertTrue(diff.isUnchanged)
        assertTrue(diff.removed.isEmpty() && diff.added.isEmpty())
    }

    @Test
    fun reportsRemovedAndAddedLines() {
        val diff = LineDiff.compute(listOf("a", "b", "c", "d"), listOf("a", "c", "e", "d"))
        assertEquals(listOf("b"), diff.removed)
        assertEquals(listOf("e"), diff.added)
        assertEquals(intArrayOf(0, -1, 1, 3).toList(), diff.oldToNew.toList())
    }

    @Test
    fun handlesEmptySides() {
        assertEquals(listOf("x", "y"), LineDiff.compute(emptyList(), listOf("x", "y")).added)
        assertEquals(listOf("x", "y"), LineDiff.compute(listOf("x", "y"), emptyList()).removed)
        assertTrue(LineDiff.compute(emptyList(), emptyList()).edits.isEmpty())
    }

    @Test
    fun editScriptAlwaysRebuildsTheNewVersion() {
        val random = Random(seed = 42)
        repeat(300) {
            val old = List(random.nextInt(0, 25)) { "line ${random.nextInt(0, 8)}" }
            val new = List(random.nextInt(0, 25)) { "line ${random.nextInt(0, 8)}" }
            val diff = LineDiff.compute(old, new)
            assertTrue(diff.exact)
            assertEquals(new, rebuild(diff))
            assertEquals(old, diff.edits.mapNotNull { edit -> oldLineOf(edit)?.let { old[it] } })
            assertTrue(diff.edits.count { it !is Edit.Keep } <= old.size + new.size)
        }
    }

    @Test
    fun editScriptIsMinimalForAKnownCase() {
        // The classic Myers example: ABCABBA to CBABAC has an edit distance of 5.
        val diff = LineDiff.compute("ABCABBA".map(Char::toString), "CBABAC".map(Char::toString))
        assertEquals(5, diff.edits.count { it !is Edit.Keep })
    }

    @Test
    fun fallsBackToACoarseResultBeyondTheBudget() {
        val old = List(50) { "old $it" }
        val new = List(50) { "new $it" }
        val diff = LineDiff.compute(old, new, maxEditDistance = 10)
        assertFalse(diff.exact)
        assertEquals(old, diff.removed)
        assertEquals(new, diff.added)
    }

    private fun rebuild(diff: LineDiff): List<String> =
        diff.edits.mapNotNull { edit ->
            when (edit) {
                is Edit.Keep -> diff.old[edit.oldIndex]
                is Edit.Insert -> diff.new[edit.newIndex]
                is Edit.Delete -> null
            }
        }

    private fun oldLineOf(edit: Edit): Int? =
        when (edit) {
            is Edit.Keep -> edit.oldIndex
            is Edit.Delete -> edit.oldIndex
            is Edit.Insert -> null
        }
}
