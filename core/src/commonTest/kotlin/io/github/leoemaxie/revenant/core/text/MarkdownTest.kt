package io.github.leoemaxie.revenant.core.text

import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownTest {
    @Test
    fun appliesToMarkdownFilesOnly() {
        assertTrue(Markdown.appliesTo(VaultPath.of("a/b.md")))
        assertTrue(Markdown.appliesTo(VaultPath.of("b.MARKDOWN")))
        assertFalse(Markdown.appliesTo(VaultPath.of("b.txt")))
    }

    @Test
    fun readsTasks() {
        val tasks = Markdown.tasks(listOf("- [x] done", "* [ ] open", "  + [X] nested", "- [] not a task", "text"))
        assertEquals(
            listOf(Markdown.Task(true, "done"), Markdown.Task(false, "open"), Markdown.Task(true, "nested")),
            tasks,
        )
    }

    @Test
    fun countsReopenedTasks() {
        val latest = listOf("- [x] a", "- [x] b", "- [ ] c", "- [x] d")
        val incoming = listOf("- [ ] a", "- [ ] b", "- [ ] c", "- [x] d")
        assertEquals(2, Markdown.reopenedTasks(latest, incoming))
        assertEquals(0, Markdown.reopenedTasks(latest, latest))
    }

    @Test
    fun aDeletedFinishedTaskIsNotReopened() {
        assertEquals(0, Markdown.reopenedTasks(listOf("- [x] a"), emptyList()))
    }

    @Test
    fun readsHeadingsOutsideCodeFences() {
        val lines = listOf("# Title #", "## C# tips", "#tag", "```", "# not a heading", "```", "###### Six")
        assertEquals(
            listOf(Markdown.Heading(1, "Title"), Markdown.Heading(2, "C# tips"), Markdown.Heading(6, "Six")),
            Markdown.headings(lines),
        )
    }

    @Test
    fun aHeadingRenamedInPlaceIsNotLost() {
        val latest = listOf("# A", "## B", "text")
        val incoming = listOf("# A", "## B renamed", "text")
        assertTrue(Markdown.lostHeadings(latest, incoming).isEmpty())
    }

    @Test
    fun aRemovedHeadingIsLost() {
        val latest = listOf("# A", "## B", "## C")
        val incoming = listOf("# A", "## C")
        assertEquals(listOf(Markdown.Heading(2, "B")), Markdown.lostHeadings(latest, incoming))
    }

    @Test
    fun readsFrontMatterOnlyAtTheTop() {
        val top = listOf("---", "Updated: \"2026-12-05\"", "tags: [a]", "  nested: x", "---", "body")
        assertEquals(mapOf("updated" to "2026-12-05", "tags" to "[a]"), Markdown.frontMatter(top))
        assertNull(Markdown.frontMatter(listOf("body", "---", "updated: 2026-12-05", "---")))
        assertNull(Markdown.frontMatter(listOf("---", "updated: 2026-12-05")))
    }

    @Test
    fun noticesAModifiedDateGoingBack() {
        val latest = listOf("---", "updated: 2026-12-05", "---", "body")
        val incoming = listOf("---", "updated: 2026-11-01", "---", "body")
        assertEquals(
            Markdown.DateChange("updated", "2026-12-05", "2026-11-01"),
            Markdown.dateWentBack(latest, incoming),
        )
        assertNull(Markdown.dateWentBack(incoming, latest))
    }

    @Test
    fun ignoresDatesThatDoNotParse() {
        val latest = listOf("---", "updated: last week", "---")
        val incoming = listOf("---", "updated: 2026-11-01", "---")
        assertNull(Markdown.dateWentBack(latest, incoming))
    }

    @Test
    fun parsesIsoDatesWithOffsets() {
        assertEquals(0L, Markdown.parseIsoSeconds("1970-01-01"))
        assertEquals(86_400L, Markdown.parseIsoSeconds("1970-01-02T00:00"))
        assertEquals(11_017L * 86_400L, Markdown.parseIsoSeconds("2000-03-01"))
        assertEquals(
            Markdown.parseIsoSeconds("2026-12-05T09:00:00Z"),
            Markdown.parseIsoSeconds("2026-12-05T10:00:00+01:00"),
        )
        assertEquals(Markdown.parseIsoSeconds("2026-12-05T10:30"), Markdown.parseIsoSeconds("2026-12-05 10:30:00"))
        assertNull(Markdown.parseIsoSeconds("2026-13-01"))
        assertNull(Markdown.parseIsoSeconds("yesterday"))
    }
}
