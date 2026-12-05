package io.github.leoemaxie.revenant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.ui.components.Divider
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.NavItem
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.VerticalDivider
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.presentation.PlaygroundController
import io.github.leoemaxie.revenant.ui.presentation.VaultController
import io.github.leoemaxie.revenant.ui.screens.PlaygroundScreen
import io.github.leoemaxie.revenant.ui.screens.VaultScreen
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

/** The top level sections of the app. */
enum class Section(
    val title: String,
) {
    VAULT("My notes"),
    PLAYGROUND("Playground"),
}

/**
 * The whole Revenant user interface. Every platform's entry point calls this with its own
 * [PlatformServices]; nothing below this function is platform specific.
 *
 * Wide windows get a sidebar and a full width workspace, like a desktop app. Narrow screens get
 * a title bar and a bottom navigation bar, like a phone app.
 */
@Composable
fun App(services: PlatformServices) {
    Palette.use(dark = isSystemInDarkTheme())
    val scope = rememberCoroutineScope()
    val vault = remember(services) { VaultController(services, scope) }
    val playground = remember { PlaygroundController() }
    var section by remember { mutableStateOf(if (services.supportsVaults) Section.VAULT else Section.PLAYGROUND) }
    val vaultState by vault.state.collectAsState()
    val open = vaultState.openFindings

    LaunchedEffect(vault) { vault.start() }

    val content: @Composable (Modifier) -> Unit = { contentModifier ->
        when (section) {
            Section.VAULT -> VaultScreen(vault, nowMillis = services::nowMillis, modifier = contentModifier)
            Section.PLAYGROUND -> PlaygroundScreen(playground, modifier = contentModifier)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Background).safeDrawingPadding()) {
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
                    Section.entries.forEach { item ->
                        NavItem(
                            label = item.title,
                            selected = item == section,
                            onClick = { section = item },
                            modifier = Modifier.fillMaxWidth(),
                            count = if (item == Section.VAULT) open else 0,
                        )
                    }
                    Column(Modifier.weight(1f)) {}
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
                    Modifier.fillMaxWidth().background(Palette.Surface).padding(Spacing.S),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    Section.entries.forEach { item ->
                        NavItem(
                            label = item.title,
                            selected = item == section,
                            onClick = { section = item },
                            modifier = Modifier.weight(1f),
                            count = if (item == Section.VAULT) open else 0,
                            centered = true,
                        )
                    }
                }
            }
        }
    }
}

private val SidebarBreakpoint = 720.dp
private val SidebarWidth = 220.dp
private val LogoSize = 36.dp
