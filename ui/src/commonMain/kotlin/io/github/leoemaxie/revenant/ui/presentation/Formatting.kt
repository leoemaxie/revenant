package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal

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

/** A short label for why a finding was resolved. */
fun ResolutionReason.label(): String =
    when (this) {
        ResolutionReason.RESTORED -> "Restored"
        ResolutionReason.MERGED -> "Merged"
        ResolutionReason.PARTIAL_RESTORE -> "Partly restored"
        ResolutionReason.INTENTIONAL -> "Intentional"
        ResolutionReason.FALSE_ALARM -> "False alarm"
        ResolutionReason.ALREADY_FIXED -> "Already fixed"
        ResolutionReason.FOUND_ELSEWHERE -> "Found elsewhere"
        ResolutionReason.CONFLICT_MERGED -> "Merged into original"
        ResolutionReason.KEPT_ORIGINAL -> "Kept original"
        ResolutionReason.KEPT_COPY -> "Kept copy"
    }

/** The label of a resolved finding, preferring its reason, or null while it is open. */
fun Finding.resolutionLabel(): String? =
    if (status == FindingStatus.OPEN) null else resolution?.reason?.label() ?: status.resolutionLabel()

/** True when the user can undo how this finding was resolved. */
fun Finding.canUndo(): Boolean =
    status != FindingStatus.OPEN && (resolution?.reason?.undoable ?: (status == FindingStatus.DISMISSED))

/** One line summary of what was lost, for list rows. */
fun Finding.lossSummary(): String =
    when (kind) {
        FindingKind.SYNC_ROLLBACK -> {
            signals
                .filterIsInstance<Signal.CanaryWentBackwards>()
                .firstOrNull()
                ?.let { "Counter went from ${it.from} to ${it.to}" } ?: "Counter went backwards"
        }

        FindingKind.CONFLICT_COPY -> {
            when (val count = lostLines.size) {
                0 -> "Copy adds nothing new"
                1 -> "1 line only in the copy"
                else -> "$count lines only in the copy"
            }
        }

        else -> {
            when (val count = lostLines.size) {
                0 -> "No text lost"
                1 -> "1 line lost"
                else -> "$count lines lost"
            }
        }
    }

/** Open findings first, most severe first, then newest first. */
fun List<Finding>.sortedForDisplay(): List<Finding> =
    sortedWith(
        compareBy<Finding> { it.status != FindingStatus.OPEN }
            .thenByDescending { it.severity }
            .thenByDescending { it.detectedAtMillis },
    )

/** The notification choice for a minimum severity, as shown in Settings. */
fun notificationLabel(minimum: Severity?): String =
    when (minimum) {
        null -> "Off"
        Severity.HIGH -> "High only"
        Severity.MEDIUM -> "Medium and high"
        Severity.LOW -> "All"
    }

/** A scan interval in plain words, such as "4 seconds". */
fun intervalLabel(millis: Long): String {
    val seconds = millis / MILLIS_PER_SECOND
    return if (seconds == 1L) "1 second" else "$seconds seconds"
}

/** A byte count in MiB, such as "5 MiB". */
fun mebibytesLabel(bytes: Int): String = "${bytes / BYTES_PER_MEBIBYTE} MiB"

/** Bytes in one MiB. */
const val BYTES_PER_MEBIBYTE: Int = 1_048_576
