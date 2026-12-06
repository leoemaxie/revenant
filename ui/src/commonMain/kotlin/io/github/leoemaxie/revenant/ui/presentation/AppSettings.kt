package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.text.splitLines

/**
 * User choices that are not part of detection, saved per vault.
 *
 * @property pollIntervalMillis how often the vault is scanned while the app runs.
 * @property notifyMinimumSeverity the lowest severity that triggers a notification, or null to
 * turn notifications off.
 * @property keepWatchingWhenClosed keep scanning in the tray (desktop) or in the background
 * (Android) when the window is closed.
 * @property canaryEnabled whether this device writes and reads canary files.
 * @property canaryAsked whether the user has answered the one time canary question.
 * @property canaryDirectory where canary files live, relative to the vault root.
 * @property canaryIntervalMillis the shortest time between two writes of this device's canary.
 * @property deviceLabel the name other devices see for this one, or null for the platform name.
 */
data class AppSettings(
    val pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MILLIS,
    val notifyMinimumSeverity: Severity? = Severity.MEDIUM,
    val keepWatchingWhenClosed: Boolean = true,
    val canaryEnabled: Boolean = false,
    val canaryAsked: Boolean = false,
    val canaryDirectory: String = HIDDEN_CANARY_DIRECTORY,
    val canaryIntervalMillis: Long = DEFAULT_CANARY_INTERVAL_MILLIS,
    val deviceLabel: String? = null,
) {
    /** True when the canary lives in a folder that starts with a dot. */
    val canaryHidden: Boolean get() = canaryDirectory.split('/').any { it.startsWith(".") }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MILLIS: Long = 4_000L
        const val DEFAULT_CANARY_INTERVAL_MILLIS: Long = 10 * 60_000L
        const val HIDDEN_CANARY_DIRECTORY: String = ".revenant/canary"
        const val VISIBLE_CANARY_DIRECTORY: String = "Revenant canary"

        /** Scan intervals offered in Settings. */
        val POLL_CHOICES: List<Long> = listOf(2_000L, 4_000L, 10_000L, 30_000L)
    }
}

/** Saves [AppSettings] as `key=value` lines, in the same style as the detection policy. */
object AppSettingsCodec {
    const val HEADER: String = "revenant-settings 1"
    private const val OFF = "off"

    /** Writes every field of [settings]. */
    fun encode(settings: AppSettings): String =
        buildString {
            append(HEADER).append('\n')
            append("pollIntervalMillis=").append(settings.pollIntervalMillis).append('\n')
            append("notifyMinimumSeverity=").append(settings.notifyMinimumSeverity?.name ?: OFF).append('\n')
            append("keepWatchingWhenClosed=").append(settings.keepWatchingWhenClosed).append('\n')
            append("canaryEnabled=").append(settings.canaryEnabled).append('\n')
            append("canaryAsked=").append(settings.canaryAsked).append('\n')
            append("canaryDirectory=").append(oneLine(settings.canaryDirectory)).append('\n')
            append("canaryIntervalMillis=").append(settings.canaryIntervalMillis).append('\n')
            settings.deviceLabel?.let { append("deviceLabel=").append(oneLine(it)).append('\n') }
        }

    /** Reads settings written by [encode]. Unknown keys are ignored and bad values keep the default. */
    fun decode(text: String): AppSettings {
        val lines = splitLines(text)
        if (lines.firstOrNull()?.trim() != HEADER) return AppSettings()
        val values =
            lines
                .drop(1)
                .filter { '=' in it }
                .associate { it.substringBefore('=').trim() to it.substringAfter('=') }
        val defaults = AppSettings()
        return AppSettings(
            pollIntervalMillis =
                values["pollIntervalMillis"]?.trim()?.toLongOrNull()?.takeIf { it >= MIN_POLL_MILLIS }
                    ?: defaults.pollIntervalMillis,
            notifyMinimumSeverity =
                when (val raw = values["notifyMinimumSeverity"]?.trim()) {
                    null -> defaults.notifyMinimumSeverity
                    OFF -> null
                    else -> Severity.entries.firstOrNull { it.name == raw } ?: defaults.notifyMinimumSeverity
                },
            keepWatchingWhenClosed = values["keepWatchingWhenClosed"].toBoolean(defaults.keepWatchingWhenClosed),
            canaryEnabled = values["canaryEnabled"].toBoolean(defaults.canaryEnabled),
            canaryAsked = values["canaryAsked"].toBoolean(defaults.canaryAsked),
            canaryDirectory =
                values["canaryDirectory"]?.trim()?.takeIf { it.isNotEmpty() && ".." !in it.split('/') }
                    ?: defaults.canaryDirectory,
            canaryIntervalMillis =
                values["canaryIntervalMillis"]?.trim()?.toLongOrNull()?.takeIf { it >= MIN_POLL_MILLIS }
                    ?: defaults.canaryIntervalMillis,
            deviceLabel = values["deviceLabel"]?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private const val MIN_POLL_MILLIS = 500L

    private fun oneLine(value: String): String = value.replace('\r', ' ').replace('\n', ' ')

    private fun String?.toBoolean(default: Boolean): Boolean =
        when (this?.trim()?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> default
        }
}
