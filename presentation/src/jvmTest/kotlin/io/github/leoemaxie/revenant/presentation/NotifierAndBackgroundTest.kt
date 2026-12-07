package io.github.leoemaxie.revenant.presentation

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.platform.Notice
import io.github.leoemaxie.revenant.presentation.testing.FakeServices
import io.github.leoemaxie.revenant.presentation.testing.FakeVault
import io.github.leoemaxie.revenant.presentation.testing.MemoryStorage
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotifierAndBackgroundTest {
    private fun finding(id: String) =
        Finding(
            id,
            VaultPath.of("$id.md"),
            FindingKind.LOST_UPDATE,
            Severity.HIGH,
            1,
            "r",
            null,
            null,
            emptyList(),
            emptyList(),
        )

    @Test
    fun notifiedIdsSurviveARestart() =
        runBlocking {
            val storage = MemoryStorage()
            val sent = ArrayList<Notice>()
            val f = finding("a")

            Notifier(storage, "v").afterScan(listOf(f), Severity.MEDIUM, { f }, sent::add)
            Notifier(storage, "v").afterScan(listOf(f), Severity.MEDIUM, { f }, sent::add)

            assertEquals(1, sent.size)
        }

    @Test
    fun aFindingResolvedBeforeTheNoticeIsNotNotified() =
        runBlocking {
            val sent = ArrayList<Notice>()
            val f = finding("a")

            Notifier(MemoryStorage(), "v").afterScan(
                listOf(f),
                Severity.LOW,
                { f.copy(status = io.github.leoemaxie.revenant.core.model.FindingStatus.RESTORED) },
                sent::add,
            )

            assertTrue(sent.isEmpty())
        }

    @Test
    fun aBackgroundScanWithNoVaultDoesNothing() =
        runBlocking {
            assertEquals(BackgroundScan.Outcome.NO_VAULT, BackgroundScan.run(FakeServices(null)))
        }

    @Test
    fun aBackgroundScanScansAndNotifies() =
        runBlocking {
            val note = VaultPath.of("notes/plan.md")
            val vault = FakeVault("background").apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val open: suspend (
                io.github.leoemaxie.revenant.platform.VaultAccess,
            ) -> VaultSession = { VaultSession.load(it, services) }
            val session = open(vault)
            val reuse: suspend (io.github.leoemaxie.revenant.platform.VaultAccess) -> VaultSession = { session }

            assertEquals(BackgroundScan.Outcome.SCANNED, BackgroundScan.run(services, reuse))
            vault.files[note] = ""
            assertEquals(BackgroundScan.Outcome.SCANNED, BackgroundScan.run(services, reuse))

            assertEquals(
                FindingKind.EMPTIED,
                session.findings.value
                    .single()
                    .kind,
            )
            assertEquals(1, services.notices.size)
        }

    @Test
    fun aBackgroundScanRespectsTheSetting() =
        runBlocking {
            val vault = FakeVault("off").apply { files[VaultPath.of("a.md")] = "a\n" }
            val services = FakeServices(vault)
            val session = VaultSession.load(vault, services)
            session.updateSettings { it.copy(keepWatchingWhenClosed = false) }

            assertEquals(BackgroundScan.Outcome.WATCH_OFF, BackgroundScan.run(services) { session })
        }

    @Test
    fun aBackgroundReadFailureAsksForARetry() =
        runBlocking {
            val vault = FakeVault("broken").apply { failReads = true }
            val services = FakeServices(vault)
            val session = VaultSession.load(vault, services)

            assertEquals(BackgroundScan.Outcome.RETRY, BackgroundScan.run(services) { session })
        }
}
