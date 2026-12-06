package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.simulation.Scenario
import io.github.leoemaxie.revenant.core.text.splitLines
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.LineBlock
import io.github.leoemaxie.revenant.ui.components.LineMark
import io.github.leoemaxie.revenant.ui.components.Panel
import io.github.leoemaxie.revenant.ui.components.Section
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.WrapRow
import io.github.leoemaxie.revenant.ui.presentation.PlaygroundController
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

private val WalkthroughWidth = 640.dp

private class Card(
    val title: String,
    val body: String,
)

private val INTRO =
    listOf(
        Card(
            "Sync can lose text without telling you",
            "When a device that was offline comes back, its older copy of a note can replace your newer one. " +
                "No error appears. You notice weeks later.",
        ),
        Card(
            "Revenant keeps a short history",
            "It watches the folder your notes sync to, keeps recent versions of each note on this device, and " +
                "flags any change that looks like lost work.",
        ),
        Card(
            "You decide what to bring back",
            "Each finding shows the lost lines and the evidence. Restore the old version, merge both, or bring " +
                "back only some blocks. Nothing leaves this device.",
        ),
    )

/**
 * Shown before the first folder is chosen: three short cards, then the stale tablet story played on
 * simulated devices, ending with a real finding and a restore. Skippable at every step.
 */
@Composable
fun Walkthrough(
    onChooseFolder: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var step by remember { mutableIntStateOf(0) }
    val playground = remember { PlaygroundController(Scenario.STALE_TABLET) }
    val demoState by playground.state.collectAsState()
    val demoStep = INTRO.size
    val lastStep = INTRO.size + 1

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.Xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = WalkthroughWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Ghost(
                size = 80.dp,
                haunted = step == demoStep && demoState.findings.any { it.status == FindingStatus.OPEN },
            )
            Txt("Step ${step + 1} of ${lastStep + 1}", Type.Caption)
            when {
                step < INTRO.size -> {
                    val card = INTRO[step]
                    Panel(Modifier.fillMaxWidth()) {
                        Txt(card.title, Type.Title)
                        Txt(card.body, Type.Body)
                    }
                    WrapRow {
                        ActionButton("Next", onClick = { step++ }, kind = ButtonKind.PRIMARY)
                        ActionButton("Skip", onClick = onSkip, kind = ButtonKind.QUIET)
                    }
                }

                step == demoStep -> {
                    Demo(playground)
                    WrapRow {
                        ActionButton("Next", onClick = { step++ }, kind = ButtonKind.PRIMARY)
                        ActionButton("Skip", onClick = onSkip, kind = ButtonKind.QUIET)
                    }
                }

                else -> {
                    Panel(Modifier.fillMaxWidth()) {
                        Txt("Choose your notes folder", Type.Title)
                        Txt(
                            "Pick the folder your sync tool keeps your notes in. Revenant reads it, " +
                                "keeps its history on this device, and writes only when you restore something.",
                            Type.Body,
                        )
                    }
                    WrapRow {
                        ActionButton("Choose your notes folder", onClick = onChooseFolder, kind = ButtonKind.PRIMARY)
                        ActionButton("Later", onClick = onSkip, kind = ButtonKind.QUIET)
                    }
                }
            }
        }
    }
}

/** The stale tablet story, one step at a time, ending with a finding and a restore. */
@Composable
private fun Demo(playground: PlaygroundController) {
    val state by playground.state.collectAsState()
    val finding = state.findings.firstOrNull()
    Panel(Modifier.fillMaxWidth()) {
        Txt(state.scenario.title, Type.Title)
        Txt(state.scenario.summary, Type.Body)
        state.narration.forEachIndexed { index, line -> Txt("${index + 1}. $line", Type.Caption) }
        val next = state.nextNarration
        if (next != null) {
            Txt("Next: $next", Type.Body.copy(color = Palette.Ectoplasm))
            ActionButton("Play step ${state.completedSteps + 1} of ${state.totalSteps}", onClick = playground::next)
        }
    }
    if (finding != null) {
        Section(finding.kind.title) {
            finding.signals.forEach { Txt("• ${it.description}", Type.Body) }
            LineBlock(finding.lostLines, highlight = Palette.LostLine, mark = LineMark.LOST)
            if (finding.status == FindingStatus.OPEN) {
                ActionButton(
                    "Restore",
                    onClick = { playground.apply(finding.id, FixChoice.Restore) },
                    kind = ButtonKind.PRIMARY,
                )
            } else {
                Txt("Restored. This is what the laptop holds now:", Type.Body)
                state.laptopFiles.values.firstOrNull()?.let { text ->
                    LineBlock(splitLines(text), highlight = Color.Transparent, maxLines = 12)
                }
            }
        }
    }
}
