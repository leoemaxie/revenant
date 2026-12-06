package io.github.leoemaxie.revenant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.core.canary.CanaryState
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.stats.HealthSentences
import io.github.leoemaxie.revenant.core.stats.VaultStats
import io.github.leoemaxie.revenant.core.stats.WindowCounts
import io.github.leoemaxie.revenant.ui.components.Badge
import io.github.leoemaxie.revenant.ui.components.BarChart
import io.github.leoemaxie.revenant.ui.components.Divider
import io.github.leoemaxie.revenant.ui.components.Section
import io.github.leoemaxie.revenant.ui.components.Txt
import io.github.leoemaxie.revenant.ui.presentation.VaultController
import io.github.leoemaxie.revenant.ui.presentation.relativeTime
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

private val HealthMaxWidth = 720.dp
private val WEEKDAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private const val PERCENT = 100

/** Answers "is my sync healthy?" with plain numbers, one chart and the devices that write canaries. */
@Composable
fun HealthScreen(
    controller: VaultController,
    nowMillis: () -> Long,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsState()
    var stats by remember { mutableStateOf<VaultStats?>(null) }
    LaunchedEffect(state.findings, state.vaultLabel) { stats = controller.stats() }

    Column(modifier.fillMaxWidth()) {
        PageHeader("Health", "How often sync lost text in this folder, and when.", compact = true)
        Divider()
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = Spacing.L)
                .widthIn(max = HealthMaxWidth),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xl),
        ) {
            val current = stats
            if (state.vaultLabel == null || current == null) {
                EmptyDetail("Choose a folder to see how healthy its sync is.")
                return@Column
            }
            Section("Summary") {
                Txt(HealthSentences.summary(current), Type.Body)
                HealthSentences.pattern(current)?.let { Txt(it, Type.Body) }
                Txt("${current.open} open hauntings.", Type.Caption)
            }
            Section("Last 30 days by weekday") {
                BarChart(
                    values = current.byWeekday,
                    labels = WEEKDAY_SHORT,
                    description =
                        WEEKDAY_SHORT.zip(current.byWeekday).joinToString(", ") { (day, count) -> "$day $count" },
                )
            }
            Section("By kind") {
                KindTable("Last 7 days", current.last7Days)
                KindTable("Last 30 days", current.last30Days)
            }
            if (current.falseAlarmRate.isNotEmpty()) {
                Section("False alarms") {
                    Txt(
                        "The share of findings you marked as a false alarm. It shows which rules need tuning.",
                        Type.Caption,
                    )
                    current.falseAlarmRate.forEach { (kind, rate) ->
                        val total = current.allTimeByKind[kind] ?: 0L
                        Txt("${kind.title}: ${(rate * PERCENT).toInt()}% of $total", Type.Body)
                    }
                }
            }
            Section("Devices") {
                if (state.devices.isEmpty()) {
                    val hint =
                        if (state.settings.canaryEnabled) {
                            "No canary seen yet. It appears after the next scan."
                        } else {
                            "Turn on the canary in Settings to see every device that syncs this folder."
                        }
                    Txt(hint, Type.Caption)
                }
                state.devices.forEach { DeviceRow(it, nowMillis()) }
            }
        }
    }
}

@Composable
private fun KindTable(
    title: String,
    counts: WindowCounts,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        Txt("$title: ${counts.total}", Type.Label)
        FindingKind.entries.forEach { kind ->
            val count = counts.byKind[kind] ?: 0
            if (count > 0) Txt("${kind.title}: $count", Type.Body)
        }
    }
}

@Composable
private fun DeviceRow(
    device: CanaryState,
    nowMillis: Long,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            Txt(device.label, Type.Label)
            Txt(
                "Last heard ${relativeTime(device.lastSeenAtMillis, nowMillis)}. Counter ${device.lastCounterSeen}.",
                Type.Caption,
            )
        }
        if (device.reportedBelow != null) Badge("Rolled back", Palette.Blood) else Badge("Healthy", Palette.Ectoplasm)
    }
}
