package io.github.leoemaxie.revenant.core.stats

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.store.RevisionStore

/** Counts of findings in one time window. */
data class WindowCounts(
    val total: Int,
    val byKind: Map<FindingKind, Int>,
    val bySeverity: Map<Severity, Int>,
)

/**
 * The numbers behind the vault health page. Pure: computed from findings, the current time and a
 * UTC offset, never from the system clock.
 *
 * @property byHour findings in the last 30 days per local hour of day, index 0 to 23.
 * @property byWeekday findings in the last 30 days per local weekday, Monday first.
 * @property falseAlarmRate per kind, the share of findings dismissed as a false alarm, including
 * findings already pruned.
 * @property allTimeByKind every finding ever recorded per kind, including pruned ones.
 */
data class VaultStats(
    val last7Days: WindowCounts,
    val last30Days: WindowCounts,
    val byHour: List<Int>,
    val byWeekday: List<Int>,
    val open: Int,
    val falseAlarmRate: Map<FindingKind, Double>,
    val allTimeByKind: Map<FindingKind, Long>,
) {
    companion object {
        const val DAY_MILLIS: Long = 86_400_000L
        private const val HOUR_MILLIS = 3_600_000L
        private const val MINUTE_MILLIS = 60_000L
        private const val HOURS_PER_DAY = 24
        private const val DAYS_PER_WEEK = 7

        /** 1970-01-01 was a Thursday; with Monday as 0 that is 3. */
        private const val EPOCH_WEEKDAY = 3

        /** Resolved findings older than this are pruned into totals. */
        const val RETENTION_MILLIS: Long = 180 * DAY_MILLIS

        private const val KIND_PREFIX = "kind:"
        private const val FALSE_ALARM_PREFIX = "falseAlarm:"

        /** Computes the stats for [findings] at [nowMillis], in local time [utcOffsetMinutes] from UTC. */
        fun compute(
            findings: List<Finding>,
            nowMillis: Long,
            utcOffsetMinutes: Int,
            pruned: Map<String, Long> = emptyMap(),
        ): VaultStats {
            val recent7 = findings.filter { nowMillis - it.detectedAtMillis in 0 until 7 * DAY_MILLIS }
            val recent30 = findings.filter { nowMillis - it.detectedAtMillis in 0 until 30 * DAY_MILLIS }
            val byHour = MutableList(HOURS_PER_DAY) { 0 }
            val byWeekday = MutableList(DAYS_PER_WEEK) { 0 }
            for (finding in recent30) {
                val local = finding.detectedAtMillis + utcOffsetMinutes * MINUTE_MILLIS
                byHour[(local.mod(DAY_MILLIS) / HOUR_MILLIS).toInt()]++
                byWeekday[(local.floorDiv(DAY_MILLIS) + EPOCH_WEEKDAY).mod(DAYS_PER_WEEK.toLong()).toInt()]++
            }
            val allTime =
                FindingKind.entries.associateWith { kind ->
                    findings.count { it.kind == kind } + (pruned[KIND_PREFIX + kind.name] ?: 0L)
                }
            val falseAlarms =
                FindingKind.entries.associateWith { kind ->
                    findings.count { it.kind == kind && it.resolution?.reason == ResolutionReason.FALSE_ALARM } +
                        (pruned[FALSE_ALARM_PREFIX + kind.name] ?: 0L)
                }
            val rates =
                FindingKind.entries
                    .filter { (allTime[it] ?: 0L) > 0 }
                    .associateWith { (falseAlarms[it] ?: 0L).toDouble() / (allTime[it] ?: 1L) }
            return VaultStats(
                last7Days = window(recent7),
                last30Days = window(recent30),
                byHour = byHour,
                byWeekday = byWeekday,
                open = findings.count { it.status == FindingStatus.OPEN },
                falseAlarmRate = rates,
                allTimeByKind = allTime.filterValues { it > 0 },
            )
        }

        /**
         * Removes resolved findings older than [retentionMillis] from [store], after adding them to
         * the store's pruned totals so all time counts and false alarm rates stay correct.
         *
         * @return how many findings were pruned.
         */
        fun prune(
            store: RevisionStore,
            nowMillis: Long,
            retentionMillis: Long = RETENTION_MILLIS,
        ): Int {
            val old =
                store.findings().filter {
                    it.status != FindingStatus.OPEN &&
                        nowMillis - (it.resolution?.atMillis ?: it.detectedAtMillis) > retentionMillis
                }
            if (old.isEmpty()) return 0
            val counts = LinkedHashMap<String, Long>()
            for (finding in old) {
                counts[KIND_PREFIX + finding.kind.name] = (counts[KIND_PREFIX + finding.kind.name] ?: 0L) + 1
                if (finding.resolution?.reason == ResolutionReason.FALSE_ALARM) {
                    counts[FALSE_ALARM_PREFIX + finding.kind.name] =
                        (counts[FALSE_ALARM_PREFIX + finding.kind.name] ?: 0L) + 1
                }
            }
            store.addPrunedCounts(counts)
            store.removeFindings(old.map { it.id })
            return old.size
        }

        private fun window(findings: List<Finding>): WindowCounts =
            WindowCounts(
                total = findings.size,
                byKind = findings.groupingBy { it.kind }.eachCount(),
                bySeverity = findings.groupingBy { it.severity }.eachCount(),
            )
    }
}

/** Plain sentences that describe [VaultStats], for the health page. */
object HealthSentences {
    private val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    /** A part of the day, as hours from [startHour] to [startHour] + 5. */
    enum class DayPart(
        val startHour: Int,
        val phrase: String,
        val plural: String,
    ) {
        NIGHT(0, "at night", "nights"),
        MORNING(6, "in the morning", "mornings"),
        AFTERNOON(12, "in the afternoon", "afternoons"),
        EVENING(18, "in the evening", "evenings"),
    }

    private const val MIN_FINDINGS_FOR_PATTERN = 4
    private const val HOURS_PER_PART = 6

    /** "4 losses in the last 30 days." */
    fun summary(stats: VaultStats): String =
        when (val total = stats.last30Days.total) {
            0 -> "No losses in the last 30 days."
            1 -> "1 loss in the last 30 days."
            else -> "$total losses in the last 30 days."
        }

    /**
     * A sentence such as "Most happened on Tuesday mornings.", or null when there is no clear
     * pattern. A pattern needs at least 4 findings, with at least half of them on one weekday or in
     * one part of the day.
     */
    fun pattern(stats: VaultStats): String? {
        val total = stats.last30Days.total
        if (total < MIN_FINDINGS_FOR_PATTERN) return null
        val weekday =
            stats.byWeekday
                .withIndex()
                .maxByOrNull { it.value }
                ?.takeIf { it.value * 2 >= total }
        val parts =
            DayPart.entries.map { part ->
                part to
                    (0 until HOURS_PER_PART).sumOf { stats.byHour[part.startHour + it] }
            }
        val part = parts.maxByOrNull { it.second }?.takeIf { it.second * 2 >= total }?.first
        return when {
            weekday != null && part != null -> "Most happened on ${WEEKDAYS[weekday.index]} ${part.plural}."
            weekday != null -> "Most happened on ${WEEKDAYS[weekday.index]}s."
            part != null -> "Most happened ${part.phrase}."
            else -> null
        }
    }
}
