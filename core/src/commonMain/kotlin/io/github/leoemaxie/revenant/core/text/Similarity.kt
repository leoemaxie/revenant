package io.github.leoemaxie.revenant.core.text

/**
 * How alike two texts are, from 0.0 to 1.0, over their meaningful (non blank) lines:
 * `2 * kept / (sizeA + sizeB)`, where `kept` is the number of lines a [LineDiff] keeps.
 *
 * Two texts with no meaningful lines are identical (1.0). Returns null when the texts are too
 * different to diff within [maxEditDistance], because a coarse diff says nothing about likeness.
 */
fun similarity(
    a: List<String>,
    b: List<String>,
    maxEditDistance: Int = LineDiff.DEFAULT_MAX_EDIT_DISTANCE,
): Double? {
    val left = a.filter { it.isMeaningful() }
    val right = b.filter { it.isMeaningful() }
    if (left.isEmpty() && right.isEmpty()) return 1.0
    val diff = LineDiff.compute(left, right, maxEditDistance)
    if (!diff.exact) return null
    val kept = diff.edits.count { it is Edit.Keep }
    return 2.0 * kept / (left.size + right.size)
}
