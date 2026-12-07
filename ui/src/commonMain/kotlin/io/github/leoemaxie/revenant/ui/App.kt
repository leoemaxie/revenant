package io.github.leoemaxie.revenant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.platform.PlatformServices
import io.github.leoemaxie.revenant.presentation.PlaygroundController
import io.github.leoemaxie.revenant.presentation.VaultController
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.NavItem
import io.github.leoemaxie.revenant.ui.components.Panel
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.screens.HealthScreen
import io.github.leoemaxie.revenant.ui.screens.NotesScreen
import io.github.leoemaxie.revenant.ui.screens.PlaygroundScreen
import io.github.leoemaxie.revenant.ui.screens.SettingsScreen
import io.github.leoemaxie.revenant.ui.screens.VaultScreen
import io.github.leoemaxie.revenant.ui.screens.Walkthrough
import io.github.leoemaxie.revenant.ui.theme.Appearance
import io.github.leoemaxie.revenant.ui.theme.Brand
import io.github.leoemaxie.revenant.ui.theme.LocalPhoneBack
import io.github.leoemaxie.revenant.ui.theme.LocalPhoneChrome
import io.github.leoemaxie.revenant.ui.theme.Metrics
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.PhoneBack
import io.github.leoemaxie.revenant.ui.theme.RevenantTheme
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.SystemColors
import io.github.leoemaxie.revenant.ui.theme.Type

/** The top level sections of the app. */
enum class Section(
    val title: String,
    val icon: ImageVector,
    /** A label short enough for a phone's bottom bar, where five items share the width. */
    val navLabel: String = title,
) {
    VAULT("My notes", Icons.Filled.Home, navLabel = "Home"),
    NOTES("All notes", Icons.AutoMirrored.Filled.List, navLabel = "Notes"),
    HEALTH("Health", Icons.Filled.Favorite),
    PLAYGROUND("Playground", Icons.Filled.PlayArrow, navLabel = "Play"),
    SETTINGS("Settings", Icons.Filled.Settings),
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
 * The layout follows the window width. Narrow windows, such as a phone, get a top bar and a bottom
 * navigation bar. Medium windows get a navigation rail. Wide windows get a sidebar and a full width
 * workspace, like a desktop app. Colors come from the system where the platform offers them and
 * the user allows it, and from Revenant's own scheme otherwise.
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
    val appearance = remember(services) { Appearance(services) }
    LaunchedEffect(appearance) { appearance.load() }
    val dark = isSystemInDarkTheme()
    val scheme =
        (if (appearance.useSystemColors) (services as? SystemColors)?.systemColorScheme(dark) else null)
            ?: Brand.scheme(dark)
    RevenantTheme(scheme, desktop = services.desktopStyle) {
        AppShell(services, controller, appearance, initialFindingId)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppShell(
    services: PlatformServices,
    controller: VaultController,
    appearance: Appearance,
    initialFindingId: String?,
) {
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
                    SettingsScreen(controller, services, appearance, modifier = contentModifier)
                }
            }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Palette.Background)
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
        val isSelected: (Section) -> Boolean = { it == section && !showWalkthrough }
        val badge: (Section) -> Int = { if (it == Section.VAULT) open else 0 }
        when {
            maxWidth >= SidebarBreakpoint -> {
                Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Column(
                        Modifier.width(SidebarWidth).fillMaxHeight().padding(Spacing.M),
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
                                selected = isSelected(item),
                                onClick = { section = item },
                                modifier = Modifier.fillMaxWidth(),
                                count = badge(item),
                                icon = item.icon,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        HelpButton(onClick = { help = true })
                    }
                    content(Modifier.weight(1f).fillMaxHeight().padding(horizontal = Spacing.Xl))
                }
            }

            maxWidth >= RailBreakpoint -> {
                Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                    NavigationRail(
                        containerColor = Palette.Background,
                        header = { Ghost(size = LogoSize, haunted = open > 0) },
                    ) {
                        sections.forEach { item ->
                            NavigationRailItem(
                                selected = isSelected(item),
                                onClick = { section = item },
                                icon = { NavIcon(item, badge(item)) },
                                label = { Text(item.title, maxLines = 1) },
                                alwaysShowLabel = true,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        HelpButton(onClick = { help = true })
                    }
                    content(Modifier.weight(1f).fillMaxHeight().padding(horizontal = Spacing.L))
                }
            }

            else -> {
                // Pinned, so the back arrow and the scan button never scroll out of reach.
                val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
                val watching = section == Section.VAULT && vaultState.vaultLabel != null
                val phoneBack = remember { PhoneBack() }
                CompositionLocalProvider(LocalPhoneChrome provides true, LocalPhoneBack provides phoneBack) {
                    Scaffold(
                        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                        containerColor = Palette.Background,
                        topBar = {
                            if (!showWalkthrough) {
                                PhoneTopBar(
                                    section = section,
                                    haunted = open > 0,
                                    scrollBehavior = scrollBehavior,
                                    onBack = phoneBack.action,
                                    watching = watching,
                                    paused = vaultState.paused,
                                    onScan = controller::scanNow,
                                    onTogglePause = { controller.setPaused(!vaultState.paused) },
                                )
                            }
                        },
                        bottomBar = {
                            if (!showWalkthrough) {
                                NavigationBar {
                                    sections.forEach { item ->
                                        NavigationBarItem(
                                            selected = isSelected(item),
                                            onClick = { section = item },
                                            icon = { NavIcon(item, badge(item)) },
                                            label = { Text(item.navLabel, maxLines = 1) },
                                        )
                                    }
                                }
                            }
                        },
                    ) { padding ->
                        val body = Modifier.fillMaxSize().padding(horizontal = Spacing.L)
                        if (section == Section.VAULT && watching && !showWalkthrough) {
                            // Pull down on the list to scan, as in any phone mail app.
                            PullToRefreshBox(
                                isRefreshing = vaultState.scanning,
                                onRefresh = controller::scanNow,
                                modifier = Modifier.padding(padding),
                            ) { content(body) }
                        } else {
                            content(body.padding(padding))
                        }
                    }
                }
            }
        }
        if (help) ShortcutHelp(onClose = { help = false })
    }
}

/**
 * The one top bar of the phone layout. It names the section, shows the ghost, and for a watched
 * folder offers a scan button and a menu with pause and resume.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneTopBar(
    section: Section,
    haunted: Boolean,
    scrollBehavior: TopAppBarScrollBehavior,
    onBack: (() -> Unit)?,
    watching: Boolean,
    paused: Boolean,
    onScan: () -> Unit,
    onTogglePause: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Txt(section.title, Type.Title, maxLines = 1) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            } else {
                Box(Modifier.padding(start = Spacing.L, end = Spacing.S)) {
                    Ghost(size = BarLogoSize, haunted = haunted)
                }
            }
        },
        actions = {
            if (watching) {
                IconButton(onClick = onScan) { Icon(Icons.Filled.Refresh, contentDescription = "Scan now") }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(if (paused) "Resume watching" else "Pause watching") },
                            onClick = {
                                menuOpen = false
                                onTogglePause()
                            },
                        )
                    }
                }
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = Palette.Background,
                scrolledContainerColor = Palette.Surface,
            ),
        scrollBehavior = scrollBehavior,
    )
}

/** The navigation icon of [item], with a count badge when [count] is above zero. */
@Composable
private fun NavIcon(
    item: Section,
    count: Int,
) {
    if (count > 0) {
        BadgedBox(badge = { Badge { Text(count.toString()) } }) {
            Icon(item.icon, contentDescription = null)
        }
    } else {
        Icon(item.icon, contentDescription = null)
    }
}

/** Opens the keyboard shortcut list. Shown where there is room for it, which is wide windows. */
@Composable
private fun HelpButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Filled.Info, contentDescription = "Show keyboard shortcuts")
    }
}

/** The list of keyboard shortcuts over the whole window. */
@Composable
private fun ShortcutHelp(onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Scrim)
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

/** At this width and above the navigation is a sidebar with labels. */
private val SidebarBreakpoint = 840.dp

/** At this width and above, and below [SidebarBreakpoint], the navigation is a rail. */
private val RailBreakpoint = 600.dp
private val SidebarWidth: Dp
    @Composable @ReadOnlyComposable
    get() = Metrics.pick(220.dp, 240.dp)
private val LogoSize = 36.dp
private val BarLogoSize = 28.dp
private val HelpWidth = 520.dp
private val ShortcutKeyWidth = 150.dp
