package io.github.leoemaxie.revenant.core.store

import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Revision
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.Signal
import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StoreTest {
    private val path = VaultPath.of("notes/ideas.md")

    private fun revision(
        n: Int,
        text: String = "version $n\n",
    ) = Revision.create(path, text, observedAtMillis = n * 1_000L, modifiedAtMillis = n * 1_000L)

    private fun finding(
        overwritten: Revision,
        status: FindingStatus = FindingStatus.OPEN,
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
}
