package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Sample names follow each tool's published naming scheme. None of them has been checked against
 * a real conflict produced in this repository yet; T42 records what Syncthing really writes.
 */
class ConflictCopiesTest {
    private fun original(name: String): String? = ConflictCopies.match(VaultPath.of(name))?.originalPath?.value

    private fun tool(name: String): String? = ConflictCopies.match(VaultPath.of(name))?.tool

    @Test
    fun syncthing() {
        // Syncthing documentation, "Conflicting Changes": <name>.sync-conflict-<date>-<time>-<device>.<ext>
        assertEquals("notes/note.md", original("notes/note.sync-conflict-20261205-101500-ABCDEF1.md"))
        assertEquals("Syncthing", tool("notes/note.sync-conflict-20261205-101500-ABCDEF1.md"))
        assertNull(original("note.sync-conflict-2026.md"))
    }

    @Test
    fun dropbox() {
        // Dropbox help centre, "conflicted copy": <name> (<owner>'s conflicted copy <date>).<ext>
        assertEquals("note.md", original("note (Leo's conflicted copy 2026-12-05).md"))
        assertEquals("note.md", original("note (Leo’s conflicted copy 2026-12-05).md"))
        assertEquals("Dropbox", tool("note (Leo's conflicted copy 2026-12-05).md"))
        assertNull(original("note (Leo's copy).md"))
    }

    @Test
    fun nextcloudAndOwnCloud() {
        // Nextcloud desktop client manual: <name> (conflicted copy <date> <time>).<ext>
        assertEquals("note.md", original("note (conflicted copy 2026-12-05 101500).md"))
        assertEquals("Nextcloud", tool("note (conflicted copy 2026-12-05 101500).md"))
        // Older ownCloud clients: <name>_conflict-<date>-<time>.<ext>
        assertEquals("note.md", original("note_conflict-20261205-101500.md"))
    }

    @Test
    fun obsidianSync() {
        // Obsidian Sync with conflict files turned on. Naming taken from the roadmap, not yet verified.
        assertEquals("note.md", original("note (Conflicted copy Pixel 7 202612051015).md"))
        assertEquals("Obsidian Sync", tool("note (Conflicted copy Pixel 7 202612051015).md"))
    }

    @Test
    fun ambiguousPatterns() {
        // OneDrive: <name>-<COMPUTERNAME>.<ext>
        assertEquals("note.md", original("note-DESKTOP-AB12CD.md"))
        assertEquals(true, ConflictCopies.match(VaultPath.of("note-DESKTOP-AB12CD.md"))?.ambiguous)
        assertNull(original("my-note.md"))
        // iCloud Drive: <name> 2.<ext>
        assertEquals("Chapter.md", original("Chapter 2.md"))
        assertNull(original("Chapter 1.md"))
        // Google Drive for desktop: <name> (1).<ext>
        assertEquals("note.md", original("note (1).md"))
    }

    @Test
    fun theOriginalKeepsTheCopysFolderAndExtension() {
        assertEquals("deep/folder/plan.txt", original("deep/folder/plan (conflicted copy 2026-12-05 101500).txt"))
    }

    @Test
    fun ordinaryNamesDoNotMatch() {
        assertNull(original("note.md"))
        assertNull(original("2026-12-05 meeting.md"))
    }

    @Test
    fun candidatesListEveryPlausibleOriginal() {
        val copy = VaultPath.of("x.sync-conflict-20261205-101500-ABCDEF1.md")
        val candidates = ConflictCopies.candidates(copy).map { it.originalPath.value }
        // The second entry comes from the OneDrive rule, which strips a dashed computer name such as
        // DESKTOP-AB12CD, so it also matches the Syncthing name. It is marked ambiguous and comes last.
        assertEquals(listOf("x.md", "x.sync-conflict.md"), candidates)
        assertEquals("x.md", ConflictCopies.match(copy)?.originalPath?.value)
    }
}
