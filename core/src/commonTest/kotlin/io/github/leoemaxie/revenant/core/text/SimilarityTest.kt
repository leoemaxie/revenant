package io.github.leoemaxie.revenant.core.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SimilarityTest {
    @Test
    fun identicalTextsAreFullySimilar() {
        assertEquals(1.0, similarity(listOf("a", "b"), listOf("a", "b")))
        assertEquals(1.0, similarity(emptyList(), listOf("", "  ")))
    }

    @Test
    fun disjointTextsShareNothing() {
        assertEquals(0.0, similarity(listOf("a", "b"), listOf("c", "d")))
    }

    @Test
    fun countsKeptLinesOverBothSizes() {
        assertEquals(0.5, similarity(listOf("x", "y"), listOf("x", "z")))
    }

    @Test
    fun blankLinesDoNotCount() {
        assertEquals(1.0, similarity(listOf("a", "", "b"), listOf("a", "b", "   ")))
    }

    @Test
    fun aDiffOverBudgetIsUnknown() {
        val a = (1..20).map { "a$it" }
        val b = (1..20).map { "b$it" }
        assertNull(similarity(a, b, maxEditDistance = 2))
    }
}
