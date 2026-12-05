package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.text.splitLines
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.Badge
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.LineBlock
import io.github.leoemaxie.revenant.ui.components.Panel
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.presentation.Fix
import io.github.leoemaxie.revenant.ui.presentation.label
import io.github.leoemaxie.revenant.ui.presentation.lossSummary
import io.github.leoemaxie.revenant.ui.presentation.relativeTime
import io.github.leoemaxie.revenant.ui.presentation.resolutionLabel
import io.github.leoemaxie.revenant.ui.presentation.sortedForDisplay
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

/** Callbacks a finding detail needs. Shared by the vault and the playground. */
class FindingActions(
    val plan: suspend (findingId: String) -> RestorePlan?,
    val apply: (findingId: String, fix: Fix) -> Unit,
    val dismiss: (findingId: String) -> Unit,
)

/**
 * The list of findings, or a calm empty state when there are none. The list does not scroll by
 * itself; the screen that contains it decides how to scroll.
 */
@Composable
fun FindingList(
    findings: List<Finding>,
    selectedId: String?,
    nowMillis: Long,
    onSelect: (Finding) -> Unit,
    modifier: Modifier = Modifier,
    emptyMessage: String = "No hauntings. Every note is as you left it.",
) {
    if (findings.isEmpty()) {
        Column(
            modifier = modifier.fillMaxWidth().padding(Spacing.Xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.M),
        ) {
            Ghost(size = 80.dp)
            Txt(emptyMessage, Type.Body.copy(color = Palette.Faded, textAlign = TextAlign.Center))
        }
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        findings.sortedForDisplay().forEach { finding ->
            FindingRow(
                finding,
                selected = finding.id == selectedId,
                nowMillis = nowMillis,
                onClick = { onSelect(finding) },
            )
        }
    }
}

@Composable
private fun FindingRow(
    finding: Finding,
    selected: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val resolved = finding.status.resolutionLabel()
    val accent =
        when {
            selected -> Palette.Ectoplasm
            resolved != null -> Palette.Outline
            else -> Palette.severity(finding.severity).copy(alpha = ROW_ACCENT_ALPHA)
        }
    Panel(Modifier.fillMaxWidth(), accent = accent, onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalAlignment = Alignment.CenterVertically) {
            if (resolved == null) {
                Badge(finding.severity.label(), Palette.severity(finding.severity))
            } else {
                Badge(resolved, Palette.Faded)
            }
            Txt(finding.kind.title, Type.Label, maxLines = 1)
        }
        Txt(finding.path.value, Type.Code.copy(color = Palette.Faded), maxLines = 1)
        Txt("${finding.lossSummary()} · ${relativeTime(finding.detectedAtMillis, nowMillis)}", Type.Caption)
    }
}

/** Everything about one finding: the evidence, what was lost and how to get it back. */
@Composable
fun FindingDetail(
    finding: Finding,
    actions: FindingActions,
    nowMillis: Long,
    modifier: Modifier = Modifier,
) {
    var plan by remember(finding.id) { mutableStateOf<RestorePlan?>(null) }
    LaunchedEffect(finding.id, finding.status) { plan = actions.plan(finding.id) }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.L)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.M), verticalAlignment = Alignment.CenterVertically) {
            Ghost(size = 64.dp, haunted = finding.status == FindingStatus.OPEN)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                Txt(finding.kind.title, Type.Title)
                Txt(finding.path.value, Type.Code.copy(color = Palette.Faded))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
                    Badge("${finding.severity.label()} severity", Palette.severity(finding.severity))
                    finding.status.resolutionLabel()?.let { Badge(it, Palette.Ectoplasm) }
                }
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Txt("Evidence", Type.Heading)
            Txt("Detected ${relativeTime(finding.detectedAtMillis, nowMillis)}.", Type.Caption)
            finding.signals.forEach { Txt("• ${it.description}", Type.Body) }
        }

        Panel(Modifier.fillMaxWidth(), accent = Palette.Blood.copy(alpha = PANEL_ACCENT_ALPHA)) {
            Txt("What was lost (${finding.lostLines.size} lines)", Type.Heading)
            LineBlock(finding.lostLines, highlight = Palette.LostLine)
        }

        plan?.mergedText?.let { merged ->
            Panel(Modifier.fillMaxWidth(), accent = Palette.Ectoplasm.copy(alpha = PANEL_ACCENT_ALPHA)) {
                Txt("Merged result", Type.Heading)
                val note =
                    if (plan?.mergeConflicts == 0) {
                        "Both versions combine cleanly."
                    } else {
                        "${plan?.mergeConflicts} regions need your review. They are marked in the file."
                    }
                Txt(note, Type.Caption)
                LineBlock(splitLines(merged), highlight = Color.Transparent)
            }
        }

        if (finding.status == FindingStatus.OPEN) {
            Txt(
                "Restore puts back the version from before the overwrite. Merge keeps the changes from both " +
                    "versions. Choose \"It was me\" if you made this change on purpose.",
                Type.Caption,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
                ActionButton(
                    "Restore",
                    onClick = { actions.apply(finding.id, Fix.RESTORE) },
                    kind = ButtonKind.PRIMARY,
                    enabled = plan != null,
                )
                ActionButton(
                    "Merge both",
                    onClick = { actions.apply(finding.id, Fix.MERGE) },
                    enabled = plan?.mergedText != null,
                )
                ActionButton("It was me", onClick = { actions.dismiss(finding.id) }, kind = ButtonKind.QUIET)
            }
        }
    }
}

private const val ROW_ACCENT_ALPHA = 0.6f
private const val PANEL_ACCENT_ALPHA = 0.5f
