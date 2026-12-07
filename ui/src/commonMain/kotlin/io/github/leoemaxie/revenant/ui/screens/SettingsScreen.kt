package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.components.ActionButton
import io.github.leoemaxie.revenant.ui.components.ButtonKind
import io.github.leoemaxie.revenant.ui.components.Chip
import io.github.leoemaxie.revenant.ui.components.Choice
import io.github.leoemaxie.revenant.ui.components.ScrollPage
import io.github.leoemaxie.revenant.ui.components.Section
import io.github.leoemaxie.revenant.ui.components.SettingRow
import io.github.leoemaxie.revenant.ui.components.TextInput
import io.github.leoemaxie.revenant.ui.components.ToggleRow
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.components.WrapRow
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.presentation.AppSettings
import io.github.leoemaxie.revenant.ui.presentation.Appearance
import io.github.leoemaxie.revenant.ui.presentation.BYTES_PER_MEBIBYTE
import io.github.leoemaxie.revenant.ui.presentation.VaultController
import io.github.leoemaxie.revenant.ui.presentation.intervalLabel
import io.github.leoemaxie.revenant.ui.presentation.mebibytesLabel
import io.github.leoemaxie.revenant.ui.presentation.notificationLabel
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type
import kotlinx.coroutines.launch

private val SettingsMaxWidth = 840.dp
private val NOTIFICATION_CHOICES: List<Severity?> = listOf(null, Severity.HIGH, Severity.MEDIUM, Severity.LOW)
private val REVISION_CHOICES = listOf(10, 20, 50)
private val SIZE_CHOICES = listOf(1, 5, 10).map { it * BYTES_PER_MEBIBYTE }

/** Every user choice, saved as soon as it changes. There is no Save button. */
@Composable
fun SettingsScreen(
    controller: VaultController,
    services: PlatformServices,
    appearance: Appearance,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsState()
    val settings = state.settings
    val policy = state.policy
    val hasVault = state.vaultLabel != null
    val scope = rememberCoroutineScope()

    Column(modifier.fillMaxWidth()) {
        PageHeader("Settings", "Changes are saved at once and apply from the next scan.", compact = true)
        ScrollPage(Modifier.weight(1f), maxContentWidth = SettingsMaxWidth) {
            state.message?.let { message ->
                NoticeBar(message, Palette.Candle) {
                    ActionButton("OK", onClick = controller::dismissMessage, kind = ButtonKind.QUIET)
                }
            }

            Section("Folder") {
                SettingRow(
                    title = state.vaultLabel?.let { "Watching $it" } ?: "No folder chosen yet",
                    description = if (hasVault) null else "Choose the folder your notes sync to.",
                ) {
                    ActionButton(
                        if (hasVault) "Choose another folder" else "Choose folder",
                        onClick = controller::chooseVault,
                        kind = if (hasVault) ButtonKind.SECONDARY else ButtonKind.PRIMARY,
                    )
                }
            }

            if (appearance.available) {
                Section("Appearance") {
                    ToggleRow(
                        "Use system colors",
                        appearance.useSystemColors,
                        onChange = { on -> scope.launch { appearance.setUseSystemColors(on) } },
                        description = "Take the colors from your wallpaper. Turn off to use Revenant's own green.",
                    )
                }
            }

            if (!hasVault) {
                Txt("Choose a folder to change the settings below. They are kept per folder.", Type.Caption)
                About(services)
                return@ScrollPage
            }

            Section("Watching") {
                SettingRow("Scan every") {
                    Choice(
                        AppSettings.POLL_CHOICES,
                        settings.pollIntervalMillis,
                        ::intervalLabel,
                        onSelect = { choice -> controller.updateSettings { it.copy(pollIntervalMillis = choice) } },
                    )
                }
                ToggleRow(
                    "Keep watching when closed",
                    settings.keepWatchingWhenClosed,
                    onChange = { on -> controller.updateSettings { it.copy(keepWatchingWhenClosed = on) } },
                    description =
                        "On a computer, Revenant stays in the tray. On a phone, it checks about every 15 minutes.",
                )
                services.startAtLogin?.let { startAtLogin ->
                    var enabled by remember { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(startAtLogin) { enabled = runCatching { startAtLogin.isEnabled() }.getOrNull() }
                    ToggleRow(
                        "Start at login",
                        enabled == true,
                        onChange = { on ->
                            scope.launch {
                                runCatching { startAtLogin.setEnabled(on) }
                                enabled = runCatching { startAtLogin.isEnabled() }.getOrNull()
                            }
                        },
                        enabled = enabled != null,
                    )
                }
            }

            Section("Notifications") {
                SettingRow("Notify me about") {
                    Choice(
                        NOTIFICATION_CHOICES,
                        settings.notifyMinimumSeverity,
                        ::notificationLabel,
                        onSelect = { choice ->
                            controller.updateSettings { it.copy(notifyMinimumSeverity = choice) }
                            if (choice != null) scope.launch { services.requestNotifications() }
                        },
                    )
                }
                if (settings.notifyMinimumSeverity != null && !services.notificationsAllowed()) {
                    Txt(
                        "Notifications are turned off for Revenant in the system settings.",
                        Type.Caption.copy(color = Palette.Candle),
                    )
                }
            }

            Section("What counts as a note") {
                Txt("File extensions", Type.Label)
                EditableSet(
                    values = policy.watchedExtensions.sorted(),
                    placeholder = "Add an extension, such as md",
                    onAdd = { raw ->
                        val value = raw.trim().removePrefix(".").lowercase()
                        if (value.isNotEmpty()) {
                            controller.updatePolicy { it.copy(watchedExtensions = it.watchedExtensions + value) }
                        }
                    },
                    onRemove = { value ->
                        controller.updatePolicy { it.copy(watchedExtensions = it.watchedExtensions - value) }
                    },
                )
                Txt("Ignored folders", Type.Label)
                EditableSet(
                    values = policy.ignoredDirectories.sorted(),
                    placeholder = "Add a folder name",
                    onAdd = { raw ->
                        val value = raw.trim()
                        if (value.isNotEmpty() && '/' !in value) {
                            controller.updatePolicy { it.copy(ignoredDirectories = it.ignoredDirectories + value) }
                        }
                    },
                    onRemove = { value ->
                        controller.updatePolicy { it.copy(ignoredDirectories = it.ignoredDirectories - value) }
                    },
                )
                Txt("Ignored files", Type.Label)
                if (policy.ignoredPaths.isEmpty()) {
                    Txt("None. Choose \"Stop watching this file\" on a finding to add one.", Type.Caption)
                }
                policy.ignoredPaths.sorted().forEach { path ->
                    IgnoredFileRow(path) { controller.updatePolicy { it.copy(ignoredPaths = it.ignoredPaths - path) } }
                }
            }

            Section("Detection") {
                ToggleRow(
                    "Markdown signals",
                    policy.markdownSignals,
                    onChange = { on -> controller.updatePolicy { it.copy(markdownSignals = on) } },
                    description =
                        "Reopened tasks, lost headings and front matter dates count as evidence in Markdown notes.",
                )
                SettingRow("Versions kept per file", description = "More history uses more disk.") {
                    Choice(REVISION_CHOICES, policy.revisionsPerFile, { it.toString() }, onSelect = { choice ->
                        controller.updatePolicy { it.copy(revisionsPerFile = choice) }
                    })
                }
                SettingRow("Largest file to watch") {
                    Choice(SIZE_CHOICES, policy.maxFileBytes, ::mebibytesLabel, onSelect = { choice ->
                        controller.updatePolicy { it.copy(maxFileBytes = choice) }
                    })
                }
            }

            Section("Canary") {
                ToggleRow(
                    "Canary file",
                    settings.canaryEnabled,
                    onChange = { on -> controller.updateSettings { it.copy(canaryEnabled = on, canaryAsked = true) } },
                    description =
                        "Each device updates its own counter in a small file. If a counter ever goes backwards, " +
                            "your sync tool served old data.",
                )
                Txt("This device's name", Type.Label)
                var label by remember(settings.deviceLabel) { mutableStateOf(settings.deviceLabel.orEmpty()) }
                TextInput(
                    value = label,
                    onValueChange = { label = it.replace('\n', ' ') },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = services.platformName,
                    label = "This device's name",
                    onDone = { controller.updateSettings { it.copy(deviceLabel = label.trim().ifEmpty { null }) } },
                    onFocusLost = {
                        controller.updateSettings { it.copy(deviceLabel = label.trim().ifEmpty { null }) }
                    },
                )
                ToggleRow(
                    "Use a visible folder",
                    !settings.canaryHidden,
                    onChange = { visible ->
                        val directory =
                            if (visible) AppSettings.VISIBLE_CANARY_DIRECTORY else AppSettings.HIDDEN_CANARY_DIRECTORY
                        controller.updateSettings { it.copy(canaryDirectory = directory) }
                    },
                    description =
                        "Some sync tools skip folders that start with a dot. Use this if the canary does not sync.",
                )
                Txt("Canary files live in \"${settings.canaryDirectory}\" inside your notes folder.", Type.Caption)
            }

            services.historyProtection?.let { protection ->
                Section("History protection") {
                    Txt(protection.explanation, Type.Caption)
                    var busy by remember { mutableStateOf(false) }
                    var outcome by remember { mutableStateOf<String?>(null) }
                    ActionButton(
                        if (protection.enabled) "Stop protecting history" else "Protect history with a passphrase",
                        onClick = {
                            busy = true
                            scope.launch {
                                outcome =
                                    runCatching {
                                        if (protection.enabled) protection.disable() else protection.enable()
                                    }.getOrElse { it.message ?: "That did not work." }
                                busy = false
                            }
                        },
                        enabled = !busy,
                    )
                    outcome?.let { Txt(it, Type.Caption) }
                }
            }

            About(services)
        }
    }
}

@Composable
private fun About(services: PlatformServices) {
    Section("About") {
        Txt("Revenant ${services.appVersion} on ${services.platformName}.", Type.Body)
        Txt("github.com/leoemaxie/revenant", Type.Code.copy(color = Palette.Faded))
        Txt("Local only. Nothing leaves this device.", Type.Caption)
    }
}

/** A set of values shown as removable chips, with a field to add one. */
@Composable
private fun EditableSet(
    values: List<String>,
    placeholder: String,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    WrapRow {
        values.forEach { value -> Chip(value, onRemove = { onRemove(value) }) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
        TextInput(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.weight(1f),
            placeholder = placeholder,
            onDone = {
                if (draft.isNotBlank()) onAdd(draft)
                draft = ""
            },
        )
        ActionButton(
            "Add",
            onClick = {
                if (draft.isNotBlank()) onAdd(draft)
                draft = ""
            },
            enabled = draft.isNotBlank(),
        )
    }
}

@Composable
private fun IgnoredFileRow(
    path: VaultPath,
    onRemove: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Txt(path.value, Type.Code, Modifier.weight(1f))
        ActionButton("Watch again", onClick = onRemove, kind = ButtonKind.QUIET)
    }
}
