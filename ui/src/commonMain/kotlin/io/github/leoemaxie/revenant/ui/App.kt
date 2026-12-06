package io.github.leoemaxie.revenant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.Divider
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.NavItem
import io.github.leoemaxie.revenant.ui.components.Panel
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.VerticalDivider
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.presentation.PlaygroundController
import io.github.leoemaxie.revenant.ui.presentation.VaultController
import io.github.leoemaxie.revenant.ui.screens.HealthScreen
import io.github.leoemaxie.revenant.ui.screens.NotesScreen
import io.github.leoemaxie.revenant.ui.screens.PlaygroundScreen
import io.github.leoemaxie.revenant.ui.screens.SettingsScreen
import io.github.leoemaxie.revenant.ui.screens.VaultScreen
import io.github.leoemaxie.revenant.ui.screens.Walkthrough
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

/** The top level sections of the app. */
enum class Section(
    val title: String,
) {
    VAULT("My notes"),
    NOTES("All notes"),
    HEALTH("Health"),
    PLAYGROUND("Playground"),
    SETTINGS("Settings"),
}

/** Keyboard shortcuts, listed in the help overlay. */
private val SHORTCUTS =
    listOf(
        "J or ↓" to "Next finding",
        "K or ↑" to "Previous finding",
        "Enter" to "Open the first finding, or confirm",
        "R" to "Restore, after a confirmation",
        "M" to "Merge, after a confirmation",
        "D" to "Show the dismiss reasons",
        "Esc" to "Cancel or go back",
        "Ctrl+R or Cmd+R" to "Scan now",
        "? or F1" to "Show or hide this help",
    )

/** Creates the vault controller for [services], tied to the composition. */
@Composable
fun rememberVaultController(services: PlatformServices): VaultController {
    val scope = rememberCoroutineScope()
    return remember(services) { VaultController(services, scope) }
}

/**
 * The whole Revenant user interface. Every platform's entry point calls this with its own
 * [PlatformServices]; nothing below this function is platform specific.
 *
 * Wide windows get a sidebar and a full width workspace, like a desktop app. Narrow screens get
 * a title bar and a bottom navigation bar, like a phone app.
 *
 * @param controller pass one in when the platform keeps watching without a window, such as the
 * desktop tray.
 * @param initialFindingId a finding to open at once, for example from a notification.
 */
@Composable
fun App(
    services: PlatformServices,
    controller: VaultController = rememberVaultController(services),
    initialFindingId: String? = null,
) {
    Palette.use(dark = isSystemInDarkTheme())
    val playground = remember { PlaygroundController() }
    var section by remember { mutableStateOf(if (services.supportsVaults) Section.VAULT else Section.PLAYGROUND) }
    var timelinePath by remember { mutableStateOf<VaultPath?>(null) }
    var help by remember { mutableStateOf(false) }
    var walkthroughDone by remember { mutableStateOf<Boolean?>(null) }
    val vaultState by controller.state.collectAsState()
    val selection by controller.selection.collectAsState()
    val open = vaultState.openFindings
    val rootFocus = remember { FocusRequester() }

    LaunchedEffect(controller) {
        controller.start()
        walkthroughDone = controller.walkthroughDone()
    }
    LaunchedEffect(initialFindingId) { initialFindingId?.let(controller::openFinding) }
    LaunchedEffect(selection) { if (selection != null) section = Section.VAULT }
    LaunchedEffect(vaultState.vaultLabel) {
        if (vaultState.vaultLabel != null && walkthroughDone == false) {
            controller.finishWalkthrough()
            walkthroughDone = true
        }
    }
    LaunchedEffect(section) {
        if (section != Section.VAULT && section != Section.PLAYGROUND) runCatching { rootFocus.requestFocus() }
    }

    val showWalkthrough =
        services.supportsVaults && walkthroughDone == false && vaultState.ready && vaultState.vaultLabel == null

    val content: @Composable (Modifier) -> Unit = { contentModifier ->
        if (showWalkthrough) {
            Walkthrough(
                onChooseFolder = {
                    controller.finishWalkthrough()
                    walkthroughDone = true
                    controller.chooseVault()
                },
                onSkip = {
                    controller.finishWalkthrough()
                    walkthroughDone = true
                },
                modifier = contentModifier,
            )
        } else {
            when (section) {
                Section.VAULT -> {
                    VaultScreen(
                        controller,
                        nowMillis = services::nowMillis,
                        modifier = contentModifier,
                        onOpenTimeline = { path ->
                            timelinePath = path
                            section = Section.NOTES
                        },
                    )
                }

                Section.NOTES -> {
                    NotesScreen(
                        controller,
                        nowMillis = services::nowMillis,
                        modifier = contentModifier,
                        openPath = timelinePath,
                        onOpenPathHandled = { timelinePath = null },
                        onOpenFinding = { id ->
                            controller.openFinding(id)
                            section = Section.VAULT
                        },
                    )
                }

                Section.HEALTH -> {
                    HealthScreen(controller, nowMillis = services::nowMillis, modifier = contentModifier)
                }

                Section.PLAYGROUND -> {
                    PlaygroundScreen(playground, modifier = contentModifier)
                }

                Section.SETTINGS -> {
                    SettingsScreen(controller, services, modifier = contentModifier)
                }
            }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Palette.Background)
            .safeDrawingPadding()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when {
                    event.key == Key.R && (event.isCtrlPressed || event.isMetaPressed) -> controller.scanNow()
                    (event.key == Key.Slash && event.isShiftPressed) || event.key == Key.F1 -> help = !help
                    event.key == Key.Escape && help -> help = false
                    else -> return@onKeyEvent false
                }
                true
            }.focusRequester(rootFocus)
            .focusable(),
    ) {
        val sections = Section.entries.filter { services.supportsVaults || it == Section.PLAYGROUND }
        if (maxWidth >= SidebarBreakpoint) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .width(SidebarWidth)
                        .fillMaxHeight()
                        .background(Palette.Surface)
                        .padding(Spacing.M),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                ) {
                    Row(
                        Modifier.padding(start = Spacing.S, top = Spacing.S, bottom = Spacing.L),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                    ) {
                        Ghost(size = LogoSize, haunted = open > 0)
                        Txt("Revenant", Type.Heading)
                    }
                    sections.forEach { item ->
                        NavItem(
                            label = item.title,
                            selected = item == section && !showWalkthrough,
                            onClick = { section = item },
                            modifier = Modifier.fillMaxWidth(),
                            count = if (item == Section.VAULT) open else 0,
                        )
                    }
                    Column(Modifier.weight(1f)) {}
                    Txt(
                        "Press ? for keyboard shortcuts.",
                        Type.Caption,
                        Modifier.padding(horizontal = Spacing.S),
                    )
                    Txt(
                        "Local only. Nothing leaves this device.",
                        Type.Caption,
                        Modifier.padding(Spacing.S),
                    )
                }
                VerticalDivider()
                content(Modifier.weight(1f).fillMaxHeight().padding(horizontal = Spacing.Xl))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.L, vertical = Spacing.S),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    Ghost(size = LogoSize, haunted = open > 0)
                    Txt("Revenant", Type.Heading)
                }
                content(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.L))
                Divider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Palette.Surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(Spacing.S),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    sections.forEach { item ->
                        NavItem(
                            label = item.title,
                            selected = item == section && !showWalkthrough,
                            onClick = { section = item },
                            count = if (item == Section.VAULT) open else 0,
                            centered = true,
                        )
                    }
                }
            }
        }
        if (help) ShortcutHelp(onClose = { help = false })
    }
}

/** The list of keyboard shortcuts over the whole window. */
@Composable
private fun ShortcutHelp(onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = SCRIM_ALPHA))
            .semantics { contentDescription = "Keyboard shortcuts" },
        contentAlignment = Alignment.Center,
    ) {
        Panel(Modifier.widthIn(max = HelpWidth).padding(Spacing.L)) {
            Txt("Keyboard shortcuts", Type.Title)
            SHORTCUTS.forEach { (keys, meaning) ->
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.L)) {
                    Txt(keys, Type.Code, Modifier.width(ShortcutKeyWidth))
                    Txt(meaning, Type.Body, Modifier.weight(1f))
                }
            }
            Txt("Restore and merge ask for a confirmation when started from the keyboard.", Type.Caption)
            ActionButton("Close", onClick = onClose, kind = ButtonKind.PRIMARY)
        }
    }
}

private val SidebarBreakpoint = 720.dp
private val SidebarWidth = 220.dp
private val LogoSize = 36.dp
private val HelpWidth = 520.dp
private val ShortcutKeyWidth = 150.dp
private const val SCRIM_ALPHA = 0.55f
