package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.text.LineDiff
import io.github.leoemaxie.revenant.core.text.Markdown
import io.github.leoemaxie.revenant.core.text.isMeaningful
import io.github.leoemaxie.revenant.core.text.multisetMinus
import io.github.leoemaxie.revenant.core.text.similarity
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
     * What the detector learned about one change.
     *
     * @property finding the finding, or null for an ordinary edit.
     * @property addedLines meaningful lines the change added, used to recognise text moved between
     * notes in the same scan.
     */
    class Inspection(
        val finding: Finding?,
        val addedLines: List<String>,
    )

    /**
     * Inspects [incoming], the newest content of a file, against [history], its earlier revisions
     * ordered from oldest to newest.
     *
     * @return a finding when content was lost in a suspicious way, or null for an ordinary edit.
     */
    fun inspect(
        history: List<Revision>,
        incoming: Revision,
    ): Finding? = examine(history, incoming).finding

    /** Like [inspect], and also returns the lines the change added. */
    fun examine(
        history: List<Revision>,
        incoming: Revision,
    ): Inspection {
        require(history.isNotEmpty()) { "Detection needs at least one earlier revision" }
        val latest = history.last()
        require(latest.path == incoming.path) { "History and incoming revision must be the same file" }
        if (incoming.hash == latest.hash) return Inspection(null, emptyList())

        val latestLines = splitLines(latest.text)
        val incomingLines = splitLines(incoming.text)
        val diff = LineDiff.compute(latestLines, incomingLines)
        val lost = diff.removed.filter { it.isMeaningful() }
        val added = diff.added.filter { it.isMeaningful() }
        val latestMeaningful = latestLines.count { it.isMeaningful() }
        val emptied = latestMeaningful > 0 && incomingLines.none { it.isMeaningful() }

        if (lost.size < policy.minLostLines && !emptied) return Inspection(null, added)

        val olderMatch = findOlderMatch(history, incoming)
        val clock = clockWentBackwards(latest, incoming)
        val erased = recentEditErased(history, incomingLines)
        val mass = if (emptied) null else massDeletion(lost.size, added.size, latestMeaningful)
        val resembles = if (olderMatch == null && !emptied) resemblance(history, incomingLines, latestLines) else null

        val markdown = policy.markdownSignals && Markdown.appliesTo(incoming.path)
        val reopened =
            if (markdown) {
                Markdown.reopenedTasks(latestLines, incomingLines).takeIf { it > 0 }?.let { Signal.TasksReopened(it) }
            } else {
                null
            }
        val headings =
            if (markdown) {
                Markdown
                    .lostHeadings(latestLines, incomingLines)
                    .takeIf { it.isNotEmpty() }
                    ?.let { lostHeadings -> Signal.HeadingsLost(lostHeadings.map { it.text }) }
            } else {
                null
            }
        val frontMatter =
            if (markdown) {
                Markdown
                    .dateWentBack(
                        latestLines,
                        incomingLines,
                    )?.let { Signal.FrontMatterDateWentBack(it.key, it.from, it.to) }
            } else {
                null
            }

        val signals =
            listOfNotNull(
                olderMatch?.let { Signal.MatchesOlderRevision(history[it].id, history.lastIndex - it) },
                frontMatter,
                clock,
                erased,
                resembles?.signal,
                if (emptied) Signal.Emptied else null,
                mass,
                reopened,
                headings,
            )

        val rule =
            when {
                emptied -> FindingKind.EMPTIED to Severity.HIGH
                olderMatch != null -> FindingKind.RESURRECTED to Severity.HIGH
                frontMatter != null -> FindingKind.RESURRECTED to Severity.MEDIUM
                erased != null && added.isNotEmpty() -> FindingKind.LOST_UPDATE to Severity.HIGH
                erased != null -> FindingKind.RESURRECTED to Severity.MEDIUM
                resembles != null -> FindingKind.RESURRECTED to Severity.MEDIUM
                clock != null -> FindingKind.RESURRECTED to Severity.MEDIUM
                mass != null -> FindingKind.MASS_DELETION to Severity.MEDIUM
                else -> null
            }
        val (kind, severity) =
            when {
                rule != null -> {
                    val structureLost = reopened != null || headings != null
                    rule.first to (if (structureLost) rule.second.raised() else rule.second)
                }

                reopened != null && reopened.count >= MIN_REOPENED_TASKS -> {
                    FindingKind.RESURRECTED to Severity.LOW
                }

                else -> {
                    return Inspection(null, added)
                }
            }

        val base =
            when {
                olderMatch != null -> history[olderMatch]
                resembles != null -> history[resembles.index]
                history.size >= 2 -> history[history.lastIndex - 1]
                else -> null
            }

        val finding =
            Finding(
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
        return Inspection(finding, added)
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

    private class Resemblance(
        val index: Int,
        val signal: Signal.ResemblesOlderRevision,
    )

    /**
     * Finds an older revision that the incoming content is almost identical to, and more similar
     * to than to the latest revision. Compares at most [DetectionPolicy.resemblanceLookback]
     * revisions, newest first, so a tie goes to the newer one.
     */
    private fun resemblance(
        history: List<Revision>,
        incomingLines: List<String>,
        latestLines: List<String>,
    ): Resemblance? {
        if (history.size < 2 || policy.resemblanceLookback == 0) return null
        val toLatest = similarity(incomingLines, latestLines) ?: return null
        var bestIndex = -1
        var bestScore = -1.0
        val stop = maxOf(0, history.lastIndex - policy.resemblanceLookback)
        for (index in history.lastIndex - 1 downTo stop) {
            val score = similarity(splitLines(history[index].text), incomingLines) ?: continue
            if (score > bestScore) {
                bestScore = score
                bestIndex = index
            }
        }
        if (bestIndex < 0) return null
        val similarEnough = bestScore + EPSILON >= policy.resemblanceRatio
        val closerThanLatest = bestScore - toLatest + EPSILON >= policy.resemblanceMargin
        if (!similarEnough || !closerThanLatest) return null
        val percent = (bestScore * PERCENT + EPSILON).toInt()
        return Resemblance(
            bestIndex,
            Signal.ResemblesOlderRevision(history[bestIndex].id, history.lastIndex - bestIndex, percent),
        )
    }

    private companion object {
        const val MIN_REOPENED_TASKS = 2
        const val EPSILON = 1e-9
        const val PERCENT = 100
    }
}
