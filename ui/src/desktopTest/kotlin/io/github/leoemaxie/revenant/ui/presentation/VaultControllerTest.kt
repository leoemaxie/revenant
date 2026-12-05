package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Drives the controller against an in memory vault with dispatchers. Lives in the desktop test
 * source set because it blocks with `runBlocking`, which only exists on the JVM.
 */
class VaultControllerTest {
    private val note = VaultPath.of("notes/plan.md")

    private class FakeVault : VaultAccess {
        val files = ConcurrentHashMap<VaultPath, String>()
        var failReads = false

        override val id = "fake"
        override val label = "Fake vault"

        override suspend fun readAll(policy: DetectionPolicy): List<ObservedFile> {
            check(!failReads) { "disk unplugged" }
            return files.map { (path, text) -> ObservedFile(path, text.encodeToByteArray(), 0) }
        }

        override suspend fun write(
            path: VaultPath,
            text: String,
        ) {
            files[path] = text
        }
    }

    private class FakeServices(
        private val vault: VaultAccess,
    ) : PlatformServices {
        val saved = ConcurrentHashMap<String, String>()
        private val clock = AtomicLong(1_000_000)

        override val platformName = "Test"
        override val supportsVaults = true
        override val storage =
            object : SnapshotStorage {
                override suspend fun load(key: String): String? = saved[key]

                override suspend fun save(
                    key: String,
                    snapshot: String,
                ) {
                    saved[key] = snapshot
                }
            }

        override suspend fun pickVault() = vault

        override suspend fun restoreVault() = vault

        override fun nowMillis() = clock.addAndGet(60_000)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun controller(services: PlatformServices) =
        VaultController(services, scope, pollIntervalMillis = 3_600_000).also { it.start() }

    private suspend fun VaultController.scanAndWait() {
        val before = state.value.lastScan?.atMillis
        scanNow()
        state.first { it.lastScan != null && it.lastScan.atMillis != before && !it.scanning }
    }

    @Test
    fun detectsAndRestoresAnOverwrite() =
        runBlocking {
            withTimeout(10_000) {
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
                controller.state.first { state -> state.findings.single().status == FindingStatus.RESTORED }
                assertEquals("a\nb\nc\n", vault.files[note])

                controller.scanAndWait()
                assertEquals(1, controller.state.value.findings.size)
                assertTrue(services.saved.keys.any { it.startsWith("store:") })
            }
        }

    @Test
    fun historySurvivesARestart() =
        runBlocking {
            withTimeout(10_000) {
                val vault = FakeVault().apply { files[note] = "a\n" }
                val services = FakeServices(vault)
                val first = controller(services)
                first.state.first { it.lastScan != null }
                vault.files[note] = "a\nb\n"
                first.scanAndWait()

                vault.files[note] = "a\n"
                val second = controller(services)
                second.state.first { it.lastScan != null }

                assertEquals(
                    FindingKind.RESURRECTED,
                    second.state.value.findings
                        .single()
                        .kind,
                )
            }
        }

    @Test
    fun readFailureBecomesAMessageNotACrash() =
        runBlocking {
            withTimeout(10_000) {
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
        }
}
