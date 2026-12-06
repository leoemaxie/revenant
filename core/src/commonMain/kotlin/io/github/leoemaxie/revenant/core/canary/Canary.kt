package io.github.leoemaxie.revenant.core.canary

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.text.splitLines

/**
 * One device's canary as read from the vault.
 *
 * @property counter a number the device only ever increases.
 * @property writtenAtMillis the writer's clock when it wrote the file. Informational only: clocks
 * differ across devices, so detection never compares it across devices.
 */
data class CanaryRecord(
    val deviceId: String,
    val label: String,
    val counter: Long,
    val writtenAtMillis: Long,
)

/**
 * The canary file format, one file per device at `<canaryDirectory>/<deviceId>.txt`:
 *
 * ```
 * revenant-canary 1
 * device: 3f9a1c22b7e04d18
 * label: Laptop
 * counter: 1842
 * written: 1796467200000
 * ```
 */
object CanaryFormat {
    const val HEADER: String = "revenant-canary 1"

    private const val DEVICE = "device"
    private const val LABEL = "label"
    private const val COUNTER = "counter"
    private const val WRITTEN = "written"
    private val KEYS = setOf(DEVICE, LABEL, COUNTER, WRITTEN)
    private const val DEVICE_ID_LENGTH = 16
    private const val MAX_LABEL_LENGTH = 64
    private const val FALLBACK_LABEL = "Unnamed device"

    /** The file name a device writes its canary to. */
    fun fileName(deviceId: String): String = "$deviceId.txt"

    /** True when [id] is 16 lower case hexadecimal characters. */
    fun isValidDeviceId(id: String): Boolean =
        id.length == DEVICE_ID_LENGTH && id.all { it in '0'..'9' || it in 'a'..'f' }

    /** [label] on one line, trimmed and shortened, or a neutral fallback when it is blank. */
    fun cleanLabel(label: String): String =
        label
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
            .take(MAX_LABEL_LENGTH)
            .ifEmpty { FALLBACK_LABEL }

    /** Writes [record] in the canary format. */
    fun format(record: CanaryRecord): String =
        buildString {
            append(HEADER).append('\n')
            append(DEVICE).append(": ").append(record.deviceId).append('\n')
            append(LABEL).append(": ").append(cleanLabel(record.label)).append('\n')
            append(COUNTER).append(": ").append(record.counter).append('\n')
            append(WRITTEN).append(": ").append(record.writtenAtMillis).append('\n')
        }

    /** Reads a canary file. Returns null for anything malformed, including unknown or repeated keys. */
    fun parse(text: String): CanaryRecord? {
        val lines = splitLines(text).map { it.trimEnd() }.dropLastWhile { it.isEmpty() }
        if (lines.firstOrNull() != HEADER) return null
        val values = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) return null
            val key = line.substring(0, colon).trim()
            if (key !in KEYS || key in values) return null
            values[key] = line.substring(colon + 1).trim()
        }
        val deviceId = values[DEVICE]?.takeIf(::isValidDeviceId) ?: return null
        val label = values[LABEL] ?: return null
        val counter = values[COUNTER]?.toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val written = values[WRITTEN]?.toLongOrNull() ?: return null
        return CanaryRecord(deviceId, cleanLabel(label), counter, written)
    }
}

/**
 * What Revenant remembers about one device's canary. Persisted as `CANARY` records.
 *
 * @property highestCounter the highest counter seen, or for this device the last counter written.
 * @property lastCounterSeen the counter in the file at the last observation.
 * @property lastSeenAtMillis this device's clock when the canary was last read.
 * @property lastWrittenAtMillis for this device, when it last wrote its canary; for other devices,
 * the `written` value in their file.
 * @property reportedBelow the lowest counter already reported as a rollback, so the same drop is
 * reported once. Cleared when the counter climbs above [highestCounter] again.
 */
data class CanaryState(
    val deviceId: String,
    val label: String,
    val highestCounter: Long,
    val lastCounterSeen: Long,
    val lastSeenAtMillis: Long,
    val lastWrittenAtMillis: Long?,
    val reportedBelow: Long?,
)

/**
 * The result of reading every canary in the vault.
 *
 * @property malformed canary files that could not be parsed. They produce no finding.
 */
data class CanaryReport(
    val findings: List<Finding>,
    val devices: List<CanaryState>,
    val malformed: List<VaultPath>,
)

/**
 * Compares canaries read from the vault with what was seen before. A counter only ever goes up,
 * so a lower value means the sync tool delivered an older copy of the file: a rollback.
 *
 * Pure and deterministic. Platform code reads and writes the canary files.
 */
class CanaryLedger(
    states: Collection<CanaryState>,
) {
    private val states = LinkedHashMap<String, CanaryState>()
    private var pendingOwn: PendingOwnWrite? = null

    private class PendingOwnWrite(
        val deviceId: String,
        val previous: CanaryState?,
    )

    init {
        states.forEach { this.states[it.deviceId] = it }
    }

    /** Compares freshly read canaries with what was seen before. */
    fun observe(
        files: List<ObservedFile>,
        ownDeviceId: String,
        nowMillis: Long,
    ): CanaryReport {
        val findings = ArrayList<Finding>()
        val malformed = ArrayList<VaultPath>()
        for (file in files.sortedBy { it.path }) {
            val record = decode(file.bytes)?.let(CanaryFormat::parse)
            if (record == null) {
                malformed += file.path
                continue
            }
            val own = record.deviceId == ownDeviceId
            val known = states[record.deviceId]
            if (known == null) {
                states[record.deviceId] =
                    CanaryState(
                        deviceId = record.deviceId,
                        label = record.label,
                        highestCounter = record.counter,
                        lastCounterSeen = record.counter,
                        lastSeenAtMillis = nowMillis,
                        lastWrittenAtMillis = record.writtenAtMillis,
                        reportedBelow = null,
                    )
                continue
            }
            var next =
                known.copy(
                    label = record.label,
                    lastCounterSeen = record.counter,
                    lastSeenAtMillis = nowMillis,
                    lastWrittenAtMillis = if (own) known.lastWrittenAtMillis else record.writtenAtMillis,
                )
            val dropped = record.counter < known.highestCounter
            val alreadyReported = known.reportedBelow != null && known.reportedBelow <= record.counter
            when {
                dropped && !alreadyReported -> {
                    findings += rollbackFinding(file.path, known, record, own, nowMillis)
                    next = next.copy(reportedBelow = record.counter)
                }

                record.counter > known.highestCounter -> {
                    next = next.copy(highestCounter = record.counter, reportedBelow = null)
                }

                record.counter == known.highestCounter -> {
                    next = next.copy(reportedBelow = null)
                }
            }
            states[record.deviceId] = next
        }
        return CanaryReport(findings, states(), malformed)
    }

    /**
     * The canary text this device should write next, or null if it wrote less than
     * [intervalMillis] ago. Writing more often creates sync traffic on every device.
     *
     * Calling this records the new counter as written. If the platform then fails to write the
     * file, call [cancelOwnWrite] so the next read does not look like a rollback.
     */
    fun nextOwnCanary(
        ownDeviceId: String,
        label: String,
        nowMillis: Long,
        intervalMillis: Long,
    ): String? {
        val known = states[ownDeviceId]
        val last = known?.lastWrittenAtMillis
        if (known != null && last != null && nowMillis >= last && nowMillis - last < intervalMillis) return null
        val counter = (known?.highestCounter ?: 0L) + 1
        val cleanLabel = CanaryFormat.cleanLabel(label)
        pendingOwn = PendingOwnWrite(ownDeviceId, known)
        states[ownDeviceId] =
            CanaryState(
                deviceId = ownDeviceId,
                label = cleanLabel,
                highestCounter = counter,
                lastCounterSeen = counter,
                lastSeenAtMillis = known?.lastSeenAtMillis ?: nowMillis,
                lastWrittenAtMillis = nowMillis,
                reportedBelow = null,
            )
        return CanaryFormat.format(CanaryRecord(ownDeviceId, cleanLabel, counter, nowMillis))
    }

    /** Undoes the last [nextOwnCanary] for [ownDeviceId] after the write failed. */
    fun cancelOwnWrite(ownDeviceId: String) {
        val pending = pendingOwn?.takeIf { it.deviceId == ownDeviceId } ?: return
        if (pending.previous == null) states.remove(ownDeviceId) else states[ownDeviceId] = pending.previous
        pendingOwn = null
    }

    /** Every known device, sorted by label. */
    fun states(): List<CanaryState> = states.values.sortedWith(compareBy({ it.label }, { it.deviceId }))

    private fun decode(bytes: ByteArray): String? =
        try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        }

    private fun rollbackFinding(
        path: VaultPath,
        known: CanaryState,
        record: CanaryRecord,
        own: Boolean,
        nowMillis: Long,
    ): Finding =
        Finding(
            id = "${path.value}#rollback-${record.counter}-$nowMillis",
            path = path,
            kind = FindingKind.SYNC_ROLLBACK,
            severity = if (own) Severity.HIGH else Severity.MEDIUM,
            detectedAtMillis = nowMillis,
            overwrittenRevisionId = "canary-${known.highestCounter}",
            incomingRevisionId = "canary-${record.counter}",
            baseRevisionId = null,
            signals =
                listOf(
                    Signal.CanaryWentBackwards(record.deviceId, record.label, known.highestCounter, record.counter),
                ),
            lostLines = emptyList(),
        )
}
