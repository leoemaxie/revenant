@file:OptIn(ExperimentalComposeUiApi::class)

package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.leoemaxie.revenant.core.engine.TimelineEntry
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.text.Edit
import io.github.leoemaxie.revenant.core.text.LineDiff
import io.github.leoemaxie.revenant.core.text.splitLines
import io.github.leoemaxie.revenant.presentation.VaultController
import io.github.leoemaxie.revenant.presentation.relativeTime
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.Badge
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.DiffBlock
import io.github.leoemaxie.revenant.ui.components.DiffLine
import io.github.leoemaxie.revenant.ui.components.LineMark
import io.github.leoemaxie.revenant.ui.components.ListRow
import io.github.leoemaxie.revenant.ui.components.Section
import io.github.leoemaxie.revenant.ui.components.TextInput
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.VerticalDivider
import io.github.leoemaxie.revenant.ui.theme.LocalPhoneChrome
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.RegisterPhoneBack
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

private val TwoPaneWidth = 760.dp
private val ListPaneWidth = 320.dp
private val DetailMaxWidth = 880.dp

/**
 * Every tracked note, searchable by name, and the timeline of the chosen one: each stored version
 * with what it added and removed, where findings were raised, and a way to restore any version.
 */
@Composable
fun NotesScreen(
    controller: VaultController,
    nowMillis: () -> Long,
    modifier: Modifier = Modifier,
    openPath: VaultPath? = null,
    onOpenPathHandled: () -> Unit = {},
    onOpenFinding: (String) -> Unit = {},
) {
    val state by controller.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var paths by remember { mutableStateOf(emptyList<VaultPath>()) }
    var selected by remember { mutableStateOf<VaultPath?>(null) }
    LaunchedEffect(state.findings, state.lastScan, state.vaultLabel) { paths = controller.trackedPaths() }
    LaunchedEffect(openPath) {
        if (openPath != null) {
            selected = openPath
            onOpenPathHandled()
        }
    }
    val shown = paths.filter { query.isBlank() || query.trim().lowercase() in it.value.lowercase() }

    BoxWithConstraints(modifier) {
        val wide = maxWidth >= TwoPaneWidth
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = !wide && selected != null,
            onBackCompleted = { selected = null },
        )
        RegisterPhoneBack(enabled = !wide && selected != null) { selected = null }
        Column(Modifier.fillMaxSize()) {
            if (wide || selected == null) {
                PageHeader(
                    "All notes",
                    if (state.vaultLabel ==
                        null
                    ) {
                        "Choose a folder first."
                    } else {
                        "${paths.size} notes"
                    },
                    compact = !wide,
                )
            }
            val list: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                    TextInput(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Search by name",
                        label = "Search notes",
                    )
                    if (shown.isEmpty()) Txt("No notes match.", Type.Caption)
                    shown.forEach { path ->
                        ListRow(selected = path == selected, accent = Palette.Outline, onClick = { selected = path }) {
                            Txt(path.fileName, Type.Label, maxLines = 1)
                            Txt(path.value, Type.Code.copy(color = Palette.Faded), maxLines = 1)
                        }
                    }
                }
            }
            val current = selected
            if (wide) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        Modifier
                            .width(ListPaneWidth)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(top = Spacing.L, end = Spacing.L),
                    ) { list() }
                    VerticalDivider()
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(top = Spacing.L, start = Spacing.Xl)
                            .widthIn(max = DetailMaxWidth),
                    ) {
                        if (current == null) {
                            EmptyDetail("Choose a note to see every version Revenant kept.")
                        } else {
                            Timeline(controller, current, nowMillis(), onOpenFinding)
                        }
                    }
                }
            } else if (current != null) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.L),
                    verticalArrangement = Arrangement.spacedBy(Spacing.L),
                ) {
                    if (!LocalPhoneChrome.current) {
                        ActionButton("Back to notes", onClick = { selected = null }, kind = ButtonKind.QUIET)
                    }
                    Timeline(controller, current, nowMillis(), onOpenFinding)
                }
            } else {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.L),
                ) { list() }
            }
        }
    }
}

@Composable
private fun Timeline(
    controller: VaultController,
    path: VaultPath,
    nowMillis: Long,
    onOpenFinding: (String) -> Unit,
) {
    val state by controller.state.collectAsState()
    var entries by remember(path) { mutableStateOf(emptyList<TimelineEntry>()) }
    var chosen by remember(path) { mutableStateOf<String?>(null) }
    LaunchedEffect(path, state.lastScan, state.findings) { entries = controller.timeline(path) }
    val latest = entries.lastOrNull()
    val selectedEntry = entries.firstOrNull { it.revision.id == chosen }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xl)) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            Txt(path.fileName, Type.Title)
            Txt(path.value, Type.Code.copy(color = Palette.Faded))
        }
        Section("Versions (${entries.size})") {
            if (entries.isEmpty()) Txt("No stored versions.", Type.Caption)
            entries.asReversed().forEach { entry ->
                val isLatest = entry === latest
                ListRow(
                    selected = entry.revision.id == chosen,
                    accent = if (entry.findingIds.isNotEmpty()) Palette.Blood else Palette.Outline,
                    onClick = { chosen = entry.revision.id },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
                        Txt("Seen ${relativeTime(entry.revision.observedAtMillis, nowMillis)}", Type.Label)
                        if (isLatest) Badge("Current", Palette.Ectoplasm)
                        if (entry.findingIds.isNotEmpty()) Badge("Finding raised", Palette.Blood)
                    }
                    Txt("+${entry.addedLines} lines, −${entry.removedLines} lines", Type.Caption)
                }
            }
        }
        if (selectedEntry != null && latest != null) {
            val current = splitLines(latest.revision.text)
            val version = splitLines(selectedEntry.revision.text)
            Section("Compared with the current text") {
                Txt(
                    "Lines marked + are only in this version. Lines marked − are only in the current text.",
                    Type.Caption,
                )
                DiffBlock(comparison(current, version))
                if (selectedEntry !== latest) {
                    ActionButton(
                        "Restore this version",
                        onClick = { controller.restoreRevision(path, selectedEntry.revision.id) },
                        kind = ButtonKind.PRIMARY,
                    )
                }
                selectedEntry.findingIds.forEach { id ->
                    ActionButton(
                        "Open the finding raised here",
                        onClick = { onOpenFinding(id) },
                        kind = ButtonKind.QUIET,
                    )
                }
            }
        }
    }
}

/** The current text against an older version, as marked lines. */
private fun comparison(
    current: List<String>,
    version: List<String>,
): List<DiffLine> =
    LineDiff.compute(current, version).edits.map { edit ->
        when (edit) {
            is Edit.Keep -> DiffLine(LineMark.SAME, current[edit.oldIndex])
            is Edit.Delete -> DiffLine(LineMark.LOST, current[edit.oldIndex])
            is Edit.Insert -> DiffLine(LineMark.ADDED, version[edit.newIndex])
        }
    }
