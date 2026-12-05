package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlin.test.Test
import kotlin.test.assertEquals

class FormattingTest {
    @Test
    fun relativeTimeUsesTheLargestFittingUnit() {
        val now = 10_000_000_000L
        assertEquals("just now", relativeTime(now - 30_000, now))
        assertEquals("5 min ago", relativeTime(now - 5 * 60_000, now))
        assertEquals("3 h ago", relativeTime(now - 3 * 3_600_000, now))
        assertEquals("yesterday", relativeTime(now - 30 * 3_600_000L, now))
        assertEquals("4 days ago", relativeTime(now - 4 * 86_400_000L, now))
        assertEquals("just now", relativeTime(now + 60_000, now))
    }

    @Test
    fun openAndSevereFindingsComeFirst() {
        fun finding(
            id: String,
            severity: Severity,
            at: Long,
            status: FindingStatus = FindingStatus.OPEN,
        ) = Finding(
            id,
            VaultPath.of("$id.md"),
            FindingKind.MASS_DELETION,
            severity,
            at,
            "r",
            null,
            null,
            emptyList(),
            emptyList(),
            status,
        )

        val sorted =
            listOf(
                finding("resolved", Severity.HIGH, at = 9, status = FindingStatus.RESTORED),
                finding("old-high", Severity.HIGH, at = 1),
                finding("medium", Severity.MEDIUM, at = 8),
                finding("new-high", Severity.HIGH, at = 5),
            ).sortedForDisplay()

        assertEquals(listOf("new-high", "old-high", "medium", "resolved"), sorted.map { it.id })
    }
}
