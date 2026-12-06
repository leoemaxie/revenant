package io.github.leoemaxie.revenant.core.stats

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VaultStatsTest {
    /** Tuesday 2026-12-01 09:00 UTC. */
    private val tuesdayMorning = 1_796_115_600_000L

    /** Sunday 2026-12-06 12:00 UTC. */
    private val now = 1_796_558_400_000L
    private val hour = 3_600_000L
    private val day = VaultStats.DAY_MILLIS

    private var counter = 0

    private fun finding(
        at: Long,
        kind: FindingKind = FindingKind.LOST_UPDATE,
        severity: Severity = Severity.HIGH,
        resolution: Resolution? = null,
    ) = Finding(
        id = "f${counter++}",
        path = VaultPath.of("n$counter.md"),
        kind = kind,
        severity = severity,
        detectedAtMillis = at,
        overwrittenRevisionId = "r",
        incomingRevisionId = null,
        baseRevisionId = null,
        signals = emptyList(),
        lostLines = emptyList(),
        status = resolution?.reason?.status ?: FindingStatus.OPEN,
        resolution = resolution,
    )

    private val tuesdayCluster =
        listOf(
            finding(tuesdayMorning),
            finding(tuesdayMorning + hour / 2, severity = Severity.MEDIUM),
            finding(tuesdayMorning + hour, kind = FindingKind.VANISHED),
            finding(now - hour),
        )

    @Test
    fun countsByWindowKindAndSeverity() {
        val old = finding(now - 20 * day, kind = FindingKind.EMPTIED)
        val stats = VaultStats.compute(tuesdayCluster + old, now, utcOffsetMinutes = 0)

        assertEquals(4, stats.last7Days.total)
        assertEquals(5, stats.last30Days.total)
        assertEquals(3, stats.last7Days.byKind[FindingKind.LOST_UPDATE])
        assertEquals(1, stats.last30Days.byKind[FindingKind.EMPTIED])
        assertEquals(1, stats.last7Days.bySeverity[Severity.MEDIUM])
        assertEquals(5, stats.open)
        assertEquals(listOf(1, 3, 0, 0, 0, 0, 1), stats.byWeekday)
        assertEquals(2, stats.byHour[9])
        assertEquals(1, stats.byHour[10])
        assertEquals(1, stats.byHour[11])
        assertEquals(1, stats.byHour[12])
    }

    @Test
    fun saysWhenMostLossesShareADayAndPartOfTheDay() {
        val stats = VaultStats.compute(tuesdayCluster, now, utcOffsetMinutes = 0)

        assertEquals("4 losses in the last 30 days.", HealthSentences.summary(stats))
        assertEquals("Most happened on Tuesday mornings.", HealthSentences.pattern(stats))
    }

    @Test
    fun usesLocalTime() {
        val stats = VaultStats.compute(tuesdayCluster, now, utcOffsetMinutes = 10 * 60)
        assertEquals("Most happened on Tuesday evenings.", HealthSentences.pattern(stats))
    }

    @Test
    fun claimsNoPatternWithFewerThanFourFindings() {
        val stats = VaultStats.compute(tuesdayCluster.take(3), now, utcOffsetMinutes = 0)
        assertEquals("3 losses in the last 30 days.", HealthSentences.summary(stats))
        assertNull(HealthSentences.pattern(stats))
    }

    @Test
    fun claimsNoPatternWhenLossesAreSpreadOut() {
        val spread = (0 until 4).map { finding(tuesdayMorning + it * (day + 6 * hour)) }
        assertNull(HealthSentences.pattern(VaultStats.compute(spread, now, utcOffsetMinutes = 0)))
    }

    @Test
    fun summaryForNoneAndOne() {
        assertEquals("No losses in the last 30 days.", HealthSentences.summary(VaultStats.compute(emptyList(), now, 0)))
        assertEquals(
            "1 loss in the last 30 days.",
            HealthSentences.summary(VaultStats.compute(tuesdayCluster.take(1), now, 0)),
        )
    }

    @Test
    fun pruningKeepsTotalsAndFalseAlarmRates() {
        val store = RevisionStore()
        val longAgo = now - 200 * day
        store.putFinding(
            finding(
                longAgo,
                FindingKind.VANISHED,
                resolution = Resolution(ResolutionReason.FALSE_ALARM, null, longAgo),
            ),
        )
        store.putFinding(finding(longAgo, FindingKind.VANISHED))
        store.putFinding(
            finding(now - day, FindingKind.VANISHED, resolution = Resolution(ResolutionReason.RESTORED, null, now)),
        )
        val before = VaultStats.compute(store.findings(), now, 0, store.prunedCounts())

        val pruned = VaultStats.prune(store, now)
        val reloaded = StoreCodec.decode(StoreCodec.encode(store))
        val after = VaultStats.compute(reloaded.findings(), now, 0, reloaded.prunedCounts())

        assertEquals(1, pruned)
        assertEquals(2, reloaded.findings().size)
        assertEquals(before.allTimeByKind, after.allTimeByKind)
        assertEquals(3L, after.allTimeByKind[FindingKind.VANISHED])
        assertEquals(before.falseAlarmRate, after.falseAlarmRate)
        assertEquals(1.0 / 3, after.falseAlarmRate[FindingKind.VANISHED])
    }
}
