package io.github.leoemaxie.revenant.core

import io.github.leoemaxie.revenant.core.detect.OverwriteDetector
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.core.store.RevisionStore
import io.github.leoemaxie.revenant.core.store.StoreCodec
import io.github.leoemaxie.revenant.core.text.Edit
import io.github.leoemaxie.revenant.core.text.Hunks
import io.github.leoemaxie.revenant.core.text.LineDiff
import io.github.leoemaxie.revenant.core.text.ThreeWayMerge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A seeded xorshift64* generator. It makes property test runs reproducible without a library. */
class Xorshift(
    seed: Long,
) {
    private var state: Long = if (seed == 0L) SEED_FALLBACK else seed

    /** The next raw value. */
    fun nextLong(): Long {
        state = state xor (state shl SHIFT_A)
        state = state xor (state ushr SHIFT_B)
        state = state xor (state shl SHIFT_C)
        return state * MULTIPLIER
    }

    /** A value in 0 until [bound]. */
    fun nextInt(bound: Int): Int = ((nextLong() ushr 1) % bound).toInt()

    /** One element of [values]. */
    fun <T> pick(values: List<T>): T = values[nextInt(values.size)]

    private companion object {
        const val SEED_FALLBACK = 0x2545F4914F6CDD1DL
        const val MULTIPLIER = 0x2545F4914F6CDD1DL
        const val SHIFT_A = 13
        const val SHIFT_B = 7
        const val SHIFT_C = 17
    }
}

/**
 * Properties of diff, merge, hunks, the store codec and the detector, each checked 500 times on
 * random inputs. Lines come from a small alphabet so they repeat, which is where diffs go wrong. A
 * failure names the seed, so the case can be replayed.
 */
class PropertyTest {
    private val runs = 500
    private val alphabet = listOf("a", "b", "c", "d", "", "x y", "12:34 colon", "ünï", "👻 ghost", "- [ ] task")

    private fun Xorshift.lines(max: Int = 12): List<String> = List(nextInt(max + 1)) { pick(alphabet) }

    private fun Xorshift.edit(base: List<String>): List<String> {
        val out = base.toMutableList()
        repeat(nextInt(4)) {
            when (nextInt(3)) {
                0 -> if (out.isNotEmpty()) out.removeAt(nextInt(out.size))
                1 -> out.add(nextInt(out.size + 1), pick(alphabet))
                else -> if (out.isNotEmpty()) out[nextInt(out.size)] = pick(alphabet)
            }
        }
        return out
    }

    private fun forAll(
        name: String,
        property: (seed: Long, rng: Xorshift) -> Unit,
    ) {
        for (run in 0 until runs) {
            val seed = SEED_BASE + run * SEED_STEP
            try {
                property(seed, Xorshift(seed))
            } catch (error: AssertionError) {
                throw AssertionError("$name failed for seed $seed: ${error.message}", error)
            }
        }
    }

    private fun text(lines: List<String>) = if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n")

    @Test
    fun applyingADiffTurnsOldIntoNew() =
        forAll("LineDiff") { _, rng ->
            val old = rng.lines()
            val new = rng.lines()
            val diff = LineDiff.compute(old, new)
            val rebuilt = ArrayList<String>()
            var deletes = 0
            var inserts = 0
            for (edit in diff.edits) {
                when (edit) {
                    is Edit.Keep -> {
                        assertEquals(old[edit.oldIndex], new[edit.newIndex], "kept lines differ: old=$old new=$new")
                        rebuilt += old[edit.oldIndex]
                    }

                    is Edit.Insert -> {
                        rebuilt += new[edit.newIndex]
                        inserts++
                    }

                    is Edit.Delete -> {
                        deletes++
                    }
                }
            }
            assertEquals(new, rebuilt, "old=$old new=$new")
            assertEquals(deletes, diff.removed.size, "old=$old new=$new")
            assertEquals(inserts, diff.added.size, "old=$old new=$new")
        }

    @Test
    fun mergingWithAnUnchangedSideTakesTheOtherSide() =
        forAll("ThreeWayMerge") { _, rng ->
            val base = rng.lines()
            val x = rng.edit(base)
            val y = rng.edit(base)
            val ours = ThreeWayMerge.merge(base, x, base)
            val theirs = ThreeWayMerge.merge(base, base, y)
            val same = ThreeWayMerge.merge(base, x, x)
            assertEquals(x, ours.lines, "merge(b, x, b): base=$base x=$x")
            assertEquals(y, theirs.lines, "merge(b, b, y): base=$base y=$y")
            assertEquals(x, same.lines, "merge(b, x, x): base=$base x=$x")
            assertEquals(0, ours.conflicts + theirs.conflicts + same.conflicts, "base=$base x=$x y=$y")
        }

    @Test
    fun selectingEveryHunkGivesTheOverwrittenTextAndNoneGivesTheCurrent() =
        forAll("Hunks") { _, rng ->
            val current = rng.lines()
            val overwritten = if (rng.nextInt(2) == 0) rng.edit(current) else rng.lines()
            val hunks = Hunks.between(current, overwritten)
            assertEquals(
                text(overwritten),
                Hunks.apply(
                    current,
                    hunks,
                    hunks
                        .map {
                            it.index
                        }.toSet(),
                ),
                "current=$current overwritten=$overwritten",
            )
            assertEquals(
                text(current),
                Hunks.apply(current, hunks, emptySet()),
                "current=$current overwritten=$overwritten",
            )
        }

    @Test
    fun randomStoresRoundTrip() =
        forAll("StoreCodec") { seed, rng ->
            val store = RevisionStore()
            val paths =
                List(1 + rng.nextInt(3)) { VaultPath.of("folder ${rng.pick(alphabet).ifEmpty { "e" }}/note $it.md") }
            var time = 1_000L
            for (path in paths) {
                repeat(1 + rng.nextInt(3)) {
                    time += 1_000
                    store.append(
                        Revision.create(
                            path,
                            text(rng.lines()) + rng.pick(listOf("", "tail: no newline", "\r\n")),
                            time,
                            time,
                        ),
                    )
                }
            }
            val path = paths.first()
            val latest = store.latest(path)!!
            store.putFinding(
                Finding(
                    id = "f-$seed",
                    path = path,
                    kind = FindingKind.entries[rng.nextInt(FindingKind.entries.size)],
                    severity = Severity.entries[rng.nextInt(Severity.entries.size)],
                    detectedAtMillis = time,
                    overwrittenRevisionId = latest.id,
                    incomingRevisionId = null,
                    baseRevisionId = null,
                    signals = listOf(Signal.HeadingsLost(rng.lines(3)), Signal.TasksReopened(rng.nextInt(5))),
                    lostLines = rng.lines(),
                    status = FindingStatus.entries[rng.nextInt(FindingStatus.entries.size)],
                    relatedPath = paths.last(),
                ),
            )
            if (rng.nextInt(2) == 0) store.setMissing(paths.last(), true)

            val encoded = StoreCodec.encode(store)
            val decoded = StoreCodec.decode(encoded)

            assertEquals(encoded, StoreCodec.encode(decoded))
            assertEquals(store.findings(), decoded.findings())
            paths.forEach { assertEquals(store.history(it), decoded.history(it)) }
        }

    @Test
    fun appendingLinesNeverRaisesAFinding() =
        forAll("OverwriteDetector") { _, rng ->
            val path = VaultPath.of("notes/plan.md")
            val history = ArrayList<Revision>()
            var lines = rng.lines()
            var time = 1_000L
            repeat(1 + rng.nextInt(3)) {
                time += 1_000
                history += Revision.create(path, text(lines), time, time)
                lines = rng.edit(lines)
            }
            val appended =
                history.last().text.let { last ->
                    last +
                        text(List(1 + rng.nextInt(4)) { "appended ${rng.pick(alphabet)}" })
                }
            val incoming = Revision.create(path, appended, time + 1_000, time - rng.nextInt(5_000))

            assertNull(
                OverwriteDetector().inspect(history, incoming),
                "history=${history.map { it.text }} appended=$appended",
            )
        }

    private companion object {
        const val SEED_BASE = 20_261_206L
        const val SEED_STEP = 7_919L
    }
}
