package io.github.leoemaxie.revenant.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.presentation.VaultController
import io.github.leoemaxie.revenant.presentation.VaultSession
import io.github.leoemaxie.revenant.presentation.testing.FakeServices
import io.github.leoemaxie.revenant.presentation.testing.FakeVault
import io.github.leoemaxie.revenant.ui.components.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/**
 * Renders the real [App] with fake platform services and a fake vault that holds one finding of
 * each common kind, then clicks through it as a user would.
 */
@OptIn(ExperimentalTestApi::class)
class AppUiTest {
    private val plan = VaultPath.of("notes/plan.md")
    private val journal = VaultPath.of("notes/journal.md")
    private val gone = VaultPath.of("notes/gone.md")
    private val note = VaultPath.of("notes/note.md")
    private val copy = VaultPath.of("notes/note.sync-conflict-20261205-101500-ABCDEF1.md")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timeout = 10_000L

    @BeforeTest
    fun stillGhost() {
        Motion.enabled = false
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Motion.enabled = true
    }

    private class Prepared(
        val vault: FakeVault,
        val services: FakeServices,
        val controller: VaultController,
    )

    private fun prepare(): Prepared =
        runBlocking {
            val vault = FakeVault("ui")
            val services = FakeServices(vault)
            services.storage.saved["app:walkthrough"] = "done"
            val session = VaultSession.load(vault, services)
            session.updateSettings { it.copy(canaryAsked = true) }
            vault.files[plan] = "a\n"
            vault.files[journal] = "Monday\nTuesday\n"
            vault.files[gone] = "keep me please\n"
            vault.files[note] = "# Note\nshared\n"
            session.scanOnce()
            vault.files[plan] = "a\nb\nc\n"
            session.scanOnce()
            vault.files[plan] = "a\n"
            vault.files[journal] = ""
            vault.files.remove(gone)
            vault.files[copy] = "# Note\nshared\nfrom the phone\n"
            session.scanOnce()
            assertEquals(4, session.findings.value.size)
            Prepared(vault, services, VaultController(services, scope, pollIntervalMillis = 3_600_000) { session })
        }

    /**
     * Runs one UI test. The first test of a run loads the Skia renderer in a cold JVM, which took
     * over a minute on a busy machine, so the limit is longer than the default of one minute.
     */
    private fun uiTest(block: suspend ComposeUiTest.() -> Unit) =
        runComposeUiTest(ComposeUiTestConfig(testTimeout = 3.minutes), block)

    private fun ComposeUiTest.show(
        prepared: Prepared,
        width: Dp,
        // Shorter than the 768 point test window, so the viewport of a scroll container is on screen.
        height: Dp = 700.dp,
    ) {
        setContent {
            Box(Modifier.requiredSize(width, height)) {
                App(prepared.services, prepared.controller)
            }
        }
        waitUntil(
            timeoutMillis = timeout,
        ) { onAllNodesWithText("The note was emptied").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.open(title: String) {
        onAllNodesWithText(title).onFirst().performClick()
        waitForIdle()
    }

    @Test
    fun everyKindIsListedAndExplained() =
        uiTest {
            val prepared = prepare()
            show(prepared, 1200.dp)

            open("A stale version came back")
            onNodeWithText(
                "The new content is identical to a version from 1 saves ago.",
                substring = true,
            ).assertExists()
            onNodeWithText("Restore").assertIsEnabled()
            onNodeWithText("Merge both").assertIsEnabled()

            open("The note was emptied")
            onNodeWithText("The file no longer contains any text.", substring = true).assertExists()

            open("The note vanished")
            onNodeWithText("The file is no longer in the vault.", substring = true).assertExists()
            onNodeWithText("Merge both").assertIsNotEnabled()

            open("A sync conflict left a copy")
            // The list row and the detail both describe the kind, so more than one node matches.
            onAllNodesWithText(
                "Syncthing saved a second copy when two devices edited this note at once.",
                substring = true,
            ).onFirst().assertExists()
            onNodeWithText("Merge into original").assertExists()
            onNodeWithText("Keep original").assertExists()
            onNodeWithText("Keep copy").assertExists()
        }

    @Test
    fun restoreWritesToTheVault() =
        uiTest {
            val prepared = prepare()
            show(prepared, 1200.dp)

            open("A stale version came back")
            // The test window is 1024 by 768, so the button can lie below the visible area.
            onNodeWithText("Restore").performScrollTo().performClick()

            waitUntil(timeoutMillis = timeout) { prepared.vault.files[plan] == "a\nb\nc\n" }
            waitUntil(timeoutMillis = timeout) { onAllNodesWithText("Restored").fetchSemanticsNodes().isNotEmpty() }
        }

    @Test
    fun lostLinesHaveADescriptionAndMarks() =
        uiTest {
            val prepared = prepare()
            show(prepared, 1200.dp)

            open("A stale version came back")
            onNodeWithContentDescription("2 lost lines").assertExists()
            onAllNodesWithText("−").onFirst().assertExists()
        }

    @Test
    fun wideWindowsShowASidebar() =
        uiTest {
            show(prepare(), 1200.dp)
            onNodeWithContentDescription("Show keyboard shortcuts").assertExists()
            onNodeWithText("Select a haunting to see what was lost.").assertExists()
        }

    @Test
    fun mediumWindowsShowARailWithEveryDestination() =
        uiTest {
            show(prepare(), 700.dp)
            onNodeWithContentDescription("Show keyboard shortcuts").assertExists()
            listOf("My notes", "All notes", "Health", "Playground", "Settings").forEach { title ->
                onAllNodesWithText(title).onFirst().assertExists()
            }
        }

    @Test
    fun narrowWindowsGetABottomBarInsteadOfASidebar() =
        uiTest {
            show(prepare(), 420.dp)
            onNodeWithContentDescription("Show keyboard shortcuts").assertDoesNotExist()
            // The bottom bar uses short labels. The top bar names the current section in full.
            onAllNodesWithText("My notes").onFirst().assertExists()
            listOf("Home", "Notes", "Health", "Play", "Settings").forEach { title ->
                onAllNodesWithText(title).onFirst().assertExists()
            }
        }

    @Test
    fun narrowWindowsReplaceTheListWithTheDetail() =
        uiTest {
            show(prepare(), 420.dp)

            open("The note was emptied")
            // On a phone the top bar carries the back arrow, not a button in the page.
            onNodeWithText("Back to list").assertDoesNotExist()
            onNodeWithContentDescription("Back").assertExists().performClick()
            waitForIdle()
            onNodeWithContentDescription("Back").assertDoesNotExist()
        }

    @Test
    fun keyboardRestoreAsksFirst() =
        uiTest {
            val prepared = prepare()
            show(prepared, 1200.dp)

            onRoot().performKeyInput { pressKey(Key.J) }
            waitForIdle()
            onRoot().performKeyInput { pressKey(Key.R) }
            waitForIdle()
            onNodeWithText("Press Enter to confirm or Esc to cancel.", substring = true).assertExists()
            onRoot().performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            onNodeWithText("Press Enter to confirm or Esc to cancel.", substring = true).assertDoesNotExist()
        }

    @Test
    fun theHelpOverlayListsShortcuts() =
        uiTest {
            show(prepare(), 1000.dp, 700.dp)
            onNodeWithContentDescription("Show keyboard shortcuts").performClick()
            waitUntil(timeoutMillis = timeout) {
                onAllNodesWithText("Keyboard shortcuts").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("Close").performClick()
            waitUntil(timeoutMillis = timeout) {
                onAllNodesWithText("Keyboard shortcuts").fetchSemanticsNodes().isEmpty()
            }
        }
}
