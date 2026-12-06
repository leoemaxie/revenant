package io.github.leoemaxie.revenant.cli

import kotlin.system.exitProcess

/** Entry point of the `revenant` command. Asks for confirmation only when a terminal is attached. */
fun main(args: Array<String>) {
    val terminal = System.console()?.reader()?.buffered()
    exitProcess(Cli(System.out, System.err, terminal).run(args.toList()))
}
