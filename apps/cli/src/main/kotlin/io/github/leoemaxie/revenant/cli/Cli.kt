package io.github.leoemaxie.revenant.cli

import io.github.leoemaxie.revenant.cli.tui.MordantTerminal
import io.github.leoemaxie.revenant.cli.tui.TuiApp
import io.github.leoemaxie.revenant.cli.tui.TuiTerminal
import io.github.leoemaxie.revenant.core.canary.CanaryFormat
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.engine.RevenantEngine
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.files.AtomicFileWriter
import io.github.leoemaxie.revenant.files.DeviceIdFile
import io.github.leoemaxie.revenant.files.FileTreeReader
import io.github.leoemaxie.revenant.files.InstanceLock
import io.github.leoemaxie.revenant.presentation.StorePersistence
import io.github.leoemaxie.revenant.presentation.VaultSession
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.isDirectory

/** Exit codes, documented in `apps/cli/README.md`. */
object ExitCode {
    const val CLEAN: Int = 0
    const val OPEN_FINDINGS: Int = 1
    const val USAGE: Int = 2
    const val IO: Int = 3
}

/** A usage mistake; the message is printed with the usage text. */
internal class UsageException(
    message: String,
) : Exception(message)

/** The parsed command line. */
internal class Arguments(
    val command: String,
    val positionals: List<String>,
    val flags: Set<String>,
    val options: Map<String, String>,
) {
    companion object {
        private val FLAGS = setOf("--json", "--all", "--merge", "--yes", "--canary")
        private val OPTIONS = setOf("--state", "--watch")

        fun parse(args: List<String>): Arguments {
            val command = args.firstOrNull() ?: throw UsageException("Name a command.")
            val positionals = ArrayList<String>()
            val flags = LinkedHashSet<String>()
            val options = LinkedHashMap<String, String>()
            var index = 1
            while (index < args.size) {
                val arg = args[index]
                when {
                    arg in FLAGS -> {
                        flags += arg
                    }

                    arg in OPTIONS -> {
                        options[arg] = args.getOrNull(index + 1) ?: throw UsageException("$arg needs a value.")
                        index++
                    }

                    arg.startsWith("--") -> {
                        throw UsageException("Unknown option $arg.")
                    }

                    else -> {
                        positionals += arg
                    }
                }
                index++
            }
            return Arguments(command, positionals, flags, options)
        }
    }
}

/**
 * The `revenant` command line tool. Streams, the clock and the home folder are passed in, so tests
 * can run every command end to end on temporary folders.
 *
 * @param input the terminal to ask for confirmation, or null when there is none.
 * @param color true to color the text output. `--json` is never colored.
 * @param terminalFactory opens the full screen terminal for `revenant tui`, or returns null when
 * there is no interactive terminal.
 */
internal class Cli(
    private val out: PrintStream,
    private val err: PrintStream,
    private val input: BufferedReader?,
    private val home: Path = Path(System.getProperty("user.home")),
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val color: Boolean = false,
    private val terminalFactory: () -> TuiTerminal? = { MordantTerminal.openOrNull() },
) {
    private val policy = DetectionPolicy()
    private val ansi = Ansi(color)

    /** Runs one command and returns its exit code. */
    fun run(args: List<String>): Int =
        try {
            if (args.firstOrNull() in setOf("--version", "version")) {
                out.println("revenant ${System.getProperty("revenant.version") ?: "dev"}")
                ExitCode.CLEAN
            } else if (args.isEmpty() || args.first() in setOf("--help", "-h", "help")) {
                out.print(USAGE)
                if (args.isEmpty()) ExitCode.USAGE else ExitCode.CLEAN
            } else {
                dispatch(Arguments.parse(args))
            }
        } catch (error: UsageException) {
            err.println(error.message)
            err.print(USAGE)
            ExitCode.USAGE
        } catch (error: IOException) {
            err.println("Could not read or write files: ${error.message}")
            ExitCode.IO
        }

    private fun dispatch(args: Arguments): Int {
        val folder = args.positionals.firstOrNull() ?: throw UsageException("Name the notes folder.")
        return when (args.command) {
            "scan" -> withVault(folder, args) { vault -> scan(vault, args) }
            "findings" -> withVault(folder, args) { vault -> findings(vault, args) }
            "show" -> withVault(folder, args) { vault -> show(vault, requireArg(args, 1, "finding id")) }
            "restore" -> withVault(folder, args) { vault -> restore(vault, requireArg(args, 1, "finding id"), args) }
            "history" -> withVault(folder, args) { vault -> history(vault, requireArg(args, 1, "note path"), args) }
            "tui" -> runTui(folder, args)
            else -> throw UsageException("Unknown command ${args.command}.")
        }
    }

    /**
     * Opens the full screen interface on the folder. It takes the same instance lock as the other
     * commands and shares their history, so a scan from the tool and a scan in the interface see
     * one store.
     */
    private fun runTui(
        folder: String,
        args: Arguments,
    ): Int {
        val root = Path(folder).toAbsolutePath().normalize()
        if (!root.isDirectory()) throw UsageException("$folder is not a folder.")
        val stateDir = args.options["--state"]?.let { Path(it) } ?: home.resolve(".revenant/cli")
        val lock = InstanceLock.tryAcquire(stateDir.resolve("instance.lock"))
        if (lock == null) {
            err.println("Another Revenant command is using $stateDir. Try again when it ends.")
            return ExitCode.IO
        }
        return lock.use {
            val terminal =
                terminalFactory()
                    ?: throw UsageException("revenant tui needs an interactive terminal. Use scan in scripts.")
            terminal.use {
                runBlocking {
                    val vault = FolderVault(root)
                    val session = VaultSession.load(vault, CliServices(stateDir, vault, clock))
                    TuiApp(session, terminal, Ansi(Ansi.wanted(true), emphasis = true), clock).run()
                }
            }
            ExitCode.CLEAN
        }
    }

    private fun requireArg(
        args: Arguments,
        index: Int,
        name: String,
    ): String = args.positionals.getOrNull(index) ?: throw UsageException("Name the $name.")

    /** One opened vault: its folder, its engine and where its history is saved. */
    private inner class Vault(
        val root: Path,
        val engine: RevenantEngine,
        private val persistence: StorePersistence,
        val stateDir: Path,
    ) {
        val reader = FileTreeReader(root)

        fun save() = runBlocking { persistence.save(engine.store) }

        fun open(): List<Finding> = engine.store.findings().filter { it.status == FindingStatus.OPEN }
    }

    private fun withVault(
        folder: String,
        args: Arguments,
        block: (Vault) -> Int,
    ): Int {
        val root = Path(folder).toAbsolutePath().normalize()
        if (!root.isDirectory()) throw UsageException("$folder is not a folder.")
        val stateDir = args.options["--state"]?.let { Path(it) } ?: home.resolve(".revenant/cli")
        val lock = InstanceLock.tryAcquire(stateDir.resolve("instance.lock"))
        if (lock == null) {
            err.println("Another Revenant command is using $stateDir. Try again when it ends.")
            return ExitCode.IO
        }
        return lock.use {
            val persistence = StorePersistence(DirectoryStorage(stateDir), FolderVault.vaultId(root))
            val loaded = runBlocking { persistence.load(policy.revisionsPerFile) }
            loaded.messages.forEach { err.println(it) }
            block(Vault(root, RevenantEngine(loaded.store, policy), persistence, stateDir))
        }
    }

    private fun scan(
        vault: Vault,
        args: Arguments,
    ): Int {
        val watchSeconds =
            args.options["--watch"]?.let {
                it.toLongOrNull()?.takeIf { seconds -> seconds > 0 }
                    ?: throw UsageException("--watch needs a number of seconds.")
            }
        var result: Int
        do {
            val tree = vault.reader.read(policy, full = true)
            val now = clock()
            val scanned = vault.engine.scan(tree.files, now)
            val canaryFindings = if ("--canary" in args.flags) checkCanaries(vault, now) else emptyList()
            val report = scanned.copy(newFindings = scanned.newFindings + canaryFindings)
            vault.save()
            val open = vault.open()
            if ("--json" in args.flags) {
                out.println(CliJson.scan(vault.root.toString(), report, open))
            } else {
                out.println(
                    "Checked ${report.tracked} notes. ${report.newFindings.size} new findings, ${open.size} open.",
                )
                report.renamed.forEach { (from, to) -> out.println("  renamed $from -> $to") }
                report.newFindings.forEach { out.println("  ${line(it)}") }
            }
            out.flush()
            result = if (open.isEmpty()) ExitCode.CLEAN else ExitCode.OPEN_FINDINGS
            if (watchSeconds != null) sleep(watchSeconds * MILLIS_PER_SECOND)
        } while (watchSeconds != null)
        return result
    }

    /**
     * Reads every device's canary in `.revenant/canary`, records rollbacks, and writes this tool's
     * own canary at most every ten minutes. The tool's device id lives in its state folder.
     */
    private fun checkCanaries(
        vault: Vault,
        now: Long,
    ): List<Finding> {
        val deviceId = DeviceIdFile.loadOrCreate(vault.stateDir.resolve("device-id"))
        val directory = VaultPath.of(CANARY_DIRECTORY)
        val report = vault.engine.observeCanaries(AtomicFileWriter.readDirectory(vault.root, directory), deviceId, now)
        report.malformed.forEach { err.println("Ignored a canary file that could not be read: $it") }
        vault.engine.nextOwnCanary(deviceId, CANARY_LABEL, now, CANARY_INTERVAL_MILLIS)?.let { text ->
            try {
                AtomicFileWriter.write(
                    vault.root,
                    VaultPath.of("$CANARY_DIRECTORY/${CanaryFormat.fileName(deviceId)}"),
                    text,
                )
            } catch (error: IOException) {
                vault.engine.ownCanaryNotWritten(deviceId)
                err.println("Could not write the canary file: ${error.message}")
            }
        }
        return report.findings
    }

    private fun findings(
        vault: Vault,
        args: Arguments,
    ): Int {
        val all = vault.engine.store.findings()
        val shown = if ("--all" in args.flags) all else all.filter { it.status == FindingStatus.OPEN }
        if ("--json" in args.flags) {
            out.println(CliJson.findings(vault.root.toString(), shown))
        } else if (shown.isEmpty()) {
            out.println(if ("--all" in args.flags) "No findings." else "No open findings.")
        } else {
            shown.forEach { out.println(line(it)) }
        }
        return if (vault.open().isEmpty()) ExitCode.CLEAN else ExitCode.OPEN_FINDINGS
    }

    private fun show(
        vault: Vault,
        findingId: String,
    ): Int {
        val finding = vault.engine.store.finding(findingId) ?: throw UsageException("No finding with id $findingId.")
        val plan = vault.engine.plan(findingId)
        out.println(
            "${finding.kind.title} (${finding.severity.name.lowercase()} severity, ${finding.status.name.lowercase()})",
        )
        out.println("Note: ${finding.path}")
        finding.relatedPath?.let { out.println("Related: $it") }
        finding.resolution?.let {
            out.println(
                "Resolved: ${it.reason.name.lowercase()}${it.note?.let { note ->
                    ", $note"
                }.orEmpty()}",
            )
        }
        out.println("Evidence:")
        finding.signals.forEach { out.println("  - ${it.description}") }
        if (finding.lostLines.isNotEmpty()) {
            out.println("Lost lines:")
            finding.lostLines.forEach { out.println("  - $it") }
        }
        if (plan != null && plan.options.isNotEmpty()) {
            out.println("Fixes: ${plan.options.joinToString(", ") { it.name.lowercase() }}")
            plan.mergedText?.let {
                val conflicts =
                    if (plan.mergeConflicts ==
                        0
                    ) {
                        "combines cleanly"
                    } else {
                        "has ${plan.mergeConflicts} regions to review"
                    }
                out.println("The merge $conflicts.")
            }
        }
        return ExitCode.CLEAN
    }

    private fun restore(
        vault: Vault,
        findingId: String,
        args: Arguments,
    ): Int {
        val finding = vault.engine.store.finding(findingId) ?: throw UsageException("No finding with id $findingId.")
        if (finding.status != FindingStatus.OPEN) throw UsageException("That finding is already resolved.")
        val merge = "--merge" in args.flags
        if (finding.kind == FindingKind.CONFLICT_COPY && !merge) {
            throw UsageException(
                "A conflict copy can only be merged here. Pass --merge, or use the app to keep one file.",
            )
        }
        val choice = if (merge) FixChoice.Merge else FixChoice.Restore
        val action =
            vault.engine.prepare(findingId, choice, clock())
                ?: throw UsageException("That fix does not apply to this finding.")
        out.println(
            if (merge) {
                "Merge both versions into ${finding.path}."
            } else {
                "Restore ${finding.path} to the version before the overwrite."
            },
        )
        action.writeText?.let {
            out.println(
                "It will hold ${it.lines().count { line ->
                    line.isNotBlank()
                }} non blank lines.",
            )
        }
        action.deletePath?.let { out.println("$it will be deleted.") }
        if ("--yes" !in args.flags) {
            val terminal =
                input ?: throw UsageException("Refusing to change files without a terminal. Pass --yes to confirm.")
            out.print("Go ahead? [y/N] ")
            out.flush()
            if (terminal.readLine()?.trim()?.lowercase() !in setOf("y", "yes")) {
                out.println("Nothing changed.")
                return if (vault.open().isEmpty()) ExitCode.CLEAN else ExitCode.OPEN_FINDINGS
            }
        }
        vault.engine.commit(action)
        vault.save()
        val path = action.writePath
        val text = action.writeText
        try {
            if (path != null && text != null) AtomicFileWriter.write(vault.root, path, text)
        } catch (error: IOException) {
            vault.engine.writeFailed(action)
            vault.save()
            err.println("Could not write $path: ${error.message}")
            return ExitCode.IO
        }
        action.deletePath?.let { delete ->
            try {
                AtomicFileWriter.delete(vault.root, delete)
            } catch (error: IOException) {
                vault.engine.deleteFailed(action)
                err.println("Could not delete $delete: ${error.message}. It is still there.")
            }
        }
        vault.save()
        out.println("Done.")
        return if (vault.open().isEmpty()) ExitCode.CLEAN else ExitCode.OPEN_FINDINGS
    }

    private fun history(
        vault: Vault,
        rawPath: String,
        args: Arguments,
    ): Int {
        val path =
            try {
                VaultPath.of(rawPath)
            } catch (error: IllegalArgumentException) {
                throw UsageException(error.message ?: "Bad note path.")
            }
        val entries = vault.engine.timeline(path)
        if ("--json" in args.flags) {
            out.println(CliJson.history(vault.root.toString(), path.value, entries))
        } else if (entries.isEmpty()) {
            out.println("No stored versions of $path.")
        } else {
            entries.forEach { entry ->
                val marker = if (entry.findingIds.isEmpty()) "" else "  finding raised"
                out.println("${entry.revision.id}  +${entry.addedLines} -${entry.removedLines}$marker")
            }
        }
        return ExitCode.CLEAN
    }

    private fun line(finding: Finding): String {
        val severity =
            finding.severity.name
                .lowercase()
                .padEnd(SEVERITY_WIDTH)
        return "${ansi.severity(finding.severity, severity)} ${finding.kind.title}: ${finding.path}  [${finding.id}]"
    }

    companion object {
        private const val MILLIS_PER_SECOND = 1_000L
        private const val CANARY_DIRECTORY = ".revenant/canary"
        private const val CANARY_LABEL = "Command line"
        private const val CANARY_INTERVAL_MILLIS = 10 * 60_000L
        private const val SEVERITY_WIDTH = 6

        /** The usage text. */
        val USAGE: String =
            """
            Usage:
              revenant scan <folder> [--state <dir>] [--json] [--watch <seconds>] [--canary]
              revenant findings <folder> [--state <dir>] [--all] [--json]
              revenant show <folder> <finding-id> [--state <dir>]
              revenant restore <folder> <finding-id> [--merge] [--state <dir>] [--yes]
              revenant history <folder> <path> [--state <dir>] [--json]
              revenant tui <folder> [--state <dir>]
              revenant --version

            Exit codes: 0 no open findings, 1 open findings exist, 2 usage error, 3 I/O error.
            History is kept in ~/.revenant/cli unless --state names another folder. Never point it at
            the desktop app's folder: two writers would corrupt the history.

            """.trimIndent()
    }
}
