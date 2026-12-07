package io.github.leoemaxie.revenant.cli.tui

import io.github.leoemaxie.revenant.cli.Ansi
import io.github.leoemaxie.revenant.presentation.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The full screen interface: draws a frame, waits for a key, hands it to [TuiController], draws
 * again. While the list is showing it rescans the folder every [autoScanMillis], so a sync tool's
 * change shows up without a key press.
 */
internal class TuiApp(
    session: VaultSession,
    private val terminal: TuiTerminal,
    private val ansi: Ansi,
    nowMillis: () -> Long,
    private val autoScanMillis: Long = AUTO_SCAN_MILLIS,
    private val monotonicMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
) {
    private val controller = TuiController(session, nowMillis)
    private var drawnSize: Pair<Int, Int>? = null

    /** Runs until the user quits or the input ends. */
    suspend fun run() {
        controller.redraw = ::draw
        draw()
        controller.scan()
        var lastScanAt = monotonicMillis()
        draw()
        while (true) {
            val key = withContext(Dispatchers.IO) { terminal.readKey(POLL_MILLIS) }
            if (key == null) {
                val idleOnList = controller.state.view == View.Findings && !controller.state.helpShown
                if (idleOnList && monotonicMillis() - lastScanAt >= autoScanMillis) {
                    controller.scan()
                    lastScanAt = monotonicMillis()
                    draw()
                } else if (drawnSize != terminal.width to terminal.height) {
                    draw()
                }
                continue
            }
            if (!controller.handle(key)) break
            if (key == Key.Text('r') && controller.state.view == View.Findings) lastScanAt = monotonicMillis()
            draw()
        }
    }

    private fun draw() {
        val width = terminal.width
        val height = terminal.height
        val frame = TuiScreen.render(controller.state, width, height, ansi)
        controller.resize(frame.bodyRows)
        controller.clampScroll(frame.maxScroll)
        drawnSize = width to height
        terminal.write(paint(frame.lines))
    }

    private fun paint(lines: List<String>): String = "$ESC[H" + lines.joinToString("\r\n") { "$it$ESC[K" } + "$ESC[J"

    private companion object {
        const val ESC = "\u001B"
        const val POLL_MILLIS = 500L
        const val AUTO_SCAN_MILLIS = 30_000L
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
