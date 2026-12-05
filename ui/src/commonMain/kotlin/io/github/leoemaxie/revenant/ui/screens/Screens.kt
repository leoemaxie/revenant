package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.simulation.Scenario
import io.github.leoemaxie.revenant.core.text.splitLines
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.Divider
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.LineBlock
import io.github.leoemaxie.revenant.ui.components.NavItem
import io.github.leoemaxie.revenant.ui.components.Section
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.VerticalDivider
import io.github.leoemaxie.revenant.ui.presentation.PlaygroundController
import io.github.leoemaxie.revenant.ui.presentation.VaultController
import io.github.leoemaxie.revenant.ui.presentation.relativeTime
import io.github.leoemaxie.revenant.ui.theme.Palette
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
 * [listHeader] sits above the list and [detailExtras] above the detail, for screens that have
 * more to show than findings. [toolbar] holds the page's actions beside the title.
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
    toolbar: @Composable RowScope.() -> Unit = {},
    notice: @Composable () -> Unit = {},
    listHeader: @Composable () -> Unit = {},
    detailExtras: @Composable () -> Unit = {},
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val selected = findings.firstOrNull { it.id == selectedId }

    BoxWithConstraints(modifier) {
        val wide = maxWidth >= TwoPaneWidth
        Column(Modifier.fillMaxSize()) {
            if (wide || selected == null) {
                PageHeader(title, subtitle, compact = !wide, toolbar = toolbar)
                notice()
                Divider()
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
                            FindingList(findings, selectedId, nowMillis, { selectedId = it.id })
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
                                FindingDetail(selected, actions, nowMillis)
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
                    ActionButton("Back to list", onClick = { selectedId = null }, kind = ButtonKind.QUIET)
                    FindingDetail(selected, actions, nowMillis)
                }
            } else {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.L),
                    verticalArrangement = Arrangement.spacedBy(Spacing.L),
                ) {
                    listHeader()
                    FindingList(findings, selectedId, nowMillis, { selectedId = it.id }, emptyMessage = emptyMessage)
                    detailExtras()
                }
            }
        }
    }
}

/** The page title, a one line description, and the page's actions. */
@Composable
private fun PageHeader(
    title: String,
    subtitle: String,
    compact: Boolean,
    toolbar: @Composable RowScope.() -> Unit,
) {
    if (compact) {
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
private fun EmptyDetail(message: String) {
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
) {
    val state by controller.state.collectAsState()
    val actions = remember(controller) { FindingActions(controller::plan, controller::apply, controller::dismiss) }
    val label = state.vaultLabel
    val scan = state.lastScan

    val subtitle =
        when {
            !state.supportsVaults -> {
                "Browsers cannot watch a folder in the background. Try the Playground to see detection on " +
                    "simulated devices, or install the desktop app."
            }

            label == null -> {
                "Choose the folder your notes sync to. Revenant keeps local copies and warns you when a sync " +
                    "silently replaces newer text. Nothing leaves this device."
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
        toolbar = {
            if (state.supportsVaults) {
                if (label == null) {
                    ActionButton("Choose folder", onClick = controller::chooseVault, kind = ButtonKind.PRIMARY)
                } else {
                    ActionButton("Scan now", onClick = controller::scanNow)
                    ActionButton("Change folder", onClick = controller::chooseVault, kind = ButtonKind.QUIET)
                }
            }
        },
        notice = {
            state.message?.let { message ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = Spacing.M)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.Candle.copy(alpha = NOTICE_ALPHA))
                        .padding(start = Spacing.M),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    Txt(message, Type.Caption.copy(color = Palette.Candle), Modifier.weight(1f))
                    ActionButton("OK", onClick = controller::dismissMessage, kind = ButtonKind.QUIET)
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
                apply = controller::apply,
                dismiss = controller::dismiss,
            )
        }

    FindingsPane(
        title = "Playground",
        subtitle =
            "Replay overwrite stories on simulated devices. The sync service is simulated; the detection " +
                "is the same engine that watches real folders.",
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
