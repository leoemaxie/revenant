package io.github.leoemaxie.revenant.cli

import io.github.leoemaxie.revenant.core.model.Severity

/**
 * ANSI styling for terminal output. With [color] false every function returns its text unchanged,
 * which is what pipes, files, `NO_COLOR` and `--json` get. [emphasis] is separate because bold and
 * reverse video are not colors: the full screen interface keeps them even under `NO_COLOR`.
 */
internal class Ansi(
    private val color: Boolean,
    private val emphasis: Boolean = color,
) {
    /** Text in the severity's color. High is red, medium yellow, low blue. */
    fun severity(
        severity: Severity,
        text: String,
    ): String =
        when (severity) {
            Severity.HIGH -> red(text)
            Severity.MEDIUM -> yellow(text)
            Severity.LOW -> blue(text)
        }

    /** Red text. */
    fun red(text: String): String = paint(text, RED, color)

    /** Green text. */
    fun green(text: String): String = paint(text, GREEN, color)

    /** Yellow text. */
    fun yellow(text: String): String = paint(text, YELLOW, color)

    /** Blue text. */
    fun blue(text: String): String = paint(text, BLUE, color)

    /** Dimmed text, for hints and secondary detail. */
    fun dim(text: String): String = paint(text, DIM, emphasis)

    /** Bold text. */
    fun bold(text: String): String = paint(text, BOLD, emphasis)

    /** Reverse video, used to mark the selected row. */
    fun reverse(text: String): String = paint(text, REVERSE, emphasis)

    private fun paint(
        text: String,
        code: String,
        on: Boolean,
    ): String = if (on && text.isNotEmpty()) "$ESC[${code}m$text$ESC[0m" else text

    companion object {
        private const val ESC = "\u001B"
        private const val BOLD = "1"
        private const val DIM = "2"
        private const val REVERSE = "7"
        private const val RED = "31"
        private const val GREEN = "32"
        private const val YELLOW = "33"
        private const val BLUE = "34"

        /** No styling at all. */
        val PLAIN: Ansi = Ansi(color = false, emphasis = false)

        /**
         * True when colored output is welcome: a terminal is attached, `NO_COLOR` is unset or empty
         * and `TERM` is not `dumb`. See https://no-color.org.
         */
        fun wanted(
            attachedToTerminal: Boolean,
            environment: Map<String, String> = System.getenv(),
        ): Boolean =
            attachedToTerminal &&
                environment["NO_COLOR"].isNullOrEmpty() &&
                environment["TERM"] != "dumb"
    }
}
