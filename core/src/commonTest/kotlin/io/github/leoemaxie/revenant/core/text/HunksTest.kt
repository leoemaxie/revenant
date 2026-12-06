package io.github.leoemaxie.revenant.core.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HunksTest {
    private val current = listOf("a", "X", "b", "Y", "c", "Z", "d")
    private val overwritten = listOf("a", "x", "b", "y", "c", "z", "d")

    @Test
    fun identicalTextsHaveNoHunks() {
        val hunks = Hunks.between(current, current)
        assertTrue(hunks.isEmpty())
        assertEquals(current.joinToString("\n", postfix = "\n"), Hunks.apply(current, hunks, emptySet()))
    }

    @Test
    fun selectingNoneKeepsTheCurrentTextAndAllRestoresTheOverwritten() {
        val hunks = Hunks.between(current, overwritten)
        assertEquals(3, hunks.size)
        assertEquals(current.joinToString("\n", postfix = "\n"), Hunks.apply(current, hunks, emptySet()))
        assertEquals(
            overwritten.joinToString("\n", postfix = "\n"),
            Hunks.apply(current, hunks, hunks.map { it.index }.toSet()),
        )
    }

    @Test
    fun selectsOneOfThree() {
        val hunks = Hunks.between(current, overwritten)
        assertEquals(listOf("Y"), hunks[1].currentLines)
        assertEquals(listOf("y"), hunks[1].overwrittenLines)
        assertEquals("a\nX\nb\ny\nc\nZ\nd\n", Hunks.apply(current, hunks, setOf(1)))
    }

    @Test
    fun adjacentChangesFormOneHunk() {
        val hunks = Hunks.between(listOf("a", "X", "Y", "b"), listOf("a", "x", "b"))
        val hunk = hunks.single()
        assertEquals(1, hunk.currentStart)
        assertEquals(listOf("X", "Y"), hunk.currentLines)
        assertEquals(listOf("x"), hunk.overwrittenLines)
    }

    @Test
    fun pureInsertionsAreRestoredInPlace() {
        val hunks = Hunks.between(listOf("a", "c"), listOf("a", "b", "c"))
        assertEquals(1, hunks.single().currentStart)
        assertEquals("a\nb\nc\n", Hunks.apply(listOf("a", "c"), hunks, setOf(0)))
    }

    @Test
    fun emptyCurrentText() {
        val hunks = Hunks.between(emptyList(), listOf("a", "b"))
        assertEquals("", Hunks.apply(emptyList(), hunks, emptySet()))
        assertEquals("a\nb\n", Hunks.apply(emptyList(), hunks, setOf(0)))
    }

    @Test
    fun emptyOverwrittenText() {
        val hunks = Hunks.between(listOf("a", "b"), emptyList())
        assertEquals("", Hunks.apply(listOf("a", "b"), hunks, setOf(0)))
    }

    @Test
    fun trailingNewlineFollowsTheCurrentText() {
        val hunks = Hunks.between(current, overwritten)
        assertEquals("a\nX\nb\ny\nc\nZ\nd", Hunks.apply(current, hunks, setOf(1), trailingNewline = false))
    }
}
