package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.text.splitLines

/**
 * Saves a [DetectionPolicy] as small, readable text and reads it back.
 *
 * Format: a `revenant-policy 1` header, then one `key=value` line per field. Sets are comma
 * separated; a comma, backslash or newline inside a value is written as `\,`, `\\` or `\n`.
 * Unknown keys are ignored, so an older app can read a newer file. Missing keys keep their
 * defaults. Invalid values fall back to the default and are listed in [Decoded.warnings].
 */
object PolicyCodec {
    const val HEADER: String = "revenant-policy 1"

    /**
     * A decoded policy and plain sentences about anything that could not be used.
     */
    data class Decoded(
        val policy: DetectionPolicy,
        val warnings: List<String>,
    )

    private const val WATCHED_EXTENSIONS = "watchedExtensions"
    private const val IGNORED_DIRECTORIES = "ignoredDirectories"
    private const val IGNORED_PATHS = "ignoredPaths"
    private const val MAX_FILE_BYTES = "maxFileBytes"
    private const val REVISIONS_PER_FILE = "revisionsPerFile"
    private const val MIN_LOST_LINES = "minLostLines"
    private const val RECENT_EDIT_ERASED_RATIO = "recentEditErasedRatio"
    private const val MASS_DELETION_RATIO = "massDeletionRatio"
    private const val MASS_DELETION_MAX_ADDED_RATIO = "massDeletionMaxAddedRatio"
    private const val EXPECTATION_TTL_SCANS = "expectationTtlScans"
    private const val MARKDOWN_SIGNALS = "markdownSignals"
    private const val MOVED_TEXT_RATIO = "movedTextRatio"
    private const val RESEMBLANCE_LOOKBACK = "resemblanceLookback"
    private const val RESEMBLANCE_RATIO = "resemblanceRatio"
    private const val RESEMBLANCE_MARGIN = "resemblanceMargin"
    private const val FULL_READ_EVERY = "fullReadEvery"

    /** Writes every field of [policy]. */
    fun encode(policy: DetectionPolicy): String =
        buildString {
            append(HEADER).append('\n')
            line(WATCHED_EXTENSIONS, joinSet(policy.watchedExtensions.sorted()))
            line(IGNORED_DIRECTORIES, joinSet(policy.ignoredDirectories.sorted()))
            line(IGNORED_PATHS, joinSet(policy.ignoredPaths.map { it.value }.sorted()))
            line(MAX_FILE_BYTES, policy.maxFileBytes.toString())
            line(REVISIONS_PER_FILE, policy.revisionsPerFile.toString())
            line(MIN_LOST_LINES, policy.minLostLines.toString())
            line(RECENT_EDIT_ERASED_RATIO, policy.recentEditErasedRatio.toString())
            line(MASS_DELETION_RATIO, policy.massDeletionRatio.toString())
            line(MASS_DELETION_MAX_ADDED_RATIO, policy.massDeletionMaxAddedRatio.toString())
            line(EXPECTATION_TTL_SCANS, policy.expectationTtlScans.toString())
            line(MARKDOWN_SIGNALS, policy.markdownSignals.toString())
            line(MOVED_TEXT_RATIO, policy.movedTextRatio.toString())
            line(RESEMBLANCE_LOOKBACK, policy.resemblanceLookback.toString())
            line(RESEMBLANCE_RATIO, policy.resemblanceRatio.toString())
            line(RESEMBLANCE_MARGIN, policy.resemblanceMargin.toString())
            line(FULL_READ_EVERY, policy.fullReadEvery.toString())
        }

    /** Reads a policy written by [encode]. Never throws; problems become warnings and defaults. */
    fun decode(text: String): Decoded {
        val defaults = DetectionPolicy()
        val warnings = ArrayList<String>()
        val lines = splitLines(text)
        if (lines.firstOrNull()?.trim() != HEADER) {
            warnings += "Detection settings had no '$HEADER' header, so the defaults were used."
            return Decoded(defaults, warnings)
        }
        val values = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val equals = line.indexOf('=')
            if (equals <= 0) {
                warnings += "Ignored a settings line without '=': $line"
                continue
            }
            values[line.substring(0, equals).trim()] = line.substring(equals + 1)
        }

        fun <T> read(
            key: String,
            default: T,
            parse: (String) -> T?,
            valid: (T) -> Boolean = { true },
        ): T {
            val raw = values[key] ?: return default
            val parsed = parse(raw)
            if (parsed == null || !valid(parsed)) {
                warnings += "The value '$raw' for $key is not valid, so the default was used."
                return default
            }
            return parsed
        }

        fun ratio(
            key: String,
            default: Double,
        ): Double = read(key, default, { it.trim().toDoubleOrNull() }) { it in 0.0..1.0 }

        val policy =
            DetectionPolicy(
                watchedExtensions =
                    read(WATCHED_EXTENSIONS, defaults.watchedExtensions, { raw ->
                        splitSet(raw).map { it.trim().removePrefix(".").lowercase() }.filter { it.isNotEmpty() }.toSet()
                    }),
                ignoredDirectories =
                    read(IGNORED_DIRECTORIES, defaults.ignoredDirectories, { raw ->
                        splitSet(raw).filter { it.isNotBlank() }.toSet()
                    }),
                ignoredPaths = read(IGNORED_PATHS, defaults.ignoredPaths, ::parsePaths),
                maxFileBytes = read(MAX_FILE_BYTES, defaults.maxFileBytes, { it.trim().toIntOrNull() }) { it > 0 },
                revisionsPerFile =
                    read(REVISIONS_PER_FILE, defaults.revisionsPerFile, { it.trim().toIntOrNull() }) {
                        it >=
                            2
                    },
                minLostLines = read(MIN_LOST_LINES, defaults.minLostLines, { it.trim().toIntOrNull() }) { it >= 1 },
                recentEditErasedRatio = ratio(RECENT_EDIT_ERASED_RATIO, defaults.recentEditErasedRatio),
                massDeletionRatio = ratio(MASS_DELETION_RATIO, defaults.massDeletionRatio),
                massDeletionMaxAddedRatio =
                    read(
                        MASS_DELETION_MAX_ADDED_RATIO,
                        defaults.massDeletionMaxAddedRatio,
                        { it.trim().toDoubleOrNull() },
                    ) {
                        it >= 0.0
                    },
                expectationTtlScans =
                    read(EXPECTATION_TTL_SCANS, defaults.expectationTtlScans, { it.trim().toIntOrNull() }) { it >= 1 },
                markdownSignals = read(MARKDOWN_SIGNALS, defaults.markdownSignals, ::parseBoolean),
                movedTextRatio = ratio(MOVED_TEXT_RATIO, defaults.movedTextRatio),
                resemblanceLookback =
                    read(RESEMBLANCE_LOOKBACK, defaults.resemblanceLookback, { it.trim().toIntOrNull() }) { it >= 0 },
                resemblanceRatio = ratio(RESEMBLANCE_RATIO, defaults.resemblanceRatio),
                resemblanceMargin = ratio(RESEMBLANCE_MARGIN, defaults.resemblanceMargin),
                fullReadEvery = read(FULL_READ_EVERY, defaults.fullReadEvery, { it.trim().toIntOrNull() }) { it >= 1 },
            )
        return Decoded(policy, warnings)
    }

    private fun StringBuilder.line(
        key: String,
        value: String,
    ) {
        append(key).append('=').append(value).append('\n')
    }

    private fun parseBoolean(raw: String): Boolean? =
        when (raw.trim().lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }

    private fun parsePaths(raw: String): Set<VaultPath>? =
        try {
            splitSet(raw).filter { it.isNotBlank() }.map { VaultPath.of(it) }.toSet()
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun joinSet(values: List<String>): String =
        values.joinToString(",") { value ->
            buildString {
                for (char in value) {
                    when (char) {
                        '\\' -> append("\\\\")
                        ',' -> append("\\,")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        else -> append(char)
                    }
                }
            }
        }

    private fun splitSet(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        val current = StringBuilder()
        var index = 0
        while (index < raw.length) {
            val char = raw[index]
            when {
                char == '\\' && index + 1 < raw.length -> {
                    when (val next = raw[index + 1]) {
                        'n' -> current.append('\n')
                        'r' -> current.append('\r')
                        else -> current.append(next)
                    }
                    index += 2
                    continue
                }

                char == ',' -> {
                    out += current.toString()
                    current.clear()
                }

                else -> {
                    current.append(char)
                }
            }
            index++
        }
        out += current.toString()
        return out
    }
}
