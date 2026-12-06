package io.github.leoemaxie.revenant.core.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SnapshotNamesTest {
    @Test
    fun storeKeysGoIntoOneDirectoryPerVault() {
        assertEquals(listOf("store-ab12", "index.rvn"), SnapshotNames.pathFor("store:ab12:index"))
        assertEquals(listOf("store-ab12", "file%3A00ff.rvn"), SnapshotNames.pathFor("store:ab12:file:00ff"))
    }

    @Test
    fun otherKeysStayAtTheTopLevel() {
        assertEquals(listOf("last-vault.rvn"), SnapshotNames.pathFor("last-vault"))
        assertEquals(listOf("store%3Aab12.rvn"), SnapshotNames.pathFor("store:ab12"))
        assertEquals(listOf("policy%3Aab12.rvn"), SnapshotNames.pathFor("policy:ab12"))
    }

    @Test
    fun keysRoundTrip() {
        val keys =
            listOf(
                "last-vault",
                "store:ab12",
                "store:ab12:index",
                "store:ab12:file:00ff",
                "store:ab12:v1-backup",
                "notified:ab12",
                "weird key/with ünï 🎃",
            )
        keys.forEach { assertEquals(it, SnapshotNames.keyFor(SnapshotNames.pathFor(it)), it) }
    }

    @Test
    fun otherFilesAreNotKeys() {
        assertNull(SnapshotNames.keyFor(listOf(".snapshot-123.tmp")))
        assertNull(SnapshotNames.keyFor(listOf("other", "index.rvn")))
        assertNull(SnapshotNames.keyFor(listOf("bad%zz.rvn")))
        assertNull(SnapshotNames.keyFor(listOf("a", "b", "c.rvn")))
    }

    @Test
    fun legacyNamesMatchTheOldScheme() {
        assertEquals("store_ab12.rvn", SnapshotNames.legacyFileName("store:ab12"))
    }
}
