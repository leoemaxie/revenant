package io.github.leoemaxie.revenant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import io.github.leoemaxie.revenant.ui.components.Ghost
import io.github.leoemaxie.revenant.ui.components.Tabs
import io.github.leoemaxie.revenant.ui.components.Txt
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
 */
@Composable
fun App(services: PlatformServices) {
    val scope = rememberCoroutineScope()
    val vault = remember(services) { VaultController(services, scope) }
    val playground = remember { PlaygroundController() }
    var section by remember { mutableStateOf(if (services.supportsVaults) Section.VAULT else Section.PLAYGROUND) }
    val vaultState by vault.state.collectAsState()

    LaunchedEffect(vault) { vault.start() }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Palette.Background)
                .safeDrawingPadding()
                .padding(Spacing.Xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.Xl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.M)) {
            Ghost(haunted = vaultState.openFindings > 0)
            Column {
                Txt("Revenant", Type.Display)
                Txt("Catches the ghost that overwrote your note. Runs on ${services.platformName}.", Type.Caption)
            }
        }
        Tabs(
            items = Section.entries,
            selected = section,
            label = { item ->
                val open = vaultState.openFindings
                if (item == Section.VAULT && open > 0) "${item.title} ($open)" else item.title
            },
            onSelect = { section = it },
        )
        when (section) {
            Section.VAULT -> VaultScreen(vault, nowMillis = services::nowMillis)
            Section.PLAYGROUND -> PlaygroundScreen(playground)
        }
    }
}
