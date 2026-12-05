package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Severity

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val MINUTES_PER_HOUR = 60L
private const val HOURS_PER_DAY = 24L

/** Formats the time between [thenMillis] and [nowMillis] as "just now", "5 min ago", and so on. */
fun relativeTime(
    thenMillis: Long,
    nowMillis: Long,
): String {
    val seconds = ((nowMillis - thenMillis) / MILLIS_PER_SECOND).coerceAtLeast(0)
    val minutes = seconds / SECONDS_PER_MINUTE
    val hours = minutes / MINUTES_PER_HOUR
    val days = hours / HOURS_PER_DAY
    return when {
        seconds < SECONDS_PER_MINUTE -> "just now"
        minutes < MINUTES_PER_HOUR -> "$minutes min ago"
        hours < HOURS_PER_DAY -> "$hours h ago"
        days == 1L -> "yesterday"
        else -> "$days days ago"
    }
}

/** A short label for a severity, used on badges. */
fun Severity.label(): String =
    when (this) {
        Severity.HIGH -> "High"
        Severity.MEDIUM -> "Medium"
        Severity.LOW -> "Low"
    }

/** A past tense label for a resolved finding, or null while it is open. */
fun FindingStatus.resolutionLabel(): String? =
    when (this) {
        FindingStatus.OPEN -> null
        FindingStatus.RESTORED -> "Restored"
        FindingStatus.MERGED -> "Merged"
        FindingStatus.DISMISSED -> "Dismissed"
    }

/** One line summary of what was lost, for list rows. */
fun Finding.lossSummary(): String =
    when (val count = lostLines.size) {
        0 -> "No text lost"
        1 -> "1 line lost"
        else -> "$count lines lost"
    }

/** Open findings first, most severe first, then newest first. */
fun List<Finding>.sortedForDisplay(): List<Finding> =
    sortedWith(
        compareBy<Finding> { it.status != FindingStatus.OPEN }
            .thenByDescending { it.severity }
            .thenByDescending { it.detectedAtMillis },
    )
