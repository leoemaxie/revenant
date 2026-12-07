@file:OptIn(ExperimentalComposeUiApi::class)

package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.leoemaxie.revenant.core.engine.Fix
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.simulation.Scenario
import io.github.leoemaxie.revenant.core.text.splitLines
import io.github.leoemaxie.revenant.presentation.PlaygroundController
import io.github.leoemaxie.revenant.presentation.VaultController
import io.github.leoemaxie.revenant.presentation.relativeTime
import io.github.leoemaxie.revenant.presentation.sortedForDisplay
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.LineBlock
import io.github.leoemaxie.revenant.ui.components.NavItem
import io.github.leoemaxie.revenant.ui.components.Section
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.VerticalDivider
import io.github.leoemaxie.revenant.ui.components.WrapRow
import io.github.leoemaxie.revenant.ui.theme.LocalPhoneChrome
import io.github.leoemaxie.revenant.ui.theme.Metrics
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.RegisterPhoneBack
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

/** Width above which the list and the detail are shown side by side. */
private val TwoPaneWidth = 760.dp

/** Fixed width of the list pane, like the message list in a mail client. */
private val ListPaneWidth = 360.dp

/** Longest line length for the detail pane, so evidence and notes stay readable on wide windows. */
private val DetailMaxWidth = 880.dp

/**
 * A page with a header, a list of findings and a detail pane. Side by side on wide windows with
 * a divider between them; on narrow windows the detail replaces the list and offers a way back.
 *
 * Keyboard: `J` and `K` move through findings, `Enter` confirms, `R` restores and `M` merges after a
 * confirmation, `D` shows the dismiss reasons, and `Esc` goes back.
 *
 * [requestedId] opens a finding from outside, for example a notification; [onRequestHandled] is
 * called once it is shown.
 */
@Composable
fun FindingsPane(
    title: String,
    subtitle: String,
    findings: List<Finding>,
    actions: FindingActions,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    emptyMessage: String = "No hauntings. Every note is as you left it.",
    requestedId: String? = null,
    onRequestHandled: () -> Unit = {},
    toolbar: @Composable RowScope.() -> Unit = {},
    notice: @Composable () -> Unit = {},
    listHeader: @Composable () -> Unit = {},
    detailExtras: @Composable () -> Unit = {},
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Fix?>(null) }
    var dismissMenuOpen by remember { mutableStateOf(false) }
    val selected = findings.firstOrNull { it.id == selectedId }
    val ordered = findings.sortedForDisplay()
    val focus = remember { FocusRequester() }

    fun select(id: String?) {
        selectedId = id
        confirm = null
        dismissMenuOpen = false
    }

    fun move(step: Int) {
        if (ordered.isEmpty()) return
        val index = ordered.indexOfFirst { it.id == selectedId }
        val next = if (index < 0) 0 else (index + step).coerceIn(0, ordered.lastIndex)
        select(ordered[next].id)
    }

    fun confirmPending() {
        val fix = confirm ?: return
        val target = selected ?: return
        FixChoice.of(fix)?.let { actions.apply(target.id, it) }
        confirm = null
    }

    LaunchedEffect(requestedId) {
        if (requestedId != null && findings.any { it.id == requestedId }) {
            select(requestedId)
            onRequestHandled()
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BoxWithConstraints(
        modifier
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isMetaPressed ||
                    event.isAltPressed
                ) {
                    return@onKeyEvent false
                }
                val open = selected?.status == FindingStatus.OPEN
                when (event.key) {
                    Key.J, Key.DirectionDown -> {
                        move(1)
                    }

                    Key.K, Key.DirectionUp -> {
                        move(-1)
                    }

                    Key.Enter -> {
                        if (confirm != null) {
                            confirmPending()
                        } else if (selected == null) {
                            move(0)
                        }
                    }

                    Key.R -> {
                        if (open) confirm = Fix.RESTORE
                    }

                    Key.M -> {
                        if (open) confirm = Fix.MERGE
                    }

                    Key.D -> {
                        if (open) dismissMenuOpen = !dismissMenuOpen
                    }

                    Key.Escape -> {
                        when {
                            confirm != null -> confirm = null
                            dismissMenuOpen -> dismissMenuOpen = false
                            selectedId != null -> select(null)
                            else -> return@onKeyEvent false
                        }
                    }

                    else -> {
                        return@onKeyEvent false
                    }
                }
                true
            }.focusRequester(focus)
            .focusable(),
    ) {
        val wide = maxWidth >= TwoPaneWidth
        // The system back gesture closes the detail first, as it does in a phone's mail app.
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = !wide && selected != null,
            onBackCompleted = { select(null) },
        )
        RegisterPhoneBack(enabled = !wide && selected != null) { select(null) }
        val detail: @Composable (Finding) -> Unit = { finding ->
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.L)) {
                confirm?.let { fix ->
                    ConfirmBar(fix, finding.path, onConfirm = { confirmPending() }, onCancel = { confirm = null })
                }
                FindingDetail(
                    finding,
                    actions,
                    nowMillis,
                    allFindings = findings,
                    onOpenFinding = { select(it) },
                    dismissMenuOpen = dismissMenuOpen,
                    onDismissMenuChange = { dismissMenuOpen = it },
                )
            }
        }
        Column(Modifier.fillMaxSize()) {
            if (wide || selected == null) {
                PageHeader(title, subtitle, compact = !wide, toolbar = toolbar)
                notice()
            }
            if (wide) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        Modifier
                            .width(ListPaneWidth)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(top = Spacing.L, end = Spacing.L),
                        verticalArrangement = Arrangement.spacedBy(Spacing.L),
                    ) {
                        listHeader()
                        if (findings.isNotEmpty()) {
                            FindingList(findings, selectedId, nowMillis, { select(it.id) })
                        }
                    }
                    VerticalDivider()
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(top = Spacing.L, start = Spacing.Xl),
                        verticalArrangement = Arrangement.spacedBy(Spacing.Xl),
                    ) {
                        Column(
                            Modifier.widthIn(max = DetailMaxWidth),
                            verticalArrangement = Arrangement.spacedBy(Spacing.Xl),
                        ) {
                            detailExtras()
                            if (selected != null) {
                                detail(selected)
                            } else {
                                EmptyDetail(
                                    if (findings.isEmpty()) emptyMessage else "Select a haunting to see what was lost.",
                                )
                            }
                        }
                    }
                }
            } else if (selected != null) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.L),
                    verticalArrangement = Arrangement.spacedBy(Spacing.L),
                ) {
                    if (!LocalPhoneChrome.current) {
                        ActionButton("Back to list", onClick = { select(null) }, kind = ButtonKind.QUIET)
                    }
                    detail(selected)
                }
            } else {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.L),
                    verticalArrangement = Arrangement.spacedBy(Spacing.L),
                ) {
                    listHeader()
                    FindingList(findings, selectedId, nowMillis, { select(it.id) }, emptyMessage = emptyMessage)
                    detailExtras()
                }
            }
        }
    }
}

/** Asks before a keyboard shortcut writes to a note. */
@Composable
private fun ConfirmBar(
    fix: Fix,
    path: VaultPath,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val verb = if (fix == Fix.MERGE) "Merge both versions into" else "Restore"
    NoticeBar(
        "$verb $path? Press Enter to confirm or Esc to cancel.",
        Palette.Candle,
    ) {
        ActionButton("Confirm", onClick = onConfirm, kind = ButtonKind.PRIMARY)
        ActionButton("Cancel", onClick = onCancel, kind = ButtonKind.QUIET)
    }
}

/** A tinted strip with a sentence and some buttons, for messages and questions. */
@Composable
fun NoticeBar(
    text: String,
    tint: Color,
    modifier: Modifier = Modifier,
    buttons: @Composable () -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(Metrics.CardShape)
            .background(tint.copy(alpha = NOTICE_ALPHA))
            .padding(Spacing.M),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Txt(text, Type.Body.copy(color = Palette.Mist))
        WrapRow { buttons() }
    }
}

/** The page title, a one line description, and the page's actions. */
@Composable
fun PageHeader(
    title: String,
    subtitle: String,
    compact: Boolean,
    toolbar: @Composable RowScope.() -> Unit = {},
) {
    if (LocalPhoneChrome.current) {
        // The top app bar already names the page. Keep only the status line and any page action.
        Column(Modifier.fillMaxWidth().padding(top = Spacing.S, bottom = Spacing.M)) {
            if (subtitle.isNotEmpty()) Txt(subtitle, Type.Body.copy(color = Palette.Faded))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S), content = toolbar)
        }
    } else if (compact) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = Spacing.L),
            verticalArrangement = Arrangement.spacedBy(Spacing.M),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                Txt(title, Type.Title)
                Txt(subtitle, Type.Caption)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S), content = toolbar)
        }
    } else {
        Row(
            Modifier.fillMaxWidth().padding(vertical = Spacing.L),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.L),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                Txt(title, Type.Title)
                Txt(subtitle, Type.Caption)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S), content = toolbar)
        }
    }
}

/** The calm placeholder shown in the detail pane when nothing is selected. */
@Composable
fun EmptyDetail(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.Xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.L),
    ) {
        Ghost(size = EMPTY_GHOST_SIZE)
        Txt(message, Type.Body.copy(color = Palette.Faded, textAlign = TextAlign.Center))
    }
}

/** Watches a real folder on this device. */
@Composable
fun VaultScreen(
    controller: VaultController,
    nowMillis: () -> Long,
    modifier: Modifier = Modifier,
    onOpenTimeline: ((VaultPath) -> Unit)? = null,
) {
    val state by controller.state.collectAsState()
    val requested by controller.selection.collectAsState()
    val actions =
        remember(controller, onOpenTimeline) {
            FindingActions(
                plan = controller::plan,
                apply = { id, choice -> controller.apply(id, choice) },
                dismiss = { id, reason, stopWatching -> controller.dismiss(id, reason, stopWatching) },
                undo = controller::undo,
                suspects = controller::suspects,
                openTimeline = onOpenTimeline,
            )
        }
    val label = state.vaultLabel
    val scan = state.lastScan
    val phone = LocalPhoneChrome.current

    val subtitle =
        when {
            phone && state.supportsVaults -> {
                when {
                    label == null -> "Pick the folder your notes sync to."
                    state.paused -> "$label · paused"
                    state.scanning -> "$label · scanning…"
                    scan == null -> "$label · waiting for the first scan"
                    else -> "$label · checked ${relativeTime(scan.atMillis, nowMillis())} · ${state.openFindings} open"
                }
            }

            !state.supportsVaults -> {
                "Browsers cannot watch a folder in the background. Try the Playground to see detection on " +
                    "simulated devices, or install the desktop app."
            }

            label == null -> {
                "Choose the folder your notes sync to. Revenant keeps local copies and warns you when a sync " +
                    "silently replaces newer text. Nothing leaves this device."
            }

            state.paused -> {
                "Watching $label is paused."
            }

            state.scanning -> {
                "Watching $label. Scanning…"
            }

            scan == null -> {
                "Watching $label. Waiting for the first scan."
            }

            else -> {
                "Watching $label. ${scan.tracked} notes checked ${relativeTime(scan.atMillis, nowMillis())}, " +
                    "${state.openFindings} open hauntings."
            }
        }

    FindingsPane(
        title = "My notes",
        subtitle = subtitle,
        findings = state.findings,
        actions = actions,
        nowMillis = nowMillis(),
        modifier = modifier,
        requestedId = requested,
        onRequestHandled = { controller.openFinding(null) },
        toolbar = {
            if (state.supportsVaults) {
                if (label == null) {
                    ActionButton("Choose folder", onClick = controller::chooseVault, kind = ButtonKind.PRIMARY)
                } else if (!phone) {
                    ActionButton("Scan now", onClick = controller::scanNow)
                    ActionButton(
                        if (state.paused) "Resume" else "Pause",
                        onClick = { controller.setPaused(!state.paused) },
                        kind = ButtonKind.QUIET,
                    )
                }
            }
        },
        notice = {
            Column(Modifier.padding(bottom = Spacing.M), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                state.message?.let { message ->
                    NoticeBar(message, Palette.Candle) {
                        ActionButton("OK", onClick = controller::dismissMessage, kind = ButtonKind.QUIET)
                    }
                }
                if (state.canaryQuestionPending) {
                    NoticeBar(
                        "Add a small Revenant file to this folder? It shows if your sync tool serves old data. " +
                            "You can turn it off in Settings.",
                        Palette.Ectoplasm,
                    ) {
                        ActionButton("Turn on", onClick = { controller.answerCanary(true) }, kind = ButtonKind.PRIMARY)
                        ActionButton("Not now", onClick = { controller.answerCanary(false) }, kind = ButtonKind.QUIET)
                    }
                }
            }
        },
    )
}

/** Replays overwrite stories on simulated devices while the real engine watches the laptop. */
@Composable
fun PlaygroundScreen(
    controller: PlaygroundController,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsState()
    val actions =
        remember(controller) {
            FindingActions(
                plan = { id -> controller.plan(id) },
                apply = { id, choice -> controller.apply(id, choice) },
                dismiss = { id, reason, _ -> controller.dismiss(id, reason) },
                undo = controller::undo,
                canStopWatching = false,
            )
        }

    FindingsPane(
        title = "Playground",
        subtitle =
            if (LocalPhoneChrome.current) {
                "Replay sync mishaps on simulated devices."
            } else {
                "Replay overwrite stories on simulated devices. The sync service is simulated; the detection " +
                    "is the same engine that watches real folders."
            },
        findings = state.findings,
        actions = actions,
        nowMillis = state.nowMillis,
        modifier = modifier,
        emptyMessage = "No hauntings yet. Play the story forward.",
        listHeader = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.M)) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                    Scenario.entries.forEach { scenario ->
                        NavItem(
                            label = scenario.title,
                            selected = scenario == state.scenario,
                            onClick = { controller.select(scenario) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Txt(state.scenario.summary, Type.Body)
                state.narration.forEachIndexed { index, line -> Txt("${index + 1}. $line", Type.Caption) }
                val next = state.nextNarration
                if (next != null) {
                    Txt("Next: $next", Type.Body.copy(color = Palette.Ectoplasm))
                    ActionButton(
                        "Step ${state.completedSteps + 1} of ${state.totalSteps}",
                        onClick = controller::next,
                        kind = ButtonKind.PRIMARY,
                    )
                } else {
                    ActionButton("Replay", onClick = { controller.select(state.scenario) })
                }
            }
        },
        detailExtras = {
            state.laptopFiles.forEach { (path, text) ->
                Section("Laptop: $path") {
                    LineBlock(splitLines(text), highlight = Color.Transparent, maxLines = 12)
                }
            }
        },
    )
}

private val EMPTY_GHOST_SIZE = 96.dp
private const val NOTICE_ALPHA = 0.14f
