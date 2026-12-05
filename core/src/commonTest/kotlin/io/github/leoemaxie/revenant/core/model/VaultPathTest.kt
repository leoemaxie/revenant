package io.github.leoemaxie.revenant.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VaultPathTest {
    @Test
    fun normalizesSeparatorsAndDotSegments() {
        assertEquals("notes/ideas.md", VaultPath.of("\\notes\\.\\ideas.md").value)
        assertEquals("notes/ideas.md", VaultPath.of("/notes//ideas.md").value)
    }

    @Test
    fun exposesFileNameAndLowerCaseExtension() {
        val path = VaultPath.of("Journal/November.MD")
        assertEquals("November.MD", path.fileName)
        assertEquals("md", path.extension)
        assertEquals("", VaultPath.of("README").extension)
    }

    @Test
    fun rejectsPathsThatLeaveTheVault() {
        assertFailsWith<IllegalArgumentException> { VaultPath.of("notes/../../etc/passwd") }
    }

    @Test
    fun rejectsBlankPaths() {
        assertFailsWith<IllegalArgumentException> { VaultPath.of(" /./ ".trim()) }
    }
}
