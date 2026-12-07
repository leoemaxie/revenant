package io.github.leoemaxie.revenant.cli.tui

import com.github.ajalt.mordant.input.RawModeScope
import com.github.ajalt.mordant.input.enterRawModeOrNull
import com.github.ajalt.mordant.terminal.Terminal
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import kotlin.time.Duration.Companion.milliseconds

/**
 * The real terminal, through Mordant. This is the only file that uses Mordant, so a different
 * library or a platform quirk only touches this class.
 *
 * It switches to the alternate screen and hides the cursor, and puts both back on [close].
 */
internal class MordantTerminal private constructor(
    private val terminal: Terminal,
    private val raw: RawModeScope,
) : TuiTerminal {
    private val out = PrintStream(FileOutputStream(FileDescriptor.out), false, Charsets.UTF_8)

    override var width: Int = terminal.updateSize().width
        private set

    override var height: Int = terminal.updateSize().height
        private set

    init {
        write("$ESC[?1049h$ESC[?25l")
    }

    override fun readKey(timeoutMillis: Long): Key? {
        refreshSize()
        val started = System.nanoTime()
        return try {
            val event = raw.readKey(timeoutMillis.milliseconds)
            Key.fromName(event.key, event.ctrl)
        } catch (_: RuntimeException) {
            // Mordant throws when no key arrives in time. If it threw long before the timeout, the
            // input is closed, and waiting again would spin, so end the session.
            val waitedMillis = (System.nanoTime() - started) / NANOS_PER_MILLI
            if (waitedMillis < timeoutMillis / 2) Key.Interrupt else null
        }
    }

    override fun write(text: String) {
        out.print(text)
        out.flush()
    }

    override fun close() {
        write("$ESC[?25h$ESC[?1049l")
        raw.close()
    }

    private fun refreshSize() {
        val size = terminal.updateSize()
        width = size.width
        height = size.height
    }

    companion object {
        private const val ESC = "\u001B"
        private const val NANOS_PER_MILLI = 1_000_000L

        /** Opens the terminal, or returns null when input or output is not an interactive terminal. */
        fun openOrNull(): MordantTerminal? {
            val terminal = Terminal()
            val raw = terminal.enterRawModeOrNull() ?: return null
            return MordantTerminal(terminal, raw)
        }
    }
}
