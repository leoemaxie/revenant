package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.text.LineDiff
import io.github.leoemaxie.revenant.core.text.isMeaningful
import io.github.leoemaxie.revenant.core.text.multisetMinus
import io.github.leoemaxie.revenant.core.text.splitLines

/**
 * Decides whether a change to a file looks like silent data loss.
 *
 * The detector is a pure function of a file's known history and its new content. It gathers
 * [Signal]s, each a plain fact about the change, then classifies them with fixed rules. The full
 * rule table is documented in `docs/detection.md`.
 */
class OverwriteDetector(
    private val policy: DetectionPolicy = DetectionPolicy(),
) {
    /**
     * Inspects [incoming], the newest content of a file, against [history], its earlier revisions
     * ordered from oldest to newest.
     *
     * @return a finding when content was lost in a suspicious way, or null for an ordinary edit.
     */
    fun inspect(
        history: List<Revision>,
        incoming: Revision,
    ): Finding? {
        require(history.isNotEmpty()) { "Detection needs at least one earlier revision" }
        val latest = history.last()
        require(latest.path == incoming.path) { "History and incoming revision must be the same file" }
        if (incoming.hash == latest.hash) return null

        val latestLines = splitLines(latest.text)
        val incomingLines = splitLines(incoming.text)
        val diff = LineDiff.compute(latestLines, incomingLines)
        val lost = diff.removed.filter { it.isMeaningful() }
        val added = diff.added.filter { it.isMeaningful() }
        val latestMeaningful = latestLines.count { it.isMeaningful() }
        val emptied = latestMeaningful > 0 && incomingLines.none { it.isMeaningful() }

        if (lost.size < policy.minLostLines && !emptied) return null

        val olderMatch = findOlderMatch(history, incoming)
        val clock = clockWentBackwards(latest, incoming)
        val erased = recentEditErased(history, incomingLines)
        val mass = if (emptied) null else massDeletion(lost.size, added.size, latestMeaningful)

        val signals =
            listOfNotNull(
                olderMatch?.let { Signal.MatchesOlderRevision(history[it].id, history.lastIndex - it) },
                clock,
                erased,
                if (emptied) Signal.Emptied else null,
                mass,
            )

        val (kind, severity) =
            when {
                emptied -> FindingKind.EMPTIED to Severity.HIGH
                olderMatch != null -> FindingKind.RESURRECTED to Severity.HIGH
                erased != null && added.isNotEmpty() -> FindingKind.LOST_UPDATE to Severity.HIGH
                erased != null -> FindingKind.RESURRECTED to Severity.MEDIUM
                clock != null -> FindingKind.RESURRECTED to Severity.MEDIUM
                mass != null -> FindingKind.MASS_DELETION to Severity.MEDIUM
                else -> return null
            }

        val base =
            when {
                olderMatch != null -> history[olderMatch]
                history.size >= 2 -> history[history.lastIndex - 1]
                else -> null
            }

        return Finding(
            id = "${incoming.path.value}#${incoming.id}",
            path = incoming.path,
            kind = kind,
            severity = severity,
            detectedAtMillis = incoming.observedAtMillis,
            overwrittenRevisionId = latest.id,
            incomingRevisionId = incoming.id,
            baseRevisionId = base?.id,
            signals = signals,
            lostLines = if (emptied) latestLines.filter { it.isMeaningful() } else lost,
        )
    }

    /** Index of the most recent revision before the latest one with identical content. */
    private fun findOlderMatch(
        history: List<Revision>,
        incoming: Revision,
    ): Int? = history.subList(0, history.lastIndex).indexOfLast { it.hash == incoming.hash }.takeIf { it >= 0 }

    private fun clockWentBackwards(
        latest: Revision,
        incoming: Revision,
    ): Signal.ClockWentBackwards? {
        val delta = latest.modifiedAtMillis - incoming.modifiedAtMillis
        return if (delta > 0) Signal.ClockWentBackwards(delta) else null
    }

    /** Checks whether the lines added by the most recent edit have disappeared again. */
    private fun recentEditErased(
        history: List<Revision>,
        incomingLines: List<String>,
    ): Signal.RecentEditErased? {
        if (history.size < 2) return null
        val previous = splitLines(history[history.lastIndex - 1].text)
        val latest = splitLines(history.last().text)
        val latestEditAdded = LineDiff.compute(previous, latest).added.filter { it.isMeaningful() }
        if (latestEditAdded.isEmpty()) return null
        val erased = multisetMinus(latestEditAdded, incomingLines).size
        val ratio = erased.toDouble() / latestEditAdded.size
        return if (erased >= policy.minLostLines && ratio >= policy.recentEditErasedRatio) {
            Signal.RecentEditErased(erased, latestEditAdded.size)
        } else {
            null
        }
    }

    private fun massDeletion(
        lostCount: Int,
        addedCount: Int,
        previousCount: Int,
    ): Signal.MassDeletion? {
        if (previousCount == 0) return null
        val largeShare = lostCount >= previousCount * policy.massDeletionRatio
        val littleAdded = addedCount <= lostCount * policy.massDeletionMaxAddedRatio
        return if (largeShare && littleAdded) Signal.MassDeletion(lostCount, previousCount) else null
    }
}
