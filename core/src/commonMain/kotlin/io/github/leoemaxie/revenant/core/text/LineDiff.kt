package io.github.leoemaxie.revenant.core.text

/** One step of an edit script that turns an old list of lines into a new one. */
sealed interface Edit {
    /** The line at [oldIndex] is unchanged and appears at [newIndex]. */
    data class Keep(
        val oldIndex: Int,
        val newIndex: Int,
    ) : Edit

    /** The line at [oldIndex] was removed. */
    data class Delete(
        val oldIndex: Int,
    ) : Edit

    /** The line at [newIndex] was added. */
    data class Insert(
        val newIndex: Int,
    ) : Edit
}

/**
 * The result of comparing two versions of a file line by line.
 *
 * @property edits a shortest edit script, in order.
 * @property exact false when the inputs were too different to diff precisely within the budget, in
 * which case the script deletes every old line and inserts every new line.
 */
class LineDiff(
    val old: List<String>,
    val new: List<String>,
    val edits: List<Edit>,
    val exact: Boolean,
) {
    /** Lines from [old] that are not in [new], in their original order. */
    val removed: List<String> by lazy { edits.filterIsInstance<Edit.Delete>().map { old[it.oldIndex] } }

    /** Lines from [new] that were not in [old], in their new order. */
    val added: List<String> by lazy { edits.filterIsInstance<Edit.Insert>().map { new[it.newIndex] } }

    /** For each index of [old], the matching index in [new], or -1 when the line was removed. */
    val oldToNew: IntArray by lazy {
        IntArray(old.size) { -1 }.also { map ->
            edits.forEach { if (it is Edit.Keep) map[it.oldIndex] = it.newIndex }
        }
    }

    /** True when both versions are identical. */
    val isUnchanged: Boolean get() = edits.all { it is Edit.Keep }

    companion object {
        /**
         * Default budget for the edit distance. Beyond it the comparison falls back to a coarse
         * replace, which keeps memory bounded for very different large files.
         */
        const val DEFAULT_MAX_EDIT_DISTANCE: Int = 4_000

        /**
         * Computes a shortest edit script with the Myers O(ND) algorithm.
         *
         * Memory grows with the edit distance D times the combined length, so [maxEditDistance]
         * caps it. Files that differ by more than the cap get an inexact, coarse result.
         */
        fun compute(
            old: List<String>,
            new: List<String>,
            maxEditDistance: Int = DEFAULT_MAX_EDIT_DISTANCE,
        ): LineDiff {
            val edits = myers(old, new, maxEditDistance)
            return if (edits != null) {
                LineDiff(old, new, edits, exact = true)
            } else {
                val coarse = old.indices.map { Edit.Delete(it) } + new.indices.map { Edit.Insert(it) }
                LineDiff(old, new, coarse, exact = false)
            }
        }

        private fun myers(
            a: List<String>,
            b: List<String>,
            maxEditDistance: Int,
        ): List<Edit>? {
            val n = a.size
            val m = b.size
            val max = n + m
            if (max == 0) return emptyList()
            val offset = max
            val v = IntArray(2 * max + 2)
            val trace = ArrayList<IntArray>()

            for (d in 0..minOf(max, maxEditDistance)) {
                trace += v.copyOf()
                for (k in -d..d step 2) {
                    var x =
                        if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) {
                            v[offset + k + 1]
                        } else {
                            v[offset + k - 1] + 1
                        }
                    var y = x - k
                    while (x < n && y < m && a[x] == b[y]) {
                        x++
                        y++
                    }
                    v[offset + k] = x
                    if (x >= n && y >= m) return backtrack(trace, n, m, offset)
                }
            }
            return null
        }

        private fun backtrack(
            trace: List<IntArray>,
            n: Int,
            m: Int,
            offset: Int,
        ): List<Edit> {
            val reversed = ArrayList<Edit>()
            var x = n
            var y = m
            for (d in trace.indices.reversed()) {
                val v = trace[d]
                val k = x - y
                val prevK =
                    if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) k + 1 else k - 1
                val prevX = v[offset + prevK]
                val prevY = prevX - prevK
                while (x > prevX && y > prevY) {
                    reversed += Edit.Keep(x - 1, y - 1)
                    x--
                    y--
                }
                if (d > 0) {
                    if (x == prevX) reversed += Edit.Insert(y - 1) else reversed += Edit.Delete(x - 1)
                }
                x = prevX
                y = prevY
            }
            return reversed.asReversed()
        }
    }
}
