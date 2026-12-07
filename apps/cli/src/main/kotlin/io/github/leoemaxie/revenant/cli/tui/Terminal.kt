package io.github.leoemaxie.revenant.cli.tui

/** One key press, reduced to what the interface reacts to. */
internal sealed interface Key {
    /** A printable character. Shift is already applied, so `A` arrives as `A`. */
    data class Text(
        val char: Char,
    ) : Key

    data object Up : Key

    data object Down : Key

    data object Left : Key

    data object Right : Key

    data object PageUp : Key

    data object PageDown : Key

    data object Home : Key

    data object End : Key

    data object Enter : Key

    data object Escape : Key

    data object Backspace : Key

    data object Tab : Key

    /** Control and C. Raw mode turns off the usual interrupt, so the interface handles it. */
    data object Interrupt : Key

    /** A key the interface does not use. */
    data object Other : Key

    companion object {
        /**
         * Reads a key from a name in the browser `KeyboardEvent.key` format, which Mordant uses:
         * `ArrowUp`, `Enter`, `Escape`, `a`, `A` and so on.
         */
        fun fromName(
            name: String,
            ctrl: Boolean = false,
        ): Key =
            when {
                ctrl && name.equals("c", ignoreCase = true) -> Interrupt
                ctrl -> Other
                name == "ArrowUp" -> Up
                name == "ArrowDown" -> Down
                name == "ArrowLeft" -> Left
                name == "ArrowRight" -> Right
                name == "PageUp" -> PageUp
                name == "PageDown" -> PageDown
                name == "Home" -> Home
                name == "End" -> End
                name == "Enter" -> Enter
                name == "Escape" -> Escape
                name == "Backspace" -> Backspace
                name == "Tab" -> Tab
                name == " " || name.equals("space", ignoreCase = true) -> Text(' ')
                name.length == 1 -> Text(name[0])
                else -> Other
            }
    }
}

/** The screen and keyboard, so the interface can be driven by a fake in tests. */
internal interface TuiTerminal : AutoCloseable {
    /** Columns available. */
    val width: Int

    /** Rows available. */
    val height: Int

    /**
     * Waits up to [timeoutMillis] for a key. Returns null when none arrived, so the caller can
     * notice a resize, and [Key.Interrupt] when the input has ended.
     */
    fun readKey(timeoutMillis: Long): Key?

    /** Writes [text] as it is, escape codes included. */
    fun write(text: String)
}
