package io.github.leoemaxie.revenant.core.store

import io.github.leoemaxie.revenant.core.canary.CanaryState
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Resolution
import io.github.leoemaxie.revenant.core.model.ResolutionReason
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoreTest {
    private val path = VaultPath.of("notes/ideas.md")

    private fun revision(
        n: Int,
        text: String = "version $n\n",
        at: VaultPath = path,
    ) = Revision.create(at, text, observedAtMillis = n * 1_000L, modifiedAtMillis = n * 1_000L)

    private fun finding(
        overwritten: Revision,
        status: FindingStatus = FindingStatus.OPEN,
        relatedPath: VaultPath? = null,
        resolution: Resolution? = null,
    ) = Finding(
        id = "f-${overwritten.id}",
        path = path,
        kind = FindingKind.LOST_UPDATE,
        severity = Severity.HIGH,
        detectedAtMillis = overwritten.observedAtMillis + 1,
        overwrittenRevisionId = overwritten.id,
        incomingRevisionId = null,
        baseRevisionId = null,
        signals =
            listOf(
                Signal.MatchesOlderRevision("rev|with|bars", 2),
                Signal.ClockWentBackwards(90_000),
                Signal.RecentEditErased(3, 4),
                Signal.MassDeletion(7, 10),
                Signal.Emptied,
                Signal.Vanished,
            ),
        lostLines = listOf("lost line", "line: with colon", "", "ünïcödé 🎃"),
        status = status,
        relatedPath = relatedPath,
        resolution = resolution,
    )

    /** Every signal type, with awkward values where a signal carries text. */
    private val everySignal =
        listOf(
            Signal.MatchesOlderRevision("rev|with|bars", 2),
            Signal.ClockWentBackwards(90_000),
            Signal.RecentEditErased(3, 4),
            Signal.MassDeletion(7, 10),
            Signal.Emptied,
            Signal.Vanished,
            Signal.ResemblesOlderRevision("1000-abc", 3, 94),
            Signal.TextMovedTo(listOf(VaultPath.of("a|b/c d.md"), VaultPath.of("ünï/x.md")), 5, 8),
            Signal.TasksReopened(2),
            Signal.HeadingsLost(listOf("Plan | draft", "12:30 meeting", "日本語")),
            Signal.FrontMatterDateWentBack("updated", "2026-12-05", "2026-11-01T10:00:00+01:00"),
            Signal.ConflictCopy("Dropbox | sync"),
            Signal.CanaryWentBackwards("3f9a1c22b7e04d18", "Leo's laptop: 2", 1842, 1790),
        )

    @Test
    fun keepsOnlyTheConfiguredNumberOfRevisions() {
        val store = RevisionStore(revisionsPerFile = 3)
        (1..6).forEach { store.append(revision(it)) }
        assertEquals(listOf(4, 5, 6).map { revision(it).id }, store.history(path).map { it.id })
    }

    @Test
    fun neverDropsRevisionsAnOpenFindingNeeds() {
        val store = RevisionStore(revisionsPerFile = 3)
        val pinned = revision(1)
        store.append(pinned)
        store.putFinding(finding(pinned))
        (2..6).forEach { store.append(revision(it)) }

        assertNotNull(store.revision(path, pinned.id))
        assertEquals(3, store.history(path).size)
    }

    @Test
    fun releasesPinnedRevisionsOnceTheFindingIsResolved() {
        val store = RevisionStore(revisionsPerFile = 3)
        val pinned = revision(1)
        store.append(pinned)
        val f = finding(pinned)
        store.putFinding(f)
        (2..4).forEach { store.append(revision(it)) }

        store.updateStatus(f.id, FindingStatus.DISMISSED)
        store.append(revision(5))

        assertEquals(null, store.revision(path, pinned.id))
        assertEquals(3, store.history(path).size)
    }

    @Test
    fun changingTheLimitTrimsButKeepsPinnedRevisions() {
        val store = RevisionStore(revisionsPerFile = 10)
        val pinned = revision(1)
        store.append(pinned)
        store.putFinding(finding(pinned))
        (2..8).forEach { store.append(revision(it)) }

        store.setRevisionsPerFile(3)

        assertNotNull(store.revision(path, pinned.id))
        assertEquals(3, store.history(path).size)
        assertEquals(revision(8).id, store.latest(path)?.id)
    }

    @Test
    fun codecRoundTripsEverything() {
        val store = RevisionStore()
        val tricky = revision(1, text = "line one\n12:34 starts like a field\n\r\nemoji 👻 and tabs\t\n")
        store.append(tricky)
        store.append(revision(2))
        store.setMissing(VaultPath.of("gone.md"), true)
        store.putFinding(finding(tricky))
        store.putFinding(finding(revision(2), FindingStatus.MERGED))

        val decoded = StoreCodec.decode(StoreCodec.encode(store))

        assertEquals(store.history(path), decoded.history(path))
        assertTrue(decoded.isMissing(VaultPath.of("gone.md")))
        assertEquals(store.findings(), decoded.findings())
        assertEquals(StoreCodec.encode(store), StoreCodec.encode(decoded))
    }

    @Test
    fun versionTwoRoundTripsEveryNewFieldSet() {
        val store = RevisionStore()
        val first = revision(1)
        store.append(first)
        store.append(revision(2, at = VaultPath.of("notes/ideas (conflicted copy 2026-12-05 101500).md")))
        val related = VaultPath.of("notes/with space: and\nnewline/ünï.md")
        val resolution = Resolution(ResolutionReason.FALSE_ALARM, "Note with spaces: colons\nand a newline 🎃", 9_999)
        store.putFinding(finding(first, FindingStatus.DISMISSED, related, resolution).copy(signals = everySignal))
        store.expect(ExpectedChange.Write(path, ContentHash.of("restored\n")))
        store.expect(ExpectedChange.Delete(VaultPath.of("copy.md")))
        store.ageExpectations(ttlScans = 10)
        store.setCanaryStates(
            listOf(
                CanaryState("3f9a1c22b7e04d18", "Laptop: main", 10, 9, 5_000, 4_000, 9),
                CanaryState("0000000000000001", "Phone", 3, 3, 6_000, null, null),
            ),
        )
        store.addPrunedCounts(mapOf("kind:VANISHED" to 4L, "falseAlarm:VANISHED" to 1L))

        val encoded = StoreCodec.encode(store)
        val decoded = StoreCodec.decode(encoded)

        assertTrue(encoded.startsWith("revenant-store 2\n"))
        assertEquals(store.findings(), decoded.findings())
        assertEquals(related, decoded.findings().single().relatedPath)
        assertEquals(resolution, decoded.findings().single().resolution)
        assertEquals(everySignal, decoded.findings().single().signals)
        assertEquals(store.expectations(), decoded.expectations())
        assertEquals(1, decoded.expectations().first().scansWaited)
        assertEquals(store.canaryStates(), decoded.canaryStates())
        assertEquals(store.prunedCounts(), decoded.prunedCounts())
        assertEquals(encoded, StoreCodec.encode(decoded))
    }

    @Test
    fun versionTwoRoundTripsEveryNewFieldEmpty() {
        val store = RevisionStore()
        val first = revision(1)
        store.append(first)
        store.putFinding(finding(first))

        val decoded = StoreCodec.decode(StoreCodec.encode(store))

        val loaded = decoded.findings().single()
        assertNull(loaded.relatedPath)
        assertNull(loaded.resolution)
        assertTrue(decoded.expectations().isEmpty())
        assertTrue(decoded.canaryStates().isEmpty())
        assertTrue(decoded.prunedCounts().isEmpty())
    }

    @Test
    fun readsAVersionOneSnapshot() {
        // Written by the version 1 code before store format 2 existed. Do not regenerate.
        val v1 =
            "revenant-store 1\n" +
                "3:REV 14:notes/ideas.md 17:1000-3a79bf37b571 " +
                "64:3a79bf37b571938d1f2907afb6a643f48088b83769dde8bc58f5ee866a5c3636 4:1000 4:1000 10:version 1\n\n" +
                "3:REV 14:notes/ideas.md 17:2000-b03d44cd60d7 " +
                "64:b03d44cd60d71de68a4aca7808c6f768802f6d6c414430ff8ccea10c1aa57b4c 4:2000 4:2000 10:version 2\n\n" +
                "7:MISSING 7:gone.md\n" +
                "7:FINDING 3:f-1 14:notes/ideas.md 11:LOST_UPDATE 4:HIGH 4:OPEN 4:2500 17:2000-b03d44cd60d7 0: " +
                "17:1000-3a79bf37b571 1:2 33:MATCHES_OLDER|1|1000-3a79bf37b571 7:EMPTIED 1:1 9:version 2\n"

        val store = StoreCodec.decode(v1)

        assertEquals(listOf("version 1\n", "version 2\n"), store.history(path).map { it.text })
        assertTrue(store.isMissing(VaultPath.of("gone.md")))
        val finding = store.findings().single()
        assertEquals(FindingKind.LOST_UPDATE, finding.kind)
        assertEquals("1000-3a79bf37b571", finding.baseRevisionId)
        assertNull(finding.incomingRevisionId)
        assertNull(finding.relatedPath)
        assertNull(finding.resolution)
        assertEquals(listOf(Signal.MatchesOlderRevision("1000-3a79bf37b571", 1), Signal.Emptied), finding.signals)
        assertEquals(listOf("version 2"), finding.lostLines)
        assertTrue(StoreCodec.encode(store).startsWith(StoreCodec.HEADER + "\n"))
    }

    @Test
    fun versionOneRejectsVersionTwoRecords() {
        val error =
            assertFailsWith<StoreFormatException> {
                StoreCodec.decode(
                    "revenant-store 1\n7:MISSING 4:a.md\n6:EXPECT\n",
                )
            }
        assertTrue("unknown record type" in error.message.orEmpty())
    }

    @Test
    fun aNewerVersionFailsWithAClearMessage() {
        val error = assertFailsWith<StoreFormatException> { StoreCodec.decode("revenant-store 3\n") }
        assertTrue("unsupported store version 3" in error.message.orEmpty(), error.message)
    }

    @Test
    fun emptyStoreRoundTrips() {
        val encoded = StoreCodec.encode(RevisionStore())
        assertEquals(StoreCodec.HEADER + "\n", encoded)
        assertTrue(StoreCodec.decode(encoded).trackedPaths().isEmpty())
    }

    @Test
    fun rejectsMissingHeader() {
        assertFailsWith<StoreFormatException> { StoreCodec.decode("hello\n") }
    }

    @Test
    fun rejectsTruncatedData() {
        val store = RevisionStore().apply { append(revision(1)) }
        val encoded = StoreCodec.encode(store)
        assertFailsWith<StoreFormatException> { StoreCodec.decode(encoded.dropLast(5)) }
    }

    @Test
    fun rejectsContentThatDoesNotMatchItsHash() {
        val store = RevisionStore().apply { append(revision(1, text = "original\n")) }
        val tampered = StoreCodec.encode(store).replace("9:original", "9:tampered")
        val error = assertFailsWith<StoreFormatException> { StoreCodec.decode(tampered) }
        assertTrue("does not match its hash" in error.message.orEmpty())
    }

    @Test
    fun unknownRecordTypesNameTheLine() {
        val error =
            assertFailsWith<StoreFormatException> { StoreCodec.decode("revenant-store 2\n7:MISSING 4:a.md\n5:BOGUS\n") }
        assertTrue(error.message.orEmpty().startsWith("Line 3"), error.message)
    }

    @Test
    fun expectationsAgeAndExpire() {
        val store = RevisionStore()
        store.expect(ExpectedChange.Delete(path))

        repeat(9) { assertTrue(store.ageExpectations(ttlScans = 10).isEmpty()) }
        val dropped = store.ageExpectations(ttlScans = 10)

        assertEquals(listOf<ExpectedChange>(ExpectedChange.Delete(path)), dropped)
        assertNull(store.expectation(path))
    }

    @Test
    fun forgetDropsHistoryUnlessAnOpenFindingNeedsIt() {
        val store = RevisionStore()
        val other = VaultPath.of("other.md")
        store.append(revision(1, at = other))
        store.append(revision(1))
        store.putFinding(finding(store.latest(path)!!))

        assertTrue(store.forget(other))
        assertFalse(store.forget(path))

        assertTrue(store.history(other).isEmpty())
        assertTrue(store.history(path).isNotEmpty())
        assertTrue(store.isMissing(path))
    }

    @Test
    fun renameMovesHistoryFindingsAndExpectations() {
        val store = RevisionStore()
        val to = VaultPath.of("archive/ideas.md")
        store.append(revision(1))
        store.append(revision(2))
        val f = finding(store.latest(path)!!)
        store.putFinding(f)
        store.expect(ExpectedChange.Write(path, ContentHash.of("x")))
        store.append(Revision.create(to, "version 2\n", 3_000, 3_000))

        store.rename(path, to)

        assertTrue(store.history(path).isEmpty())
        assertEquals(listOf("version 1\n", "version 2\n"), store.history(to).map { it.text })
        assertTrue(store.history(to).all { it.path == to })
        assertEquals(to, store.finding(f.id)?.path)
        assertEquals(to, store.expectation(to)?.path)
        assertNull(store.expectation(path))

        val decoded = StoreCodec.decode(StoreCodec.encode(store))
        assertEquals(store.history(to), decoded.history(to))
        assertEquals(store.findings(), decoded.findings())
    }

    @Test
    fun dirtyTrackingReportsWhatChanged() {
        val store = RevisionStore()
        store.append(revision(1))
        store.drainDirty()

        assertTrue(store.drainDirty().isEmpty)
        store.append(revision(2))
        store.setMissing(VaultPath.of("gone.md"), true)
        val dirty = store.drainDirty()

        assertEquals(setOf(path), dirty.paths)
        assertTrue(dirty.index)
        assertTrue(store.drainDirty().isEmpty)
    }

    @Test
    fun aQuietCanaryDoesNotDirtyTheStore() {
        val store = RevisionStore()
        val state = CanaryState("3f9a1c22b7e04d18", "Laptop", 10, 10, 1_000, 900, null)
        store.setCanaryStates(listOf(state))
        store.drainDirty()

        store.setCanaryStates(listOf(state.copy(lastSeenAtMillis = 5_000)))
        assertTrue(store.drainDirty().isEmpty)

        store.setCanaryStates(listOf(state.copy(lastSeenAtMillis = 5_000 + 10 * 60_000L)))
        assertTrue(store.drainDirty().index)
    }

    @Test
    fun splitEncodingRoundTripsLikeTheFullSnapshot() {
        val store = RevisionStore()
        val second = VaultPath.of("b|c/second note.md")
        store.append(revision(1))
        store.append(revision(2))
        store.append(revision(3, at = second))
        store.putFinding(finding(store.latest(path)!!))
        store.setMissing(VaultPath.of("gone.md"), true)

        val index = StoreCodec.encodeIndex(store)
        val blobs = store.trackedPaths().associate { it.value to StoreCodec.encodeFile(store, it) }
        val result = StoreCodec.decodeSplit(index, blobs)

        assertTrue(result.problems.isEmpty(), result.problems.toString())
        assertEquals(StoreCodec.encode(store), StoreCodec.encode(result.store))
    }

    @Test
    fun splitDecodingSurvivesAMissingBlob() {
        val store = RevisionStore()
        val second = VaultPath.of("second.md")
        store.append(revision(1))
        store.append(revision(2, at = second))

        val index = StoreCodec.encodeIndex(store)
        val result = StoreCodec.decodeSplit(index, mapOf("only" to StoreCodec.encodeFile(store, path)))

        assertEquals(listOf(path), result.store.trackedPaths())
        assertEquals(1, result.problems.size)
        assertTrue(second.value in result.problems.single())
    }

    @Test
    fun splitDecodingIgnoresBlobsTheIndexDoesNotList() {
        val store = RevisionStore().apply { append(revision(1)) }
        val orphan = RevisionStore().apply { append(revision(1, at = VaultPath.of("orphan.md"))) }

        val result =
            StoreCodec.decodeSplit(
                StoreCodec.encodeIndex(store),
                mapOf(
                    "a" to StoreCodec.encodeFile(store, path),
                    "b" to StoreCodec.encodeFile(orphan, VaultPath.of("orphan.md")),
                ),
            )

        assertEquals(listOf(path), result.store.trackedPaths())
    }

    @Test
    fun splitDecodingReportsAnUnreadableBlob() {
        val store = RevisionStore().apply { append(revision(1)) }

        val result = StoreCodec.decodeSplit(StoreCodec.encodeIndex(store), mapOf("broken" to "garbage"))

        assertTrue(result.store.trackedPaths().isEmpty())
        assertEquals(2, result.problems.size)
    }
}
