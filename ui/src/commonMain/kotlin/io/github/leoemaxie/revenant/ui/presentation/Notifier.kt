package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.text.splitLines
import io.github.leoemaxie.revenant.ui.platform.Notice
import io.github.leoemaxie.revenant.ui.platform.SealedSnapshotException
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage

/** The shared rule for when and how to tell the user about new findings. Pure. */
object NoticeRules {
    private const val NAMES_IN_BODY = 3

    /**
     * The findings worth a notice: open, at or above [minimum], and not notified before. Nothing
     * when [minimum] is null, which means notifications are off.
     */
    fun select(
        findings: List<Finding>,
        minimum: Severity?,
        alreadyNotified: Set<String>,
    ): List<Finding> {
        if (minimum == null) return emptyList()
        return findings.filter {
            it.status == FindingStatus.OPEN && it.severity >= minimum && it.id !in alreadyNotified
        }
    }

    /** One notice for all of [findings], or null when there are none. */
    fun compose(findings: List<Finding>): Notice? =
        when (findings.size) {
            0 -> {
                null
            }

            1 -> {
                val finding = findings.single()
                Notice("Lost text in ${finding.path.fileName}", finding.kind.title, finding.id)
            }

            else -> {
                val names = findings.map { it.path.fileName }.distinct()
                val shown = names.take(NAMES_IN_BODY).joinToString(", ")
                val more = if (names.size > NAMES_IN_BODY) " and ${names.size - NAMES_IN_BODY} more" else ""
                Notice("${findings.size} notes may have lost text", shown + more, null)
            }
        }
}

/**
 * Sends at most one notice per scan and remembers which findings were notified, per vault, under
 * `notified:<vaultId>`, so a restart never repeats a notice.
 */
class Notifier(
    private val storage: SnapshotStorage,
    vaultId: String,
) {
    private val key = "notified:$vaultId"
    private var notified: ArrayDeque<String>? = null

    /**
     * Picks the findings to tell the user about from [candidates] and sends one notice through
     * [send]. [current] returns the finding as it is now, so one resolved in the meantime is skipped.
     */
    suspend fun afterScan(
        candidates: List<Finding>,
        minimum: Severity?,
        current: (String) -> Finding?,
        send: (Notice) -> Unit,
    ) {
        if (candidates.isEmpty() || minimum == null) return
        val remembered = load()
        val fresh = candidates.mapNotNull { current(it.id) }
        val chosen = NoticeRules.select(fresh, minimum, remembered.toSet())
        val notice = NoticeRules.compose(chosen) ?: return
        send(notice)
        chosen.forEach { remembered.addLast(it.id) }
        while (remembered.size > MAX_REMEMBERED) remembered.removeFirst()
        storage.save(key, remembered.joinToString("\n"))
    }

    private suspend fun load(): ArrayDeque<String> {
        notified?.let { return it }
        val saved =
            try {
                storage.load(key).orEmpty()
            } catch (_: SealedSnapshotException) {
                ""
            }
        return ArrayDeque(splitLines(saved).filter { it.isNotBlank() }).also { notified = it }
    }

    private companion object {
        const val MAX_REMEMBERED = 500
    }
}
