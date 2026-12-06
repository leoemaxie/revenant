package io.github.leoemaxie.revenant.desktop

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StartAtLoginTest {
    private val home: Path = Files.createTempDirectory("revenant-home")

    @AfterTest
    fun cleanUp() {
        home.toFile().deleteRecursively()
    }

    @Test
    fun recognisesOperatingSystems() {
        assertEquals(DesktopOs.WINDOWS, DesktopOs.of("Windows 11"))
        assertEquals(DesktopOs.MAC, DesktopOs.of("Mac OS X"))
        assertEquals(DesktopOs.LINUX, DesktopOs.of("Linux"))
        assertEquals(null, DesktopOs.of("Plan 9"))
    }

    @Test
    fun windowsUsesTheRunKeyWithAQuotedPath() {
        val exe = "C:\\Program Files\\Revenant\\Revenant.exe"
        assertEquals(
            listOf(
                "reg.exe",
                "add",
                "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run",
                "/v",
                "Revenant",
                "/d",
                "\"\\\"C:\\Program Files\\Revenant\\Revenant.exe\\\" --background\"",
                "/f",
            ),
            StartAtLoginPlan.windowsEnable(exe),
        )
        assertEquals("delete", StartAtLoginPlan.windowsDisable()[1])
        assertEquals("query", StartAtLoginPlan.windowsQuery()[1])
    }

    @Test
    fun macWritesALaunchAgent() {
        val plist = StartAtLoginPlan.macAgent("/Applications/Revenant.app/Contents/MacOS/Revenant")
        assertTrue("<string>io.github.leoemaxie.revenant</string>" in plist)
        assertTrue("<string>/Applications/Revenant.app/Contents/MacOS/Revenant</string>" in plist)
        assertTrue("<key>RunAtLoad</key>\n    <true/>" in plist)
        assertEquals(
            Path("/Users/leo/Library/LaunchAgents/io.github.leoemaxie.revenant.plist"),
            StartAtLoginPlan.macAgentFile(Path("/Users/leo")),
        )
    }

    @Test
    fun linuxWritesAnAutostartEntry() {
        val entry = StartAtLoginPlan.linuxEntry("/opt/revenant/bin/Revenant")
        assertTrue("Exec=\"/opt/revenant/bin/Revenant\" --background" in entry)
        assertTrue(entry.startsWith("[Desktop Entry]\n"))
        assertEquals(
            Path("/home/leo/.config/autostart/revenant.desktop"),
            StartAtLoginPlan.linuxEntryFile(Path("/home/leo"), null),
        )
        assertEquals(
            Path("/xdg/autostart/revenant.desktop"),
            StartAtLoginPlan.linuxEntryFile(Path("/home/leo"), "/xdg"),
        )
    }

    @Test
    fun linuxAndMacToggleAFile() =
        runBlocking {
            val linux =
                DesktopStartAtLogin(
                    DesktopOs.LINUX,
                    "/opt/revenant/bin/Revenant",
                    home,
                    xdgConfigHome = null,
                ) { error("no commands") }
            linux.setEnabled(true)
            assertTrue(linux.isEnabled())
            assertTrue(home.resolve(".config/autostart/revenant.desktop").readText().contains("--background"))
            linux.setEnabled(false)
            assertFalse(linux.isEnabled())

            val mac =
                DesktopStartAtLogin(
                    DesktopOs.MAC,
                    "/Applications/Revenant.app/Contents/MacOS/Revenant",
                    home,
                ) { error("no commands") }
            mac.setEnabled(true)
            assertTrue(StartAtLoginPlan.macAgentFile(home).exists())
            mac.setEnabled(false)
            assertFalse(mac.isEnabled())
        }

    @Test
    fun windowsRunsRegExe() =
        runBlocking {
            val commands = ArrayList<List<String>>()
            val windows =
                DesktopStartAtLogin(DesktopOs.WINDOWS, "C:\\Revenant\\Revenant.exe", home) { command ->
                    commands += command
                    0
                }
            windows.setEnabled(true)
            assertTrue(windows.isEnabled())
            assertEquals(listOf("add", "query"), commands.map { it[1] })
        }
}
