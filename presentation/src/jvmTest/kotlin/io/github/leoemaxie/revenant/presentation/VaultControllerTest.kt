package io.github.leoemaxie.revenant.presentation

import io.github.leoemaxie.revenant.core.engine.Fix
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.platform.PlatformServices
import io.github.leoemaxie.revenant.presentation.testing.FakeServices
import io.github.leoemaxie.revenant.presentation.testing.FakeVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Drives the controller against an in memory vault with dispatchers. Lives in the desktop test
 * source set because it blocks with `runBlocking`, which only exists on the JVM.
 */
class VaultControllerTest {
    private val note = VaultPath.of("notes/plan.md")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    /** A controller with its own session, loaded from storage, as after a restart. */
    private fun controller(services: PlatformServices) =
        VaultController(services, scope, pollIntervalMillis = 3_600_000) { VaultSession.load(it, services) }
            .also { it.start() }

    /** Waits for the first scan and for the findings of that scan to reach the controller state. */
    private suspend fun VaultController.firstScanDone() {
        state.first { it.lastScan != null && it.findings == session?.findings?.value }
    }

    private suspend fun VaultController.scanAndWait() {
        // Start from a settled state: no scan running, and the controller has caught up with the
        // session. A running scan makes scanNow a no-op, and a lagging lastScan would look like
        // the result of the scan started below.
        val before = state.first { !it.scanning && it.lastScan == session?.lastScan?.value }.lastScan?.atMillis
        scanNow()
        // The controller combines several session flows, so lastScan can arrive a moment before the
        // findings of the same scan. Wait until it has caught up with both.
        state.first {
            it.lastScan != null &&
                it.lastScan.atMillis != before &&
                !it.scanning &&
                it.findings == session?.findings?.value
        }
    }

    // The first test of a run starts a cold JVM, and Gradle runs other test tasks beside it, so a
    // short limit fails on a busy machine. A real hang still fails, only later.
    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(60_000) { block() } }

    @Test
    fun detectsAndRestoresAnOverwrite() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val controller = controller(services)
            controller.state.first { it.lastScan != null }

            vault.files[note] = "a\nb\nc\n"
            controller.scanAndWait()
            vault.files[note] = "a\n"
            controller.scanAndWait()

            val finding =
                controller.state.value.findings
                    .single()
            assertEquals(FindingKind.RESURRECTED, finding.kind)

            controller.apply(finding.id, Fix.RESTORE)
            controller.state.first { state -> state.findings.singleOrNull()?.status == FindingStatus.RESTORED }
            assertEquals("a\nb\nc\n", vault.files[note])

            controller.scanAndWait()
            assertEquals(1, controller.state.value.findings.size)
            assertTrue(
                services.storage.saved.keys
                    .any { it.startsWith("store:") },
            )
        }

    @Test
    fun historySurvivesARestart() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val first = controller(services)
            first.state.first { it.lastScan != null }
            vault.files[note] = "a\nb\n"
            first.scanAndWait()

            vault.files[note] = "a\n"
            val second = controller(services)
            second.firstScanDone()

            assertEquals(
                FindingKind.RESURRECTED,
                second.state.value.findings
                    .single()
                    .kind,
            )
        }

    @Test
    fun aRestoreIsNotReportedAfterARestart() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val first = controller(services)
            first.state.first { it.lastScan != null }
            vault.files[note] = "a\nb\nc\n"
            first.scanAndWait()
            vault.files[note] = "a\n"
            first.scanAndWait()
            val finding =
                first.state.value.findings
                    .single()
            // The app closes right after the restore is written, before the next scan.
            first.session!!.apply(finding.id, io.github.leoemaxie.revenant.core.engine.FixChoice.Restore)

            val second = controller(services)
            second.firstScanDone()

            assertEquals(1, second.state.value.findings.size)
            assertEquals(
                FindingStatus.RESTORED,
                second.state.value.findings
                    .single()
                    .status,
            )
        }

    @Test
    fun readFailureBecomesAMessageNotACrash() =
        test {
            val vault = FakeVault().apply { failReads = true }
            val controller = controller(FakeServices(vault))

            val message = controller.state.first { it.message != null }.message
            assertNotNull(message)
            assertTrue("disk unplugged" in message)
            assertTrue(
                controller.state.value.findings
                    .isEmpty(),
            )
        }

    @Test
    fun aFailedWriteReopensTheFindingWithAMessage() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val controller = controller(FakeServices(vault))
            controller.state.first { it.lastScan != null }
            vault.files[note] = "a\nb\nc\n"
            controller.scanAndWait()
            vault.files[note] = "a\n"
            controller.scanAndWait()
            vault.failWrites = true

            controller.apply(
                controller.state.value.findings
                    .single()
                    .id,
                Fix.RESTORE,
            )

            val message =
                controller.state
                    .first { it.message != null }
                    .message
                    .orEmpty()
            assertTrue("read only" in message, message)
            assertEquals(
                FindingStatus.OPEN,
                controller.state.value.findings
                    .single()
                    .status,
            )
        }

    @Test
    fun settingsReachThePolicyAndSurviveARestart() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val first = controller(services)
            first.state.first { it.lastScan != null }

            first.updatePolicy {
                it.copy(
                    revisionsPerFile = 50,
                    markdownSignals = false,
                    watchedExtensions = setOf("md"),
                )
            }
            first.updateSettings {
                it.copy(pollIntervalMillis = 10_000, notifyMinimumSeverity = Severity.HIGH, deviceLabel = "Desk")
            }
            first.state.first { it.policy.revisionsPerFile == 50 && it.settings.deviceLabel == "Desk" }

            val second = controller(services)
            val loaded = second.state.first { it.vaultLabel != null && it.policy.revisionsPerFile == 50 }
            assertFalse(loaded.policy.markdownSignals)
            assertEquals(setOf("md"), loaded.policy.watchedExtensions)
            assertEquals(10_000, loaded.settings.pollIntervalMillis)
            assertEquals(Severity.HIGH, loaded.settings.notifyMinimumSeverity)
        }

    @Test
    fun anInvalidPolicyBecomesAMessage() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val controller = controller(FakeServices(vault))
            controller.state.first { it.lastScan != null }

            controller.updatePolicy { it.copy(revisionsPerFile = 1) }

            assertNotNull(controller.state.first { it.message != null }.message)
            assertEquals(20, controller.state.value.policy.revisionsPerFile)
        }

    @Test
    fun dismissingWithAReasonCanBeUndone() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val controller = controller(FakeServices(vault))
            controller.state.first { it.lastScan != null }
            vault.files[note] = "a\nb\nc\n"
            controller.scanAndWait()
            vault.files[note] = "a\n"
            controller.scanAndWait()
            val finding =
                controller.state.value.findings
                    .single()

            controller.dismiss(finding.id, ResolutionReason.FALSE_ALARM)
            val dismissed =
                controller.state
                    .first { it.findings.singleOrNull()?.status == FindingStatus.DISMISSED }
                    .findings
                    .single()
            assertEquals(ResolutionReason.FALSE_ALARM, dismissed.resolution?.reason)

            controller.undo(finding.id)
            controller.state.first { it.findings.singleOrNull()?.status == FindingStatus.OPEN }
        }

    @Test
    fun stopWatchingAFileIgnoresItsLaterChanges() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val controller = controller(FakeServices(vault))
            controller.state.first { it.lastScan != null }
            vault.files[note] = "a\nb\nc\n"
            controller.scanAndWait()
            vault.files[note] = "a\n"
            controller.scanAndWait()

            controller.dismiss(
                controller.state.value.findings
                    .single()
                    .id,
                ResolutionReason.INTENTIONAL,
                stopWatching = true,
            )
            controller.state.first { note in it.policy.ignoredPaths }
            vault.files[note] = "a\nb\nc\nd\n"
            controller.scanAndWait()
            vault.files[note] = ""
            controller.scanAndWait()

            assertEquals(1, controller.state.value.findings.size)
        }

    @Test
    fun mergingAConflictCopyLeavesOneFileAndNoNewFinding() =
        test {
            val copy = VaultPath.of("notes/plan (conflicted copy 2026-12-05 101500).md")
            val vault = FakeVault().apply { files[note] = "a\nb\n" }
            val controller = controller(FakeServices(vault))
            controller.state.first { it.lastScan != null }
            vault.files[note] = "a\nb\nfrom laptop\n"
            vault.files[copy] = "a\nb\nfrom phone\n"
            controller.scanAndWait()
            val finding =
                controller.state.value.findings
                    .single()
            assertEquals(FindingKind.CONFLICT_COPY, finding.kind)

            controller.apply(finding.id, Fix.MERGE)
            controller.state.first { it.findings.singleOrNull()?.status == FindingStatus.MERGED }
            controller.scanAndWait()

            assertNull(vault.files[copy])
            assertTrue("from phone" in vault.files[note].orEmpty() && "from laptop" in vault.files[note].orEmpty())
            assertEquals(1, controller.state.value.findings.size)
        }

    @Test
    fun theCanaryQuestionIsAskedOnce() =
        test {
            val vault = FakeVault().apply { files[note] = "a\n" }
            val services = FakeServices(vault)
            val controller = controller(services)
            assertTrue(controller.state.first { it.vaultLabel != null }.canaryQuestionPending)

            controller.answerCanary(enable = true)
            controller.state.first { it.settings.canaryEnabled && !it.canaryQuestionPending }
            controller.state.first { vault.controlWrites.get() == 1 }

            assertFalse(
                controller(
                    services,
                ).state.first { it.vaultLabel != null && it.settings.canaryAsked }.canaryQuestionPending,
            )
        }
}
