package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.platform.controlPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsAndNoticesTest {
    private fun finding(
        id: String,
        severity: Severity = Severity.HIGH,
        status: FindingStatus = FindingStatus.OPEN,
        kind: FindingKind = FindingKind.LOST_UPDATE,
    ) = Finding(id, VaultPath.of("notes/$id.md"), kind, severity, 1, "r", null, null, emptyList(), emptyList(), status)

    @Test
    fun settingsRoundTripWithDefaults() {
        assertEquals(AppSettings(), AppSettingsCodec.decode(AppSettingsCodec.encode(AppSettings())))
    }

    @Test
    fun settingsRoundTripWithEveryFieldChanged() {
        val settings =
            AppSettings(
                pollIntervalMillis = 30_000,
                notifyMinimumSeverity = null,
                keepWatchingWhenClosed = false,
                canaryEnabled = true,
                canaryAsked = true,
                canaryDirectory = AppSettings.VISIBLE_CANARY_DIRECTORY,
                canaryIntervalMillis = 900_000,
                deviceLabel = "Leo's desk: main",
            )
        assertEquals(settings, AppSettingsCodec.decode(AppSettingsCodec.encode(settings)))
    }

    @Test
    fun badSettingsFallBackToDefaults() {
        val decoded =
            AppSettingsCodec.decode(
                "revenant-settings 1\npollIntervalMillis=fast\nnotifyMinimumSeverity=LOUD\n" +
                    "canaryDirectory=../escape\nfuture=1\n",
            )
        assertEquals(AppSettings(), decoded)
        assertEquals(AppSettings(), AppSettingsCodec.decode("no header"))
    }

    @Test
    fun canaryFolderVisibility() {
        assertTrue(AppSettings().canaryHidden)
        assertEquals(false, AppSettings(canaryDirectory = AppSettings.VISIBLE_CANARY_DIRECTORY).canaryHidden)
    }

    @Test
    fun theCanaryFolderIsIgnoredOnlyWhenItIsNotAlready() {
        val policy = DetectionPolicy()
        assertEquals(policy, VaultSession.effectivePolicy(policy, AppSettings()))
        val visible = VaultSession.effectivePolicy(policy, AppSettings(canaryDirectory = "Revenant canary"))
        assertTrue("Revenant canary" in visible.ignoredDirectories)
    }

    @Test
    fun controlPathsStayInsideTheVault() {
        assertEquals(".revenant/canary/x.txt", controlPath(".revenant/canary", "x.txt").value)
        assertFailsWith<IllegalArgumentException> { controlPath("../outside", "x.txt") }
        assertFailsWith<IllegalArgumentException> { controlPath(".revenant", "../x.txt") }
        assertFailsWith<IllegalArgumentException> { controlPath(".revenant", "a/b.txt") }
    }

    @Test
    fun noticesFollowTheThreshold() {
        val findings = listOf(finding("high"), finding("medium", Severity.MEDIUM), finding("low", Severity.LOW))
        assertEquals(listOf("high"), NoticeRules.select(findings, Severity.HIGH, emptySet()).map { it.id })
        assertEquals(3, NoticeRules.select(findings, Severity.LOW, emptySet()).size)
        assertTrue(NoticeRules.select(findings, null, emptySet()).isEmpty())
        assertEquals(listOf("medium"), NoticeRules.select(findings, Severity.MEDIUM, setOf("high")).map { it.id })
        assertTrue(
            NoticeRules
                .select(
                    listOf(finding("done", status = FindingStatus.RESTORED)),
                    Severity.LOW,
                    emptySet(),
                ).isEmpty(),
        )
    }

    @Test
    fun oneFindingGetsItsOwnNotice() {
        val notice = NoticeRules.compose(listOf(finding("plan")))!!
        assertEquals("Lost text in plan.md", notice.title)
        assertEquals(FindingKind.LOST_UPDATE.title, notice.body)
        assertEquals("plan", notice.findingId)
    }

    @Test
    fun severalFindingsShareOneNotice() {
        val notice = NoticeRules.compose(listOf("a", "b", "c", "d").map { finding(it) })!!
        assertEquals("4 notes may have lost text", notice.title)
        assertEquals("a.md, b.md, c.md and 1 more", notice.body)
        assertNull(notice.findingId)
        assertNull(NoticeRules.compose(emptyList()))
    }

    @Test
    fun formattingNewKinds() {
        assertEquals("Copy adds nothing new", finding("c", kind = FindingKind.CONFLICT_COPY).lossSummary())
        assertEquals("Off", notificationLabel(null))
        assertEquals("Medium and high", notificationLabel(Severity.MEDIUM))
        assertEquals("4 seconds", intervalLabel(4_000))
        assertEquals("5 MiB", mebibytesLabel(5 * BYTES_PER_MEBIBYTE))
    }
}
