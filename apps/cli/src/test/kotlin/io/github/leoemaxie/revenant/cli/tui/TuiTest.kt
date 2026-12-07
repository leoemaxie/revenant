package io.github.leoemaxie.revenant.cli.tui

import io.github.leoemaxie.revenant.cli.Ansi
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.presentation.VaultSession
import io.github.leoemaxie.revenant.presentation.testing.FakeServices
import io.github.leoemaxie.revenant.presentation.testing.FakeVault
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TuiTest {
    private val note = VaultPath.of("notes/plan.md")
    private val newest = "h\nA\nm\nB\nt\n"

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(10_000) { block() } }

    /** A vault where the note went newest, older, so one finding is open. */
    private class Setup(
        val vault: FakeVault,
        val controller: TuiController,
    )

    private suspend fun setup(): Setup {
        val vault = FakeVault()
        val services = FakeServices(vault)
        val session = VaultSession.load(vault, services)
        vault.files[note] = "h\na\nm\nb\nt\n"
        session.scanOnce()
        vault.files[note] = newest
        session.scanOnce()
        vault.files[note] = "h\na\nm\nb\nt\n"
        val controller = TuiController(session, services::nowMillis)
        controller.scan()
        return Setup(vault, controller)
    }

    private suspend fun TuiController.press(vararg keys: Key) = keys.forEach { handle(it) }

    @Test
    fun theListShowsTheOpenFinding() =
        test {
            val controller = setup().controller
            assertEquals(1, controller.state.findings.size)
            assertEquals(1, controller.state.openCount)
            val screen = TuiScreen.render(controller.state, 80, 20, Ansi.PLAIN).lines.joinToString("\n")
            assertTrue("A stale version came back" in screen, screen)
            assertTrue("notes/plan.md" in screen, screen)
        }

    @Test
    fun aFixWritesNothingUntilTheUserConfirms() =
        test {
            val s = setup()
            s.controller.press(Key.Enter, Key.Text('r'))
            val detail = s.controller.state.view as View.Detail
            assertNotNull(detail.pending)
            s.controller.press(Key.Text('n'))

            assertNull((s.controller.state.view as View.Detail).pending)
            assertEquals("Nothing changed.", s.controller.state.message)
            assertFalse(s.vault.events.any { it.startsWith("write") })
        }

    @Test
    fun confirmingARestoreWritesTheLostVersionAndResolvesTheFinding() =
        test {
            val s = setup()
            s.controller.press(Key.Enter, Key.Text('r'), Key.Text('y'))

            assertEquals(newest, s.vault.files[note])
            assertEquals(View.Findings, s.controller.state.view)
            assertEquals(0, s.controller.state.openCount)
            assertTrue(
                s.controller.state.message
                    .orEmpty()
                    .startsWith("Done"),
                s.controller.state.message,
            )
        }

    @Test
    fun dismissingChangesNoNotes() =
        test {
            val s = setup()
            s.controller.press(Key.Enter, Key.Text('d'), Key.Text('f'))

            assertFalse(s.vault.events.any { it.startsWith("write") })
            assertEquals(0, s.controller.state.openCount)
            s.controller.press(Key.Text('a'))
            val shown =
                s.controller.state.findings
                    .single()
            assertEquals(FindingStatus.DISMISSED, shown.status)
        }

    @Test
    fun aDismissalCanBeUndone() =
        test {
            val s = setup()
            s.controller.press(Key.Enter, Key.Text('d'), Key.Text('i'), Key.Text('a'), Key.Enter, Key.Text('u'))

            assertEquals(1, s.controller.state.openCount)
        }

    @Test
    fun escapeGoesBackAndQuitsFromTheList() =
        test {
            val s = setup()
            s.controller.press(Key.Enter)
            assertTrue(s.controller.state.view is View.Detail)
            assertTrue(s.controller.handle(Key.Escape))
            assertEquals(View.Findings, s.controller.state.view)
            assertFalse(s.controller.handle(Key.Text('q')))
            assertFalse(s.controller.handle(Key.Interrupt))
        }

    @Test
    fun theSelectionStaysInsideTheList() =
        test {
            val s = setup()
            s.controller.press(Key.Down, Key.Down, Key.PageDown, Key.End)
            assertEquals(0, s.controller.state.selected)
            s.controller.press(Key.Up, Key.PageUp, Key.Home)
            assertEquals(0, s.controller.state.selected)
        }

    @Test
    fun helpOpensAndAnyKeyClosesIt() =
        test {
            val s = setup()
            s.controller.press(Key.Text('?'))
            assertTrue(s.controller.state.helpShown)
            s.controller.press(Key.Text('x'))
            assertFalse(s.controller.state.helpShown)
        }

    @Test
    fun everyFrameFitsTheTerminal() =
        test {
            val s = setup()
            s.controller.press(Key.Enter)
            for ((width, height) in listOf(20 to 5, 40 to 12, 80 to 24, 200 to 50)) {
                for (state in listOf(s.controller.state, s.controller.state.copy(view = View.Findings))) {
                    val frame = TuiScreen.render(state, width, height, Ansi.PLAIN)
                    assertEquals(height.coerceAtLeast(5), frame.lines.size)
                    frame.lines.forEach { line ->
                        assertTrue(line.length <= width.coerceAtLeast(20), "'$line' is wider than $width")
                    }
                }
            }
        }

    @Test
    fun noteTextCannotCarryEscapeSequences() {
        val cleaned = TuiScreen.clean("a\u001B[31mred\u001B[0m\tb\u0007")
        assertFalse(cleaned.any { it < ' ' })
        assertEquals("a [31mred [0m    b ", cleaned)
    }

    @Test
    fun longTextEndsWithAnEllipsis() {
        assertEquals("abcdefg...", TuiScreen.fit("abcdefghijklmnop", 10))
        assertEquals("short", TuiScreen.fit("short", 10))
        assertEquals("ab", TuiScreen.fit("abcdef", 2))
    }

    @Test
    fun keyNamesFollowTheBrowserFormat() {
        assertEquals(Key.Up, Key.fromName("ArrowUp"))
        assertEquals(Key.Enter, Key.fromName("Enter"))
        assertEquals(Key.Escape, Key.fromName("Escape"))
        assertEquals(Key.Text('A'), Key.fromName("A"))
        assertEquals(Key.Text(' '), Key.fromName(" "))
        assertEquals(Key.Text(' '), Key.fromName("space"))
        assertEquals(Key.Interrupt, Key.fromName("c", ctrl = true))
        assertEquals(Key.Other, Key.fromName("F5"))
    }

    @Test
    fun colorFollowsTheTerminalAndNoColor() {
        assertTrue(Ansi.wanted(true, mapOf("TERM" to "xterm")))
        assertFalse(Ansi.wanted(false, emptyMap()))
        assertFalse(Ansi.wanted(true, mapOf("NO_COLOR" to "1")))
        assertFalse(Ansi.wanted(true, mapOf("TERM" to "dumb")))
        assertTrue(Ansi.wanted(true, mapOf("NO_COLOR" to "")))
        assertEquals("x", Ansi.PLAIN.red("x"))
        assertEquals("\u001B[31mx\u001B[0m", Ansi(color = true).red("x"))
    }
}
