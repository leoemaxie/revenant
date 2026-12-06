package io.github.leoemaxie.revenant.core.canary

import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanaryTest {
    private val own = "aaaaaaaaaaaaaaaa"
    private val other = "3f9a1c22b7e04d18"

    private fun file(
        deviceId: String,
        counter: Long,
        label: String = "Device",
    ) = ObservedFile(
        VaultPath.of(".revenant/canary/${CanaryFormat.fileName(deviceId)}"),
        CanaryFormat.format(CanaryRecord(deviceId, label, counter, 1_000)).encodeToByteArray(),
        0,
    )

    @Test
    fun formatRoundTrips() {
        val record = CanaryRecord(other, "Laptop", 1842, 1_796_467_200_000)
        val text = CanaryFormat.format(record)

        assertEquals(
            "revenant-canary 1\ndevice: 3f9a1c22b7e04d18\nlabel: Laptop\ncounter: 1842\nwritten: 1796467200000\n",
            text,
        )
        assertEquals(record, CanaryFormat.parse(text))
        assertEquals(record, CanaryFormat.parse(text.replace("\n", "\r\n")))
    }

    @Test
    fun labelsLoseNewlines() {
        val text = CanaryFormat.format(CanaryRecord(other, "Two\nlines\r", 1, 1))
        assertEquals("Two lines", CanaryFormat.parse(text)?.label)
    }

    @Test
    fun rejectsMalformedInput() {
        val good = CanaryFormat.format(CanaryRecord(other, "Laptop", 7, 1))
        val bad =
            listOf(
                "",
                good.replace("revenant-canary 1", "revenant-canary 2"),
                good.replace("counter: 7", "counter: seven"),
                good.replace("counter: 7", "counter: -1"),
                good.replace("counter: 7\n", ""),
                good.replace("label: Laptop\n", ""),
                good.replace(other, "NOT-HEX-AT-ALL!!"),
                good.replace(other, "3f9a1c22"),
                good + "extra: junk\n",
                good + "counter: 8\n",
                good + "no colon here\n",
            )
        bad.forEach { assertNull(CanaryFormat.parse(it), "should reject:\n$it") }
    }

    @Test
    fun anotherDeviceCountingUpIsQuiet() {
        val ledger = CanaryLedger(emptyList())
        ledger.observe(listOf(file(other, 5)), own, 1_000)
        val report = ledger.observe(listOf(file(other, 6)), own, 2_000)

        assertTrue(report.findings.isEmpty())
        assertEquals(6, ledger.states().single().highestCounter)
    }

    @Test
    fun anotherDeviceGoingBackIsReportedOnceThenAgainIfItDropsFurther() {
        val ledger = CanaryLedger(emptyList())
        ledger.observe(listOf(file(other, 10, "Phone")), own, 1_000)

        val drop = ledger.observe(listOf(file(other, 7, "Phone")), own, 2_000)
        val same = ledger.observe(listOf(file(other, 7, "Phone")), own, 3_000)
        val further = ledger.observe(listOf(file(other, 4, "Phone")), own, 4_000)

        val finding = drop.findings.single()
        assertEquals(FindingKind.SYNC_ROLLBACK, finding.kind)
        assertEquals(Severity.MEDIUM, finding.severity)
        assertEquals(listOf<Signal>(Signal.CanaryWentBackwards(other, "Phone", 10, 7)), finding.signals)
        assertTrue(finding.lostLines.isEmpty())
        assertTrue(same.findings.isEmpty())
        assertEquals(1, further.findings.size)
    }

    @Test
    fun ourOwnCanaryGoingBackIsHigh() {
        val ledger = CanaryLedger(emptyList())
        val first = assertNotNull(ledger.nextOwnCanary(own, "Laptop", 1_000, 600_000))
        val second = assertNotNull(ledger.nextOwnCanary(own, "Laptop", 700_000, 600_000))
        assertEquals(1, CanaryFormat.parse(first)?.counter)
        assertEquals(2, CanaryFormat.parse(second)?.counter)

        val report = ledger.observe(listOf(file(own, 1)), own, 800_000)

        assertEquals(Severity.HIGH, report.findings.single().severity)
    }

    @Test
    fun ownCanaryRespectsTheInterval() {
        val ledger = CanaryLedger(emptyList())
        assertNotNull(ledger.nextOwnCanary(own, "Laptop", 1_000, 600_000))
        assertNull(ledger.nextOwnCanary(own, "Laptop", 500_000, 600_000))
        assertNotNull(ledger.nextOwnCanary(own, "Laptop", 601_000, 600_000))
    }

    @Test
    fun aFailedOwnWriteIsNotLaterSeenAsARollback() {
        val ledger = CanaryLedger(emptyList())
        ledger.nextOwnCanary(own, "Laptop", 1_000, 600_000)
        ledger.observe(listOf(file(own, 1)), own, 2_000)
        ledger.nextOwnCanary(own, "Laptop", 700_000, 600_000)

        ledger.cancelOwnWrite(own)
        val report = ledger.observe(listOf(file(own, 1)), own, 800_000)

        assertTrue(report.findings.isEmpty())
    }

    @Test
    fun malformedAndVanishedCanariesMakeNoFinding() {
        val ledger = CanaryLedger(emptyList())
        ledger.observe(listOf(file(other, 3)), own, 1_000)
        val junk = ObservedFile(VaultPath.of(".revenant/canary/junk.txt"), "hello".encodeToByteArray(), 0)

        val report = ledger.observe(listOf(junk), own, 2_000)

        assertTrue(report.findings.isEmpty())
        assertEquals(listOf(junk.path), report.malformed)
        assertEquals(3, report.devices.single().highestCounter)
    }

    @Test
    fun statesSurviveAStoreRoundTrip() {
        val ledger = CanaryLedger(emptyList())
        ledger.observe(listOf(file(other, 10)), own, 1_000)
        ledger.observe(listOf(file(other, 7)), own, 2_000)
        ledger.nextOwnCanary(own, "Laptop", 3_000, 600_000)
        val store = RevisionStore().apply { setCanaryStates(ledger.states()) }

        val reloaded = CanaryLedger(StoreCodec.decode(StoreCodec.encode(store)).canaryStates())
        val again = reloaded.observe(listOf(file(other, 7)), own, 4_000)

        assertEquals(ledger.states(), store.canaryStates().sortedWith(compareBy({ it.label }, { it.deviceId })))
        assertTrue(again.findings.isEmpty())
    }
}
