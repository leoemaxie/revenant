package io.github.leoemaxie.revenant.core.text

/**
 * The outcome of merging two edits of the same base text.
 *
 * @property lines merged content. Conflicting regions are wrapped in conflict markers.
 * @property conflicts how many regions could not be merged automatically.
 */
data class MergeResult(
    val lines: List<String>,
    val conflicts: Int,
) {
    /** The merged content joined with `\n` and ending with a newline when not empty. */
    val text: String get() = if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n")
}

/**
 * A line based three way merge in the style of diff3.
 *
 * Lines kept unchanged by both sides act as anchors. Between two anchors, a region changed by only
 * one side takes that side's version; a region changed identically by both sides is taken once; a
 * region where both sides only inserted lines keeps both insertions; any other region changed by
 * both sides becomes a conflict that keeps both versions between markers.
 */
object ThreeWayMerge {
    const val MARKER_OURS: String = "<<<<<<< overwritten version"
    const val MARKER_SEPARATOR: String = "======="
    const val MARKER_THEIRS: String = ">>>>>>> incoming version"

    /**
     * Merges [ours] and [theirs], which were both derived from [base].
     *
     * In Revenant, [ours] is the content that was overwritten and [theirs] is the content that
     * replaced it, so a merge keeps the work from both devices.
     */
    fun merge(
        base: List<String>,
        ours: List<String>,
        theirs: List<String>,
    ): MergeResult {
        val toOurs = LineDiff.compute(base, ours).oldToNew
        val toTheirs = LineDiff.compute(base, theirs).oldToNew

        val result = ArrayList<String>()
        var conflicts = 0
        var lastBase = -1
        var lastOurs = -1
        var lastTheirs = -1

        fun mergeRegion(
            baseEnd: Int,
            oursEnd: Int,
            theirsEnd: Int,
        ) {
            val baseChunk = base.subList(lastBase + 1, baseEnd)
            val oursChunk = ours.subList(lastOurs + 1, oursEnd)
            val theirsChunk = theirs.subList(lastTheirs + 1, theirsEnd)
            when {
                oursChunk == theirsChunk -> {
                    result += oursChunk
                }

                oursChunk == baseChunk -> {
                    result += theirsChunk
                }

                theirsChunk == baseChunk -> {
                    result += oursChunk
                }

                // Both sides only inserted text here. Notes are usually appended to, so keeping
                // both insertions, overwritten text first, loses nothing and needs no review.
                baseChunk.isEmpty() -> {
                    result += oursChunk
                    result += theirsChunk
                }

                else -> {
                    conflicts++
                    result += MARKER_OURS
                    result += oursChunk
                    result += MARKER_SEPARATOR
                    result += theirsChunk
                    result += MARKER_THEIRS
                }
            }
        }

        for (baseIndex in base.indices) {
            val oursIndex = toOurs[baseIndex]
            val theirsIndex = toTheirs[baseIndex]
            if (oursIndex < 0 || theirsIndex < 0) continue
            mergeRegion(baseIndex, oursIndex, theirsIndex)
            result += base[baseIndex]
            lastBase = baseIndex
            lastOurs = oursIndex
            lastTheirs = theirsIndex
        }
        mergeRegion(base.size, ours.size, theirs.size)
        return MergeResult(result, conflicts)
    }
}
