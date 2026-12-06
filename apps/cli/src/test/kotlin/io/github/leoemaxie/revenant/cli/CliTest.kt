package io.github.leoemaxie.revenant.cli

import io.github.leoemaxie.revenant.files.InstanceLock
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CliTest {
    private val folder: Path = Files.createTempDirectory("revenant-cli-vault")
    private val state: Path = Files.createTempDirectory("revenant-cli-state")
    private var now = 1_000_000L

    @AfterTest
    fun cleanUp() {
        folder.toFile().deleteRecursively()
        state.toFile().deleteRecursively()
    }

    private class Run(
        val code: Int,
        val out: String,
        val err: String,
    )

    private fun cli(
        vararg args: String,
        input: String? = null,
    ): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val reader = input?.let { BufferedReader(StringReader(it)) }
        val code =
            Cli(
                PrintStream(
                    out,
                    true,
                    Charsets.UTF_8,
                ),
                PrintStream(err, true, Charsets.UTF_8),
                reader,
                home = state,
                clock = {
                    now +=
                        60_000
                    ; now
                },
            ).run(args.toList() + listOf("--state", state.toString()))
        return Run(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }

    private fun write(
        name: String,
        text: String,
        modified: Long,
    ) {
        val file = folder.resolve(name)
        file.writeText(text)
        Files.setLastModifiedTime(file, FileTime.fromMillis(modified))
    }

    private fun findingId(json: String): String =
        Regex("\"newFindings\":\\[\\{\"id\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(json)!!.groupValues[1]

    @Test
    fun scanFindRestoreAndScanAgain() {
        write("plan.md", "# Plan\nintro\n", 1_000_000_000_000)
        assertEquals(ExitCode.CLEAN, cli("scan", folder.toString()).code)
        write("plan.md", "# Plan\nintro\ndemo\nquestions\n", 1_000_000_600_000)
        assertEquals(ExitCode.CLEAN, cli("scan", folder.toString()).code)

        write("plan.md", "# Plan\nintro\n", 1_000_000_000_000)
        val scan = cli("scan", folder.toString(), "--json")

        assertEquals(ExitCode.OPEN_FINDINGS, scan.code)
        assertTrue("\"schemaVersion\":1" in scan.out, scan.out)
        assertTrue("\"kind\":\"RESURRECTED\"" in scan.out, scan.out)
        assertTrue("\"lostLines\":[\"demo\",\"questions\"]" in scan.out, scan.out)
        val id = findingId(scan.out)

        val listed = cli("findings", folder.toString(), "--json")
        assertEquals(ExitCode.OPEN_FINDINGS, listed.code)
        assertTrue(id in listed.out)

        val shown = cli("show", folder.toString(), id)
        assertEquals(ExitCode.CLEAN, shown.code)
        assertTrue("A stale version came back" in shown.out, shown.out)

        val restored = cli("restore", folder.toString(), id, "--yes")
        assertEquals(ExitCode.CLEAN, restored.code, restored.err)
        assertEquals("# Plan\nintro\ndemo\nquestions\n", folder.resolve("plan.md").readText())

        assertEquals(ExitCode.CLEAN, cli("scan", folder.toString()).code)
        assertEquals(ExitCode.CLEAN, cli("findings", folder.toString()).code)
        assertTrue("RESTORED" in cli("findings", folder.toString(), "--all", "--json").out)
    }

    @Test
    fun restoreAsksAtATerminalAndRefusesWithoutOne() {
        write("plan.md", "a\n", 1)
        cli("scan", folder.toString())
        write("plan.md", "", 2)
        val id = findingId(cli("scan", folder.toString(), "--json").out)

        val refused = cli("restore", folder.toString(), id)
        assertEquals(ExitCode.USAGE, refused.code)
        assertTrue("without a terminal" in refused.err)

        val declined = cli("restore", folder.toString(), id, input = "n\n")
        assertTrue("Nothing changed." in declined.out)
        assertEquals("", folder.resolve("plan.md").readText())

        val accepted = cli("restore", folder.toString(), id, input = "y\n")
        assertEquals(ExitCode.CLEAN, accepted.code)
        assertEquals("a\n", folder.resolve("plan.md").readText())
    }

    @Test
    fun mergesAConflictCopy() {
        write("note.md", "# Note\nshared\n", 1)
        cli("scan", folder.toString())
        write("note.md", "# Note\nshared\nlaptop\n", 2)
        write("note.sync-conflict-20261205-101500-ABCDEF1.md", "# Note\nshared\nphone\n", 2)
        val id = findingId(cli("scan", folder.toString(), "--json").out)

        assertEquals(ExitCode.USAGE, cli("restore", folder.toString(), id, "--yes").code)
        assertEquals(ExitCode.CLEAN, cli("restore", folder.toString(), id, "--merge", "--yes").code)

        assertFalse(folder.resolve("note.sync-conflict-20261205-101500-ABCDEF1.md").exists())
        assertTrue("phone" in folder.resolve("note.md").readText())
        assertEquals(ExitCode.CLEAN, cli("scan", folder.toString()).code)
    }

    @Test
    fun aCanaryGoingBackIsReportedWithTheCanaryFlag() {
        val other = "3f9a1c22b7e04d18"
        val canaries = folder.resolve(".revenant/canary").also { Files.createDirectories(it) }

        fun canary(counter: Long) =
            canaries
                .resolve("$other.txt")
                .writeText("revenant-canary 1\ndevice: $other\nlabel: Phone\ncounter: $counter\nwritten: 1\n")
        write("plan.md", "a\n", 1)
        canary(5)
        assertEquals(ExitCode.CLEAN, cli("scan", folder.toString(), "--canary").code)
        assertTrue(Files.list(canaries).use { it.count() } == 2L)

        canary(3)
        val scan = cli("scan", folder.toString(), "--canary", "--json")

        assertEquals(ExitCode.OPEN_FINDINGS, scan.code)
        assertTrue("\"kind\":\"SYNC_ROLLBACK\"" in scan.out, scan.out)
    }

    @Test
    fun historyListsVersions() {
        write("plan.md", "a\n", 1)
        cli("scan", folder.toString())
        write("plan.md", "a\nb\n", 2)
        cli("scan", folder.toString())

        val history = cli("history", folder.toString(), "plan.md", "--json")

        assertEquals(ExitCode.CLEAN, history.code)
        assertEquals(2, Regex("\"addedLines\"").findAll(history.out).count())
    }

    @Test
    fun usageErrorsExitWithTwo() {
        assertEquals(ExitCode.USAGE, cli().code)
        assertEquals(ExitCode.USAGE, cli("scan").code)
        assertEquals(ExitCode.USAGE, cli("scan", folder.resolve("missing").toString()).code)
        assertEquals(ExitCode.USAGE, cli("frobnicate", folder.toString()).code)
        assertEquals(ExitCode.USAGE, cli("scan", folder.toString(), "--bogus").code)
        assertEquals(ExitCode.USAGE, cli("show", folder.toString(), "no-such-id").code)
    }

    @Test
    fun aSecondCommandOnTheSameStateIsRefused() {
        val lock = InstanceLock.tryAcquire(state.resolve("instance.lock"))!!
        try {
            assertEquals(ExitCode.IO, cli("scan", folder.toString()).code)
        } finally {
            lock.close()
        }
    }

    @Test
    fun jsonEscapesAwkwardText() {
        assertEquals(
            "{\"a\":\"quote \\\" slash \\\\ line\\nend \\u0001\",\"b\":null,\"c\":[1,true]}",
            Json.render(
                Json.obj(
                    "a" to Json.str("quote \" slash \\ line\nend \u0001"),
                    "b" to Json.Null,
                    "c" to Json.Arr(listOf(Json.num(1), Json.Bool(true))),
                ),
            ),
        )
    }
}
