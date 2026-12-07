package io.github.leoemaxie.revenant.cli.tui

import io.github.leoemaxie.revenant.cli.Ansi
import io.github.leoemaxie.revenant.core.engine.Fix
import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus

/**
 * One drawn screen.
 *
 * @property lines exactly as many lines as the terminal has rows, none wider than its columns.
 * @property maxScroll the largest useful scroll of the detail view, so the controller can clamp.
 * @property bodyRows how many rows the body has.
 */
internal class Frame(
    val lines: List<String>,
    val maxScroll: Int,
    val bodyRows: Int,
)

/**
 * Draws a [TuiState] as lines of text. It is a pure function, so tests compare its output with
 * styling off. Text that comes from notes is cleaned of control characters first, so a note cannot
 * move the cursor or change colors.
 */
internal object TuiScreen {
    private const val CHROME_ROWS = 4
    private const val MIN_WIDTH = 20
    private const val SEVERITY_WIDTH = 6
    private const val ELLIPSIS = "..."
    private const val TAB_WIDTH = 4

    /** Draws [state] for a terminal of [width] by [height]. */
    fun render(
        state: TuiState,
        width: Int,
        height: Int,
        ansi: Ansi,
    ): Frame {
        val columns = width.coerceAtLeast(MIN_WIDTH)
        val rows = height.coerceAtLeast(CHROME_ROWS + 1)
        val bodyRows = rows - CHROME_ROWS
        var maxScroll = 0
        val body: List<String> =
            when {
                state.helpShown -> {
                    helpLines(state, columns, ansi)
                }

                else -> {
                    when (val view = state.view) {
                        View.Findings -> {
                            findingRows(state, columns, bodyRows, ansi)
                        }

                        is View.Detail -> {
                            val all = detailLines(view, columns, ansi)
                            maxScroll = (all.size - bodyRows).coerceAtLeast(0)
                            all.drop(view.scroll.coerceIn(0, maxScroll)).take(bodyRows)
                        }

                        is View.Blocks -> {
                            blockRows(view, columns, bodyRows, ansi)
                        }

                        is View.Dismiss -> {
                            dismissLines(view, columns, ansi)
                        }
                    }
                }
            }
        val lines = ArrayList<String>(rows)
        lines += header(state, columns, ansi)
        lines += ansi.dim("-".repeat(columns))
        lines += body.take(bodyRows)
        while (lines.size < rows - 2) lines += ""
        lines += statusLine(state, columns, ansi)
        lines += hintLine(state, columns, ansi)
        return Frame(lines, maxScroll, bodyRows)
    }

    /** Removes control characters, so note text cannot carry terminal escape sequences. */
    fun clean(text: String): String =
        buildString(text.length) {
            for (char in text) {
                when {
                    char == '\t' -> append(" ".repeat(TAB_WIDTH))
                    char < ' ' || char == '\u007F' || char in '\u0080'..'\u009F' -> append(' ')
                    else -> append(char)
                }
            }
        }

    /** Cuts [text] to [width] characters, ending with an ellipsis when it was longer. */
    fun fit(
        text: String,
        width: Int,
    ): String =
        when {
            text.length <= width -> text
            width <= ELLIPSIS.length -> text.take(width)
            else -> text.take(width - ELLIPSIS.length) + ELLIPSIS
        }

    private fun header(
        state: TuiState,
        columns: Int,
        ansi: Ansi,
    ): String {
        val right = "${state.openCount} open" + (state.lastScan?.let { "  $it" } ?: "")
        val left = "Revenant  ${clean(state.vaultLabel)}"
        val room = columns - right.length - 2
        return if (room < MIN_WIDTH / 2) {
            ansi.bold(fit(left, columns))
        } else {
            ansi.bold(fit(left, room).padEnd(room)) + "  " + ansi.dim(right)
        }
    }

    private fun statusLine(
        state: TuiState,
        columns: Int,
        ansi: Ansi,
    ): String {
        val pending = (state.view as? View.Detail)?.pending
        return when {
            state.busy != null -> ansi.yellow(fit(state.busy, columns))
            pending != null -> ansi.yellow(fit(confirmText(pending), columns))
            state.message != null -> ansi.yellow(fit(clean(state.message), columns))
            state.problem != null -> ansi.red(fit(clean(state.problem), columns))
            else -> ""
        }
    }

    private fun confirmText(pending: Pending): String =
        "${clean(pending.summary)} Press y to confirm, any other key cancels."

    private fun hintLine(
        state: TuiState,
        columns: Int,
        ansi: Ansi,
    ): String {
        val hints =
            when {
                state.helpShown -> {
                    "Press any key to go back."
                }

                else -> {
                    when (val view = state.view) {
                        View.Findings -> {
                            val toggle = if (state.showAll) "open only" else "show all"
                            "Up/Down move  Enter open  r rescan  a $toggle  ? help  q quit"
                        }

                        is View.Detail -> {
                            detailHints(view)
                        }

                        is View.Blocks -> {
                            "Up/Down move  Space pick  a all  Enter continue  Esc back"
                        }

                        is View.Dismiss -> {
                            "i on purpose  f false alarm  a already fixed  Esc cancel"
                        }
                    }
                }
            }
        return ansi.dim(fit(hints, columns))
    }

    private fun detailHints(view: View.Detail): String {
        if (view.pending != null) return "y confirm  any other key cancels"
        val fixes = view.plan?.options.orEmpty()
        val parts = ArrayList<String>()
        parts += "Esc back"
        parts += "Up/Down scroll"
        if (Fix.RESTORE in fixes) parts += "r restore"
        if (Fix.MERGE in fixes) parts += "m merge"
        if (Fix.PARTIAL in fixes && view.plan?.hunks?.isNotEmpty() == true) parts += "b blocks"
        if (Fix.KEEP_ORIGINAL in fixes) parts += "o keep original"
        if (Fix.KEEP_COPY in fixes) parts += "c keep copy"
        if (view.finding.status == FindingStatus.OPEN) parts += "d dismiss"
        if (view.finding.resolution
                ?.reason
                ?.undoable == true
        ) {
            parts += "u reopen"
        }
        return parts.joinToString("  ")
    }

    private fun findingRows(
        state: TuiState,
        columns: Int,
        bodyRows: Int,
        ansi: Ansi,
    ): List<String> {
        if (state.findings.isEmpty()) {
            val text = if (state.showAll) "No findings." else "No open findings. Press r to scan again."
            return listOf(ansi.green(fit(text, columns)))
        }
        val start = (state.selected - bodyRows / 2).coerceIn(0, (state.findings.size - bodyRows).coerceAtLeast(0))
        return state.findings.drop(start).take(bodyRows).mapIndexed { offset, finding ->
            findingRow(finding, start + offset == state.selected, columns, ansi)
        }
    }

    private fun findingRow(
        finding: Finding,
        selected: Boolean,
        columns: Int,
        ansi: Ansi,
    ): String {
        val marker = if (selected) "> " else "  "
        val severity =
            finding.severity.name
                .lowercase()
                .padEnd(SEVERITY_WIDTH)
        val status = if (finding.status == FindingStatus.OPEN) "" else " [${finding.status.name.lowercase()}]"
        val text = "${finding.kind.title}: ${clean(finding.path.value)}$status"
        val room = columns - marker.length - severity.length - 1
        val tail = fit(text, room)
        return if (selected) {
            ansi.reverse((marker + severity + " " + tail).padEnd(columns))
        } else {
            marker + ansi.severity(finding.severity, severity) + " " + tail
        }
    }

    private fun detailLines(
        view: View.Detail,
        columns: Int,
        ansi: Ansi,
    ): List<String> {
        val finding = view.finding
        val lines = ArrayList<String>()
        lines += ansi.bold(fit(finding.kind.title, columns))
        lines += fit("Note: ${clean(finding.path.value)}", columns)
        finding.relatedPath?.let { lines += fit("Related: ${clean(it.value)}", columns) }
        val level = finding.severity.name.lowercase()
        val status = finding.status.name.lowercase()
        lines +=
            if ("Severity: $level   Status: $status".length <= columns) {
                "Severity: ${ansi.severity(finding.severity, level)}   Status: $status"
            } else {
                fit("Severity: $level   Status: $status", columns)
            }
        finding.resolution?.let { resolution ->
            val note = resolution.note?.let { ", ${clean(it)}" }.orEmpty()
            lines += fit("Resolved: ${resolution.reason.name.lowercase()}$note", columns)
        }
        lines += ""
        lines += ansi.bold(fit("Evidence", columns))
        finding.signals.forEach { lines += fit("  - ${clean(it.description)}", columns) }
        val plan = view.plan
        if (plan != null && plan.hunks.isNotEmpty()) {
            lines += ""
            lines += ansi.bold(fit("What a restore would change", columns))
            lines += ansi.dim(fit("  - removed from the note   + lost, brought back", columns))
            plan.hunks.forEach { hunk ->
                lines += ansi.dim(fit("  Block ${hunk.index + 1} of ${plan.hunks.size}", columns))
                hunk.currentLines.forEach { lines += ansi.red(fit("  - ${clean(it)}", columns)) }
                hunk.overwrittenLines.forEach { lines += ansi.green(fit("  + ${clean(it)}", columns)) }
            }
        } else if (finding.lostLines.isNotEmpty()) {
            lines += ""
            lines += ansi.bold(fit("Lost lines", columns))
            finding.lostLines.forEach { lines += ansi.green(fit("  + ${clean(it)}", columns)) }
        }
        if (plan != null) lines += mergeNote(plan, columns, ansi)
        return lines
    }

    private fun mergeNote(
        plan: RestorePlan,
        columns: Int,
        ansi: Ansi,
    ): List<String> {
        if (plan.mergedText == null) return emptyList()
        val how = if (plan.mergeConflicts == 0) "combines cleanly" else "has ${plan.mergeConflicts} regions to review"
        return listOf("", ansi.dim(fit("A merge of both versions $how.", columns)))
    }

    private fun blockRows(
        view: View.Blocks,
        columns: Int,
        bodyRows: Int,
        ansi: Ansi,
    ): List<String> {
        val lines = ArrayList<String>()
        val titleAt = ArrayList<Int>()
        lines += fit("Pick the blocks to bring back into ${clean(view.finding.path.value)}.", columns)
        view.plan.hunks.forEachIndexed { position, hunk ->
            titleAt += lines.size
            val box = if (hunk.index in view.picked) "[x]" else "[ ]"
            val title = "$box Block ${hunk.index + 1} of ${view.plan.hunks.size}"
            lines += if (position == view.cursor) ansi.reverse(fit(title, columns).padEnd(columns)) else title
            hunk.currentLines.forEach { lines += ansi.red(fit("    - ${clean(it)}", columns)) }
            hunk.overwrittenLines.forEach { lines += ansi.green(fit("    + ${clean(it)}", columns)) }
        }
        val first = (titleAt.getOrElse(view.cursor) { 0 } - 1).coerceIn(0, (lines.size - bodyRows).coerceAtLeast(0))
        return lines.drop(first).take(bodyRows)
    }

    private fun dismissLines(
        view: View.Dismiss,
        columns: Int,
        ansi: Ansi,
    ): List<String> =
        listOf(
            ansi.bold(fit("Dismiss: ${view.finding.kind.title}", columns)),
            fit("Note: ${clean(view.finding.path.value)}", columns),
            "",
            fit("Why is this not a problem?", columns),
            fit("  i  I made this change on purpose", columns),
            fit("  f  The finding was wrong", columns),
            fit("  a  I already fixed the note", columns),
            "",
            ansi.dim(fit("Nothing is written to your notes. You can reopen it later.", columns)),
        )

    private fun helpLines(
        state: TuiState,
        columns: Int,
        ansi: Ansi,
    ): List<String> =
        listOf(ansi.bold("Keys"), "") +
            HELP_KEYS.map { fit(it, columns) } +
            listOf("", ansi.dim(fit("Folder: ${clean(state.vaultLabel)}", columns)))

    private val HELP_KEYS =
        listOf(
            "  Up Down, j k    move or scroll",
            "  PageUp PageDown move by a screen",
            "  Enter, Right    open a finding",
            "  Esc, Left       go back; quit from the list",
            "  r               rescan the folder (list), restore (finding)",
            "  m               merge both versions",
            "  b               bring back only some blocks",
            "  o, c            keep the original, or the conflict copy",
            "  d               dismiss a finding without changing notes",
            "  u               reopen a dismissed finding",
            "  a               show every finding, or only open ones",
            "  y               confirm a fix",
            "  q, Ctrl+C       quit",
        )
}
