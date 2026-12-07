package io.github.leoemaxie.revenant.cli

import java.io.Console
import kotlin.system.exitProcess

/**
 * Entry point of the `revenant` command. Asks for confirmation only when a terminal is attached,
 * and colors text output only then too, unless `NO_COLOR` is set.
 */
fun main(args: Array<String>) {
    val console = System.console()
    val terminal = console?.reader()?.buffered()
    val color = Ansi.wanted(attachedToTerminal = console != null && isTerminal(console))
    exitProcess(Cli(System.out, System.err, terminal, color = color).run(args.toList()))
}

/**
 * From JDK 22 `System.console()` is not null even when output is redirected, and `isTerminal`
 * tells the two apart. On older JDKs the method is absent, and a non null console means a terminal.
 */
private fun isTerminal(console: Console): Boolean =
    runCatching { Console::class.java.getMethod("isTerminal").invoke(console) as Boolean }.getOrDefault(true)
