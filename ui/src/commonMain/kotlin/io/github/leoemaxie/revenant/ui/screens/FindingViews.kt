package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.engine.Fix
import io.github.leoemaxie.revenant.core.engine.FixChoice
import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.text.splitLines
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.Badge
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.CheckRow
import io.github.leoemaxie.revenant.ui.components.DiffBlock
import io.github.leoemaxie.revenant.ui.components.DiffLine
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.LineBlock
import io.github.leoemaxie.revenant.ui.components.LineMark
import io.github.leoemaxie.revenant.ui.components.ListRow
import io.github.leoemaxie.revenant.ui.components.Section
import io.github.leoemaxie.revenant.ui.components.Tabs
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.WrapRow
import io.github.leoemaxie.revenant.ui.presentation.canUndo
import io.github.leoemaxie.revenant.ui.presentation.label
import io.github.leoemaxie.revenant.ui.presentation.lossSummary
import io.github.leoemaxie.revenant.ui.presentation.relativeTime
import io.github.leoemaxie.revenant.ui.presentation.resolutionLabel
import io.github.leoemaxie.revenant.ui.presentation.sortedForDisplay
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

/**
 * Callbacks a finding detail needs. Shared by the vault and the playground.
 *
 * @property openTimeline opens the timeline of a note, or null where there is none.
 * @property canStopWatching whether "Stop watching this file" is offered.
 */
class FindingActions(
    val plan: suspend (findingId: String) -> RestorePlan?,
    val apply: (findingId: String, choice: FixChoice) -> Unit,
    val dismiss: (findingId: String, reason: ResolutionReason, stopWatching: Boolean) -> Unit,
    val undo: (findingId: String) -> Unit,
    val suspects: suspend (findingId: String) -> List<VaultPath> = { emptyList() },
    val openTimeline: ((VaultPath) -> Unit)? = null,
    val canStopWatching: Boolean = true,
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
    val resolved = finding.resolutionLabel()
    val accent = if (resolved != null) Palette.Outline else Palette.severity(finding.severity)
    val spoken =
        listOfNotNull(
            resolved ?: "${finding.severity.label()} severity",
            finding.kind.title,
            finding.path.value,
            finding.lossSummary(),
        ).joinToString(", ")
    ListRow(
        selected = selected,
        accent = accent,
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = spoken },
    ) {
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

/**
 * Everything about one finding: the evidence, what was lost and how to get it back.
 *
 * @param allFindings every finding, so a rollback can link to findings on its suspect notes.
 * @param dismissMenuOpen whether the dismiss reasons are showing; hoisted so a keyboard shortcut
 * can open them.
 */
@Composable
fun FindingDetail(
    finding: Finding,
    actions: FindingActions,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    allFindings: List<Finding> = emptyList(),
    onOpenFinding: (String) -> Unit = {},
    dismissMenuOpen: Boolean = false,
    onDismissMenuChange: (Boolean) -> Unit = {},
) {
    var plan by remember(finding.id) { mutableStateOf<RestorePlan?>(null) }
    LaunchedEffect(finding.id, finding.status) { plan = actions.plan(finding.id) }
    val open = finding.status == FindingStatus.OPEN

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.Xl)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.M), verticalAlignment = Alignment.CenterVertically) {
            Ghost(size = 64.dp, haunted = open)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                Txt(finding.kind.title, Type.Title)
                Txt(finding.path.value, Type.Code.copy(color = Palette.Faded))
                WrapRow {
                    Badge("${finding.severity.label()} severity", Palette.severity(finding.severity))
                    finding.resolutionLabel()?.let { Badge(it, Palette.Ectoplasm) }
                }
            }
        }

        Section("Evidence") {
            Txt("Detected ${relativeTime(finding.detectedAtMillis, nowMillis)}.", Type.Caption)
            finding.signals.forEach { Txt("• ${it.description}", Type.Body) }
        }

        if (!open) ResolutionSummary(finding, actions, nowMillis)

        when (finding.kind) {
            FindingKind.SYNC_ROLLBACK -> {
                RollbackBody(finding, actions, allFindings, onOpenFinding, nowMillis)
            }

            FindingKind.CONFLICT_COPY -> {
                ConflictBody(
                    finding,
                    plan,
                    actions,
                    open,
                    dismissMenuOpen,
                    onDismissMenuChange,
                )
            }

            else -> {
                LossBody(finding, plan, actions, open, dismissMenuOpen, onDismissMenuChange)
            }
        }

        if (finding.kind == FindingKind.SYNC_ROLLBACK && open) {
            DismissMenu(finding, actions, dismissMenuOpen, onDismissMenuChange)
        }
    }
}

@Composable
private fun ResolutionSummary(
    finding: Finding,
    actions: FindingActions,
    nowMillis: Long,
) {
    val resolution = finding.resolution
    Section("Resolution") {
        val label = finding.resolutionLabel() ?: "Resolved"
        val time = resolution?.let { " ${relativeTime(it.atMillis, nowMillis)}" }.orEmpty()
        Txt("$label$time.", Type.Body)
        resolution?.note?.let { Txt(it, Type.Caption) }
        if (finding.canUndo()) {
            ActionButton("Undo", onClick = { actions.undo(finding.id) }, kind = ButtonKind.QUIET)
        }
    }
}

/** What an ordinary loss shows: the lost lines, the merge, and the choice of blocks. */
@Composable
private fun LossBody(
    finding: Finding,
    plan: RestorePlan?,
    actions: FindingActions,
    open: Boolean,
    dismissMenuOpen: Boolean,
    onDismissMenuChange: (Boolean) -> Unit,
) {
    var tab by remember(finding.id) { mutableStateOf(RestoreTab.WHOLE) }
    var selected by remember(finding.id) { mutableStateOf(emptySet<Int>()) }
    val hunks = plan?.hunks.orEmpty()

    Section("What was lost (${finding.lostLines.size} lines)") {
        LineBlock(finding.lostLines, highlight = Palette.LostLine, mark = LineMark.LOST)
    }

    if (open && hunks.isNotEmpty()) {
        Tabs(RestoreTab.entries, tab, label = { it.label }, onSelect = { tab = it })
    }

    if (tab == RestoreTab.BLOCKS && open && hunks.isNotEmpty()) {
        Section("Choose blocks") {
            Txt(
                "Tick the blocks to bring back. Lines marked − were lost; lines marked + replaced them and " +
                    "are removed when you bring the block back.",
                Type.Caption,
            )
            hunks.forEach { hunk ->
                CheckRow(
                    label = "Block ${hunk.index + 1}",
                    checked = hunk.index in selected,
                    onToggle = { on -> selected = if (on) selected + hunk.index else selected - hunk.index },
                ) {
                    DiffBlock(
                        hunk.overwrittenLines.map { DiffLine(LineMark.LOST, it) } +
                            hunk.currentLines.map { DiffLine(LineMark.ADDED, it) },
                        maxLines = 20,
                    )
                }
            }
        }
    } else {
        val merged = plan?.mergedText
        if (plan != null && merged != null) {
            Section("Merged result") {
                val note =
                    if (plan.mergeConflicts == 0) {
                        "Both versions combine cleanly."
                    } else {
                        "${plan.mergeConflicts} regions need your review. They are marked in the file."
                    }
                Txt(note, Type.Caption)
                LineBlock(splitLines(merged), highlight = Color.Transparent)
            }
        }
    }

    if (!open) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.M)) {
        if (tab == RestoreTab.BLOCKS && hunks.isNotEmpty()) {
            WrapRow {
                ActionButton(
                    "Bring back selected",
                    onClick = { actions.apply(finding.id, FixChoice.Partial(selected)) },
                    kind = ButtonKind.PRIMARY,
                    enabled = selected.isNotEmpty(),
                )
                OtherActions(finding, actions, dismissMenuOpen, onDismissMenuChange)
            }
        } else {
            Txt(
                "Restore puts back the version from before the overwrite. Merge keeps the changes from both " +
                    "versions. Dismiss if you made this change on purpose.",
                Type.Caption,
            )
            WrapRow {
                ActionButton(
                    "Restore",
                    onClick = { actions.apply(finding.id, FixChoice.Restore) },
                    kind = ButtonKind.PRIMARY,
                    enabled = plan?.options?.contains(Fix.RESTORE) == true,
                )
                ActionButton(
                    "Merge both",
                    onClick = { actions.apply(finding.id, FixChoice.Merge) },
                    enabled = plan?.options?.contains(Fix.MERGE) == true,
                )
                OtherActions(finding, actions, dismissMenuOpen, onDismissMenuChange)
            }
        }
        DismissReasons(finding, actions, dismissMenuOpen, onDismissMenuChange)
    }
}

private enum class RestoreTab(
    val label: String,
) {
    WHOLE("Whole version"),
    BLOCKS("Choose blocks"),
}

/** What a conflict copy shows: both files, what each has alone, and three ways to settle it. */
@Composable
private fun ConflictBody(
    finding: Finding,
    plan: RestorePlan?,
    actions: FindingActions,
    open: Boolean,
    dismissMenuOpen: Boolean,
    onDismissMenuChange: (Boolean) -> Unit,
) {
    val tool =
        finding.signals
            .filterIsInstance<Signal.ConflictCopy>()
            .firstOrNull()
            ?.tool ?: "A sync tool"
    Section("Two files") {
        Txt("$tool saved a second copy when two devices edited this note at once.", Type.Body)
        Txt("Original: ${finding.path}", Type.Code.copy(color = Palette.Faded))
        Txt("Copy: ${finding.relatedPath ?: "unknown"}", Type.Code.copy(color = Palette.Faded))
    }
    Section("Only in the copy (${finding.lostLines.size} lines)") {
        if (finding.lostLines.isEmpty()) {
            Txt("The copy adds nothing that the original does not have.", Type.Caption)
        } else {
            LineBlock(finding.lostLines, highlight = Palette.LostLine, mark = LineMark.LOST)
        }
    }
    plan?.let { current ->
        Section("Only in the original (${current.currentOnlyLines.size} lines)") {
            if (current.currentOnlyLines.isEmpty()) {
                Txt("Everything in the original is also in the copy.", Type.Caption)
            } else {
                LineBlock(current.currentOnlyLines, highlight = Palette.KeptLine, mark = LineMark.ADDED)
            }
        }
        current.mergedText?.let { merged ->
            Section("Merged result") {
                val note =
                    if (current.mergeConflicts == 0) {
                        "Both files combine cleanly."
                    } else {
                        "${current.mergeConflicts} regions need your review. They are marked in the file."
                    }
                Txt(note, Type.Caption)
                LineBlock(splitLines(merged), highlight = Color.Transparent)
            }
        }
    }
    if (!open) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.M)) {
        Txt(
            "Merge into original combines both files and removes the copy. Keep original removes the copy. " +
                "Keep copy replaces the original with the copy and removes the copy.",
            Type.Caption,
        )
        WrapRow {
            ActionButton(
                "Merge into original",
                onClick = { actions.apply(finding.id, FixChoice.Merge) },
                kind = ButtonKind.PRIMARY,
                enabled = plan?.options?.contains(Fix.MERGE) == true,
            )
            ActionButton(
                "Keep original",
                onClick = { actions.apply(finding.id, FixChoice.KeepOriginal) },
                enabled = plan != null,
            )
            ActionButton(
                "Keep copy",
                onClick = { actions.apply(finding.id, FixChoice.KeepCopy) },
                enabled = plan != null,
            )
            OtherActions(finding, actions, dismissMenuOpen, onDismissMenuChange)
        }
        DismissReasons(finding, actions, dismissMenuOpen, onDismissMenuChange)
    }
}

/** What a sync rollback shows: which device, how far back, and which notes to check. */
@Composable
private fun RollbackBody(
    finding: Finding,
    actions: FindingActions,
    allFindings: List<Finding>,
    onOpenFinding: (String) -> Unit,
    nowMillis: Long,
) {
    val signal = finding.signals.filterIsInstance<Signal.CanaryWentBackwards>().firstOrNull()
    var suspects by remember(finding.id) { mutableStateOf<List<VaultPath>?>(null) }
    LaunchedEffect(finding.id) { suspects = actions.suspects(finding.id) }

    Section("What happened") {
        if (signal != null) {
            Txt("Device: ${signal.label}", Type.Body)
            Txt("Its counter went from ${signal.from} to ${signal.to}.", Type.Body)
        }
        Txt("Seen ${relativeTime(finding.detectedAtMillis, nowMillis)}.", Type.Caption)
        Txt(
            "Your sync tool delivered an older copy of a file than it had delivered before. " +
                "Check notes changed around this time.",
            Type.Body,
        )
    }
    Section("Notes to check") {
        val list = suspects
        when {
            list == null -> {
                Txt("Loading…", Type.Caption)
            }

            list.isEmpty() -> {
                Txt("No notes changed in the scans around this one, or the app restarted since.", Type.Caption)
            }

            else -> {
                list.forEach { path ->
                    val related = allFindings.firstOrNull { it.path == path && it.status == FindingStatus.OPEN }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                    ) {
                        Txt(path.value, Type.Code, Modifier.weight(1f))
                        if (related != null) {
                            ActionButton(
                                "Open finding",
                                onClick = { onOpenFinding(related.id) },
                                kind = ButtonKind.QUIET,
                            )
                        } else {
                            actions.openTimeline?.let { open ->
                                ActionButton("Open timeline", onClick = { open(path) }, kind = ButtonKind.QUIET)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The timeline link and the button that opens the dismiss reasons. */
@Composable
private fun OtherActions(
    finding: Finding,
    actions: FindingActions,
    dismissMenuOpen: Boolean,
    onDismissMenuChange: (Boolean) -> Unit,
) {
    ActionButton(
        if (dismissMenuOpen) "Hide reasons" else "Dismiss…",
        onClick = { onDismissMenuChange(!dismissMenuOpen) },
        kind = ButtonKind.QUIET,
    )
    actions.openTimeline?.let { open ->
        ActionButton("Open timeline", onClick = { open(finding.path) }, kind = ButtonKind.QUIET)
    }
}

@Composable
private fun DismissMenu(
    finding: Finding,
    actions: FindingActions,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.M)) {
        ActionButton(
            if (open) "Hide reasons" else "Dismiss…",
            onClick = { onOpenChange(!open) },
            kind = ButtonKind.QUIET,
        )
        DismissReasons(finding, actions, open, onOpenChange)
    }
}

/** The reasons a finding can be dismissed for. Nothing is written to the note. */
@Composable
private fun DismissReasons(
    finding: Finding,
    actions: FindingActions,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
) {
    if (!open) return
    val reasons =
        buildList {
            add("This was intentional" to { actions.dismiss(finding.id, ResolutionReason.INTENTIONAL, false) })
            add("False alarm" to { actions.dismiss(finding.id, ResolutionReason.FALSE_ALARM, false) })
            add("Already fixed" to { actions.dismiss(finding.id, ResolutionReason.ALREADY_FIXED, false) })
            if (actions.canStopWatching && finding.kind != FindingKind.SYNC_ROLLBACK) {
                add("Stop watching this file" to { actions.dismiss(finding.id, ResolutionReason.INTENTIONAL, true) })
            }
        }
    Column(
        Modifier.semantics { contentDescription = "Dismiss reasons" },
        verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
    ) {
        Txt("Why dismiss it? Nothing is written to the note.", Type.Caption)
        WrapRow {
            reasons.forEach { (label, action) ->
                ActionButton(
                    label,
                    onClick = {
                        action()
                        onOpenChange(false)
                    },
                )
            }
        }
    }
}
