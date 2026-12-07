package io.github.leoemaxie.revenant.presentation

import io.github.leoemaxie.revenant.core.canary.CanaryFormat
import io.github.leoemaxie.revenant.core.canary.CanaryRecord
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.platform.controlPath
import io.github.leoemaxie.revenant.presentation.testing.FakeServices
import io.github.leoemaxie.revenant.presentation.testing.FakeVault
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class VaultSessionTest {
    private val note = VaultPath.of("notes/plan.md")

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(10_000) { block() } }

    private suspend fun sessionWithFinding(
        vault: FakeVault,
        services: FakeServices,
    ): VaultSession {
        val session = VaultSession.load(vault, services)
        vault.files[note] = "h\na\nm\nb\nt\n"
        session.scanOnce()
        vault.files[note] = "h\nA\nm\nB\nt\n"
        session.scanOnce()
        vault.files[note] = "h\na\nm\nb\nt\n"
        session.scanOnce()
        return session
    }

    @Test
    fun twoScansNeverRunAtOnce() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            vault.readDelayMillis = 100
            val session = VaultSession.load(vault, FakeServices(vault))

            coroutineScopeOf { listOf(async { session.scanOnce() }, async { session.scanOnce() }).awaitAll() }

            assertEquals(1, vault.maxConcurrentReads.get())
        }

    @Test
    fun anApplyWaitsForARunningScan() =
        test {
            val vault = FakeVault()
            val services = FakeServices(vault)
            val session = sessionWithFinding(vault, services)
            val finding = session.findings.value.single()
            vault.events.clear()
            vault.readDelayMillis = 200

            coroutineScopeOf {
                launch { session.scanOnce() }
                delay(50)
                launch { session.apply(finding.id, FixChoice.Restore) }
            }

            assertEquals(listOf("read-start", "read-end", "write $note"), vault.events.toList())
        }

    @Test
    fun theSameVaultSharesOneSession() =
        test {
            val vault = FakeVault("shared")
            val services = FakeServices(vault)
            val first = Sessions.open(vault, services)
            val second = Sessions.open(vault, services)
            assertSame(first, second)
            Sessions.close(first)
        }

    @Test
    fun aPartialRestoreIsNotReportedNextScan() =
        test {
            val vault = FakeVault()
            val session = sessionWithFinding(vault, FakeServices(vault))
            val finding = session.findings.value.single()
            assertEquals(2, session.plan(finding.id)?.hunks?.size)

            val result = session.apply(finding.id, FixChoice.Partial(setOf(1)))
            val report = session.scanOnce()

            assertTrue(result is ApplyResult.Written)
            assertEquals("h\na\nm\nB\nt\n", vault.files[note])
            assertTrue(report.newFindings.isEmpty())
            assertEquals(
                "1 of 2 blocks brought back",
                session.findings.value
                    .single()
                    .resolution
                    ?.note,
            )
        }

    @Test
    fun aFailedDeleteKeepsTheFindingResolvedAndSaysSo() =
        test {
            val copy = VaultPath.of("notes/plan.sync-conflict-20261205-101500-ABCDEF1.md")
            val vault = FakeVault().apply { files[note] = "a\n" }
            val session = VaultSession.load(vault, FakeServices(vault))
            session.scanOnce()
            vault.files[copy] = "a\nb\n"
            session.scanOnce()
            vault.failDeletes = true

            val result =
                session.apply(
                    session.findings.value
                        .single()
                        .id,
                    FixChoice.KeepOriginal,
                )

            assertEquals(copy, (result as ApplyResult.Written).leftBehind)
            assertEquals(
                FindingStatus.DISMISSED,
                session.findings.value
                    .single()
                    .status,
            )
        }

    @Test
    fun theCanaryIsWrittenOncePerInterval() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val session = VaultSession.load(vault, services)
            session.updateSettings { it.copy(canaryEnabled = true, canaryIntervalMillis = 10 * 60_000L) }

            session.scanOnce()
            session.scanOnce()
            session.scanOnce()

            assertEquals(1, vault.controlWrites.get())
            val written = vault.control[controlPath(".revenant/canary", "${FakeServices.OWN_DEVICE}.txt")]
            assertEquals(1, CanaryFormat.parse(assertNotNull(written))?.counter)
        }

    @Test
    fun nothingIsWrittenWhenTheCanaryIsOff() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val session = VaultSession.load(vault, FakeServices(vault))

            session.scanOnce()

            assertEquals(0, vault.controlWrites.get())
        }

    @Test
    fun anotherDevicesCounterGoingDownIsAFinding() =
        test {
            val other = "3f9a1c22b7e04d18"
            val path = controlPath(".revenant/canary", "$other.txt")
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val session = VaultSession.load(vault, services)
            session.updateSettings { it.copy(canaryEnabled = true) }
            vault.control[path] = CanaryFormat.format(CanaryRecord(other, "Phone", 10, 1))
            session.scanOnce()

            vault.control[path] = CanaryFormat.format(CanaryRecord(other, "Phone", 7, 1))
            session.scanOnce()

            val finding = session.findings.value.single()
            assertEquals(FindingKind.SYNC_ROLLBACK, finding.kind)
            assertEquals(Severity.MEDIUM, finding.severity)
            assertEquals(
                "Phone",
                session.devices.value
                    .first { it.deviceId == other }
                    .label,
            )
        }

    @Test
    fun aVisibleCanaryFolderIsNeverWatchedAsNotes() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val session = VaultSession.load(vault, FakeServices(vault))
            session.updateSettings {
                it.copy(
                    canaryEnabled = true,
                    canaryDirectory = AppSettings.VISIBLE_CANARY_DIRECTORY,
                )
            }
            vault.files[VaultPath.of("Revenant canary/notes.txt")] = "not a note\n"

            val report = session.scanOnce()

            assertEquals(listOf(note), report.baselined)
        }

    @Test
    fun newFindingsAreNotifiedOnceEvenAfterARestart() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val session = VaultSession.load(vault, services)
            session.scanOnce()
            vault.files[note] = "a\nb\nc\n"
            session.scanOnce()
            vault.files[note] = "a\n"
            session.scanOnce()
            assertEquals(1, services.notices.size)
            assertEquals("Lost text in plan.md", services.notices.single().title)

            val restarted = VaultSession.load(vault, services)
            restarted.scanOnce()

            assertEquals(1, services.notices.size)
        }

    @Test
    fun lowFindingsAreNotNotifiedByDefault() =
        test {
            val copy = VaultPath.of("notes/plan.sync-conflict-20261205-101500-ABCDEF1.md")
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val session = VaultSession.load(vault, services)
            session.scanOnce()
            vault.files[copy] = "a\n"
            session.scanOnce()

            assertEquals(
                Severity.LOW,
                session.findings.value
                    .single()
                    .severity,
            )
            assertTrue(services.notices.isEmpty())
        }

    @Test
    fun onlyChangedFilesAreSaved() =
        test {
            val other = VaultPath.of("notes/other.md")
            val vault = FakeVault().apply { files[note] = "a\n" }
            vault.files[other] = "b\n"
            val services = FakeServices(vault)
            val session = VaultSession.load(vault, services)
            session.scanOnce()
            services.storage.writes.clear()

            vault.files[note] = "a\nmore\n"
            session.scanOnce()

            val persistence = StorePersistence(services.storage, vault.id)
            assertEquals(listOf(persistence.fileKey(note), persistence.indexKey), services.storage.writes.toList())
        }

    private suspend fun coroutineScopeOf(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) =
        kotlinx.coroutines.coroutineScope { block() }
}
