package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.LineBlock
import io.github.leoemaxie.revenant.ui.components.Panel
import io.github.leoemaxie.revenant.ui.components.Tabs
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.presentation.PlaygroundController
import io.github.leoemaxie.revenant.ui.presentation.VaultController
import io.github.leoemaxie.revenant.ui.presentation.relativeTime
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

/** Width above which the list and the detail are shown side by side. */
private val TwoPaneWidth = 840.dp

/**
 * A list of findings with a detail pane. Side by side on wide screens; on narrow screens the
 * detail replaces the list and offers a way back.
 */
@Composable
fun FindingsPane(
    findings: List<Finding>,
    actions: FindingActions,
    nowMillis: Long,
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    emptyMessage: String = "No hauntings. Every note is as you left it.",
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val selected = findings.firstOrNull { it.id == selectedId }

    BoxWithConstraints(modifier) {
        if (maxWidth >= TwoPaneWidth) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.Xl)) {
                Column(
                    Modifier.weight(LIST_WEIGHT).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.L),
                ) {
                    header()
                    if (findings.isNotEmpty()) {
                        FindingList(findings, selectedId, nowMillis, { selectedId = it.id })
                    }
                }
                Box(Modifier.weight(1f - LIST_WEIGHT).fillMaxHeight()) {
                    if (selected != null) {
                        FindingDetail(selected, actions, nowMillis)
                    } else {
                        EmptyDetail(
                            if (findings.isEmpty()) emptyMessage else "Select a haunting to see what was lost.",
                        )
                    }
                }
            }
        } else if (selected != null) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.L)) {
                ActionButton("Back", onClick = { selectedId = null }, kind = ButtonKind.QUIET)
                FindingDetail(selected, actions, nowMillis)
            }
        } else {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.L),
            ) {
                header()
                FindingList(findings, selectedId, nowMillis, { selectedId = it.id }, emptyMessage = emptyMessage)
            }
        }
    }
}

/** The calm placeholder shown in the detail pane when nothing is selected. */
@Composable
private fun EmptyDetail(message: String) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, Palette.Outline.copy(alpha = EMPTY_BORDER_ALPHA), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.Xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.L),
        ) {
            Ghost(size = EMPTY_GHOST_SIZE)
            Txt(message, Type.Body.copy(color = Palette.Faded, textAlign = TextAlign.Center))
        }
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

    FindingsPane(
        findings = state.findings,
        actions = actions,
        nowMillis = nowMillis(),
        modifier = modifier,
        header = {
            Panel(Modifier.fillMaxWidth()) {
                if (!state.supportsVaults) {
                    Txt("Watching folders needs the desktop or Android app", Type.Heading)
                    Txt(
                        "Browsers cannot watch a folder in the background. Try the Playground tab to see " +
                            "detection on simulated devices, or install the desktop app.",
                        Type.Caption,
                    )
                    return@Panel
                }
                val label = state.vaultLabel
                if (label == null) {
                    Txt("Choose the folder your notes sync to", Type.Heading)
                    Txt(
                        "Revenant keeps local copies of each note and warns you when a sync silently " +
                            "replaces newer text. Nothing leaves this device.",
                        Type.Caption,
                    )
                    ActionButton("Choose folder", onClick = controller::chooseVault, kind = ButtonKind.PRIMARY)
                } else {
                    Txt("Watching $label", Type.Heading)
                    val scan = state.lastScan
                    val status =
                        when {
                            state.scanning -> {
                                "Scanning…"
                            }

                            scan == null -> {
                                "Waiting for the first scan."
                            }

                            else -> {
                                "${scan.tracked} notes checked ${relativeTime(scan.atMillis, nowMillis())}, " +
                                    "${state.openFindings} open hauntings."
                            }
                        }
                    Txt(status, Type.Caption)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
                        ActionButton("Scan now", onClick = controller::scanNow)
                        ActionButton("Change folder", onClick = controller::chooseVault, kind = ButtonKind.QUIET)
                    }
                }
                state.message?.let { message ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                    ) {
                        Txt(message, Type.Caption.copy(color = Palette.Candle), Modifier.weight(1f))
                        ActionButton("OK", onClick = controller::dismissMessage, kind = ButtonKind.QUIET)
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
                apply = controller::apply,
                dismiss = controller::dismiss,
            )
        }

    FindingsPane(
        findings = state.findings,
        actions = actions,
        nowMillis = state.nowMillis,
        modifier = modifier,
        emptyMessage = "No hauntings yet. Play the story forward.",
        header = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.M)) {
                Tabs(
                    items = Scenario.entries,
                    selected = state.scenario,
                    label = { it.title },
                    onSelect = controller::select,
                )
                Panel(Modifier.fillMaxWidth()) {
                    Txt(state.scenario.summary, Type.Body)
                    Txt(
                        "The sync service is simulated. The detection is the same engine that watches real folders.",
                        Type.Caption,
                    )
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
                state.laptopFiles.forEach { (path, text) ->
                    Panel(Modifier.fillMaxWidth()) {
                        Txt("Laptop: $path", Type.Code.copy(color = Palette.Faded))
                        LineBlock(splitLines(text), highlight = Color.Transparent, maxLines = 12)
                    }
                }
            }
        },
    )
}

private const val LIST_WEIGHT = 0.4f
private const val EMPTY_BORDER_ALPHA = 0.6f
private val EMPTY_GHOST_SIZE = 96.dp
