package io.github.leoemaxie.revenant.core.detect

import io.github.leoemaxie.revenant.core.model.VaultPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PolicyCodecTest {
    @Test
    fun defaultsRoundTrip() {
        val decoded = PolicyCodec.decode(PolicyCodec.encode(DetectionPolicy()))
        assertEquals(DetectionPolicy(), decoded.policy)
        assertTrue(decoded.warnings.isEmpty())
    }

    @Test
    fun everyFieldChangedRoundTrips() {
        val policy =
            DetectionPolicy(
                watchedExtensions = setOf("md", "rst"),
                ignoredDirectories = setOf("build", "with,comma", "back\\slash"),
                ignoredPaths = setOf(VaultPath.of("notes/a, b.md"), VaultPath.of("ünï/x.md")),
                maxFileBytes = 5_242_880,
                revisionsPerFile = 50,
                minLostLines = 2,
                recentEditErasedRatio = 0.7,
                massDeletionRatio = 0.6,
                massDeletionMaxAddedRatio = 0.3,
                expectationTtlScans = 20,
                markdownSignals = false,
                movedTextRatio = 0.4,
                resemblanceLookback = 5,
                resemblanceRatio = 0.85,
                resemblanceMargin = 0.1,
                fullReadEvery = 30,
            )

        val decoded = PolicyCodec.decode(PolicyCodec.encode(policy))

        assertEquals(policy, decoded.policy)
        assertTrue(decoded.warnings.isEmpty())
    }

    @Test
    fun anEmptySetRoundTrips() {
        val policy = DetectionPolicy(watchedExtensions = emptySet())
        assertEquals(policy, PolicyCodec.decode(PolicyCodec.encode(policy)).policy)
    }

    @Test
    fun unknownKeysAreIgnored() {
        val text = PolicyCodec.encode(DetectionPolicy(revisionsPerFile = 10)) + "aFutureSetting=42\n# a comment\n"
        val decoded = PolicyCodec.decode(text)
        assertEquals(10, decoded.policy.revisionsPerFile)
        assertTrue(decoded.warnings.isEmpty())
    }

    @Test
    fun badValuesBecomeDefaultsWithWarnings() {
        val text =
            "revenant-policy 1\nrevisionsPerFile=1\nmassDeletionRatio=two\n" +
                "markdownSignals=maybe\nmaxFileBytes=10\n"

        val decoded = PolicyCodec.decode(text)

        assertEquals(DetectionPolicy().revisionsPerFile, decoded.policy.revisionsPerFile)
        assertEquals(DetectionPolicy().massDeletionRatio, decoded.policy.massDeletionRatio)
        assertTrue(decoded.policy.markdownSignals)
        assertEquals(10, decoded.policy.maxFileBytes)
        assertEquals(3, decoded.warnings.size)
    }

    @Test
    fun aMissingHeaderGivesDefaults() {
        val decoded = PolicyCodec.decode("revisionsPerFile=50\n")
        assertEquals(DetectionPolicy(), decoded.policy)
        assertFalse(decoded.warnings.isEmpty())
    }

    @Test
    fun extensionsAreNormalised() {
        val decoded = PolicyCodec.decode("revenant-policy 1\nwatchedExtensions= .MD , txt,,\n")
        assertEquals(setOf("md", "txt"), decoded.policy.watchedExtensions)
    }

    @Test
    fun ignoredPathsAreNotWatched() {
        val ignored = VaultPath.of("notes/scratch.md")
        val policy = DetectionPolicy(ignoredPaths = setOf(ignored))
        assertFalse(policy.watches(ignored))
        assertTrue(policy.watches(VaultPath.of("notes/plan.md")))
    }
}
