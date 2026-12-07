package io.github.leoemaxie.revenant.cli.tui

import io.github.leoemaxie.revenant.core.engine.Fix
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.presentation.ApplyResult
import io.github.leoemaxie.revenant.presentation.VaultSession

/** A fix that waits for the user to confirm it. */
internal data class Pending(
    val choice: FixChoice,
    val summary: String,
)

/** What the screen shows. */
internal sealed interface View {
    /** The list of findings. */
    data object Findings : View

    /** One finding, with its evidence and the fixes that apply. [scroll] is the first visible line. */
    data class Detail(
        val finding: Finding,
        val plan: RestorePlan?,
        val scroll: Int = 0,
        val pending: Pending? = null,
    ) : View

    /** Choosing which lost blocks to bring back. */
    data class Blocks(
        val finding: Finding,
        val plan: RestorePlan,
        val cursor: Int = 0,
        val picked: Set<Int> = emptySet(),
    ) : View

    /** Choosing why a finding is dismissed. */
    data class Dismiss(
        val finding: Finding,
        val plan: RestorePlan?,
    ) : View
}

/**
 * Everything the screen needs.
 *
 * @property findings the rows of the list, already filtered.
 * @property selected the highlighted row.
 * @property message a one line result of the last action, cleared by the next key.
 * @property busy a sentence while a scan or fix runs, or null.
 */
internal data class TuiState(
    val vaultLabel: String,
    val view: View = View.Findings,
    val findings: List<Finding> = emptyList(),
    val openCount: Int = 0,
    val showAll: Boolean = false,
    val selected: Int = 0,
    val helpShown: Boolean = false,
    val message: String? = null,
    val busy: String? = null,
    val lastScan: String? = null,
    val problem: String? = null,
)

/**
 * Turns key presses into actions on a [VaultSession]. It holds no screen code, so tests drive it
 * with keys and read [state]. Every write goes through [VaultSession.apply], which registers the
 * expected change first (AGENTS.md rule 6).
 */
internal class TuiController(
    private val session: VaultSession,
    private val nowMillis: () -> Long,
) {
    /** The current state. Replaced after every key. */
    var state: TuiState = TuiState(vaultLabel = session.access.label)
        private set

    /** Called when the state changes in the middle of a slow action, so the screen can show it. */
    var redraw: () -> Unit = {}

    /** Lines of a finding detail that scroll; the screen reports its own page size. */
    var pageSize: Int = DEFAULT_PAGE
        private set

    /** Stops the detail view scrolling past its last line, once the screen knows how long it is. */
    fun clampScroll(max: Int) {
        val view = state.view
        if (view is View.Detail && view.scroll > max) state = state.copy(view = view.copy(scroll = max))
    }

    /** Tells the controller how many body rows fit, so paging keys move by a screenful. */
    fun resize(bodyRows: Int) {
        pageSize = bodyRows.coerceAtLeast(1)
    }

    /** Reads the vault, records what changed and refreshes the list. */
    suspend fun scan() {
        state = state.copy(busy = "Scanning...", message = null)
        redraw()
        val failure =
            try {
                session.scanOnce()
                null
            } catch (
                @Suppress("TooGenericExceptionCaught") error: Exception,
            ) {
                error.message ?: error::class.simpleName ?: "unknown error"
            }
        val summary = session.lastScan.value
        state =
            refreshed(state).copy(
                busy = null,
                lastScan = summary?.let { "${it.tracked} notes checked" },
                message = failure?.let { "Scan failed: $it" },
            )
    }

    /** Handles one key. Returns false when the user asked to quit. */
    suspend fun handle(key: Key): Boolean {
        if (key == Key.Interrupt) return false
        if (state.message != null) state = state.copy(message = null)
        if (state.helpShown) {
            state = state.copy(helpShown = false)
            return true
        }
        if (key == Key.Text('?')) {
            state = state.copy(helpShown = true)
            return true
        }
        return when (val view = state.view) {
            View.Findings -> onFindings(key)
            is View.Detail -> onDetail(view, key)
            is View.Blocks -> onBlocks(view, key)
            is View.Dismiss -> onDismiss(view, key)
        }
    }

    private suspend fun onFindings(key: Key): Boolean {
        when {
            key == Key.Text('q') || key == Key.Escape -> {
                return false
            }

            key == Key.Down || key == Key.Text('j') -> {
                move(1)
            }

            key == Key.Up || key == Key.Text('k') -> {
                move(-1)
            }

            key == Key.PageDown -> {
                move(pageSize)
            }

            key == Key.PageUp -> {
                move(-pageSize)
            }

            key == Key.Home -> {
                move(-state.findings.size)
            }

            key == Key.End -> {
                move(state.findings.size)
            }

            key == Key.Text('r') -> {
                scan()
            }

            key == Key.Text('a') -> {
                state = refreshed(state.copy(showAll = !state.showAll, selected = 0))
            }

            key == Key.Enter || key == Key.Right || key == Key.Text('l') -> {
                state.findings.getOrNull(state.selected)?.let { open(it) }
            }
        }
        return true
    }

    private suspend fun open(finding: Finding) {
        val plan = if (finding.status == FindingStatus.OPEN) session.plan(finding.id) else null
        state = state.copy(view = View.Detail(finding, plan))
    }

    private suspend fun onDetail(
        view: View.Detail,
        key: Key,
    ): Boolean {
        val pending = view.pending
        if (pending != null) {
            if (key == Key.Text('y')) {
                apply(view.finding, pending.choice)
            } else {
                state = state.copy(view = view.copy(pending = null), message = "Nothing changed.")
            }
            return true
        }
        val plan = view.plan
        val fixes = plan?.options.orEmpty()
        when {
            key == Key.Escape || key == Key.Left || key == Key.Text('q') || key == Key.Text('h') -> {
                state = refreshed(state.copy(view = View.Findings))
            }

            key == Key.Down || key == Key.Text('j') -> {
                state = state.copy(view = view.copy(scroll = view.scroll + 1))
            }

            key == Key.Up || key == Key.Text('k') -> {
                state = state.copy(view = view.copy(scroll = (view.scroll - 1).coerceAtLeast(0)))
            }

            key == Key.PageDown -> {
                state = state.copy(view = view.copy(scroll = view.scroll + pageSize))
            }

            key == Key.PageUp -> {
                state = state.copy(view = view.copy(scroll = (view.scroll - pageSize).coerceAtLeast(0)))
            }

            key == Key.Text('r') && Fix.RESTORE in fixes -> {
                ask(view, FixChoice.Restore, "Restore ${view.finding.path} to the version before the overwrite.")
            }

            key == Key.Text('m') && Fix.MERGE in fixes -> {
                ask(view, FixChoice.Merge, mergeSummary(view))
            }

            key == Key.Text('o') && Fix.KEEP_ORIGINAL in fixes -> {
                ask(view, FixChoice.KeepOriginal, "Keep ${view.finding.path} and delete the conflict copy.")
            }

            key == Key.Text('c') && Fix.KEEP_COPY in fixes -> {
                ask(view, FixChoice.KeepCopy, "Replace the original with the conflict copy, then delete the copy.")
            }

            key == Key.Text('b') && Fix.PARTIAL in fixes && plan != null && plan.hunks.isNotEmpty() -> {
                state = state.copy(view = View.Blocks(view.finding, plan))
            }

            key == Key.Text('d') && view.finding.status == FindingStatus.OPEN -> {
                state = state.copy(view = View.Dismiss(view.finding, view.plan))
            }

            key == Key.Text('u') && view.finding.resolution
                ?.reason
                ?.undoable == true -> {
                reopen(view.finding)
            }
        }
        return true
    }

    private fun mergeSummary(view: View.Detail): String {
        val conflicts = view.plan?.mergeConflicts ?: 0
        val how = if (conflicts == 0) "combines cleanly" else "has $conflicts regions to review"
        return "Merge both versions into ${view.finding.path}. The merge $how."
    }

    private fun ask(
        view: View.Detail,
        choice: FixChoice,
        summary: String,
    ) {
        state = state.copy(view = view.copy(pending = Pending(choice, summary)))
    }

    private suspend fun onBlocks(
        view: View.Blocks,
        key: Key,
    ): Boolean {
        val count = view.plan.hunks.size
        when {
            key == Key.Escape || key == Key.Left || key == Key.Text('q') -> {
                state = state.copy(view = View.Detail(view.finding, view.plan))
            }

            key == Key.Down || key == Key.Text('j') -> {
                state = state.copy(view = view.copy(cursor = (view.cursor + 1).coerceAtMost(count - 1)))
            }

            key == Key.Up || key == Key.Text('k') -> {
                state = state.copy(view = view.copy(cursor = (view.cursor - 1).coerceAtLeast(0)))
            }

            key == Key.Text(' ') -> {
                val index = view.plan.hunks[view.cursor].index
                val picked = if (index in view.picked) view.picked - index else view.picked + index
                state = state.copy(view = view.copy(picked = picked))
            }

            key == Key.Text('a') -> {
                val all =
                    view.plan.hunks
                        .map { it.index }
                        .toSet()
                state = state.copy(view = view.copy(picked = if (view.picked == all) emptySet() else all))
            }

            key == Key.Enter -> {
                if (view.picked.isEmpty()) {
                    state = state.copy(message = "Pick at least one block with the space bar.")
                } else {
                    val summary = "Bring back ${view.picked.size} of $count blocks into ${view.finding.path}."
                    state =
                        state.copy(
                            view =
                                View.Detail(
                                    view.finding,
                                    view.plan,
                                    pending = Pending(FixChoice.Partial(view.picked), summary),
                                ),
                        )
                }
            }
        }
        return true
    }

    private suspend fun onDismiss(
        view: View.Dismiss,
        key: Key,
    ): Boolean {
        val reason =
            when (key) {
                Key.Text('i') -> ResolutionReason.INTENTIONAL
                Key.Text('f') -> ResolutionReason.FALSE_ALARM
                Key.Text('a') -> ResolutionReason.ALREADY_FIXED
                else -> null
            }
        if (reason != null) {
            val result = session.dismiss(view.finding.id, Resolution(reason, null, nowMillis()))
            state =
                refreshed(state.copy(view = View.Findings)).copy(
                    message = if (result == null) "That finding is gone." else "Dismissed.",
                )
        } else if (key == Key.Escape || key == Key.Left || key == Key.Text('q')) {
            state = state.copy(view = View.Detail(view.finding, view.plan))
        }
        return true
    }

    private suspend fun apply(
        finding: Finding,
        choice: FixChoice,
    ) {
        state = state.copy(busy = "Writing...")
        redraw()
        val message =
            when (val result = session.apply(finding.id, choice)) {
                is ApplyResult.Written -> {
                    val left = result.leftBehind?.let { " $it could not be deleted and is still there." }.orEmpty()
                    "Done: ${result.path} ${result.status.name.lowercase()}.$left"
                }

                is ApplyResult.Failed -> {
                    result.message
                }

                ApplyResult.NothingToDo -> {
                    "That fix does not apply any more."
                }
            }
        state = refreshed(state.copy(view = View.Findings)).copy(busy = null, message = message)
    }

    private suspend fun reopen(finding: Finding) {
        val reopened = session.reopen(finding.id)
        state =
            if (reopened == null) {
                state.copy(message = "That finding cannot be reopened.")
            } else {
                refreshed(state.copy(view = View.Findings)).copy(message = "Reopened.")
            }
    }

    private fun move(by: Int) {
        val last = (state.findings.size - 1).coerceAtLeast(0)
        state = state.copy(selected = (state.selected + by).coerceIn(0, last))
    }

    /** Rebuilds the list from the session, keeping the highlighted row in range. */
    private fun refreshed(from: TuiState): TuiState {
        val all = session.findings.value
        val shown = if (from.showAll) all else all.filter { it.status == FindingStatus.OPEN }
        return from.copy(
            findings = shown,
            openCount = all.count { it.status == FindingStatus.OPEN },
            selected = from.selected.coerceIn(0, (shown.size - 1).coerceAtLeast(0)),
            problem = session.problem.value,
        )
    }

    private companion object {
        const val DEFAULT_PAGE = 10
    }
}
