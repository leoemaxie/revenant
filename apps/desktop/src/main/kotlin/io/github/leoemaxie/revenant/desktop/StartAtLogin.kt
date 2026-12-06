package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.files.AtomicFileWriter
import io.github.leoemaxie.revenant.ui.platform.StartAtLogin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.Path
import kotlin.io.path.exists

/** The desktop operating systems Revenant can start with. */
enum class DesktopOs {
    WINDOWS,
    MAC,
    LINUX,
    ;

    companion object {
        /** The OS for an `os.name` value, or null for one Revenant does not know. */
        fun of(osName: String): DesktopOs? {
            val name = osName.lowercase()
            return when {
                name.startsWith("windows") -> WINDOWS
                name.startsWith("mac") || name.contains("darwin") -> MAC
                name.contains("linux") || name.contains("bsd") -> LINUX
                else -> null
            }
        }
    }
}

/**
 * The commands and files that make Revenant start at login, one function per OS. Pure, so every
 * OS's output can be tested on any OS. The app starts with `--background`, so the window stays
 * hidden and Revenant watches from the tray.
 */
object StartAtLoginPlan {
    const val BACKGROUND_FLAG: String = "--background"
    const val WINDOWS_RUN_KEY: String = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    const val WINDOWS_VALUE: String = "Revenant"
    const val MAC_LABEL: String = "io.github.leoemaxie.revenant"

    /** `reg.exe` arguments that register [exe]. The data is already quoted, so Java passes it as is. */
    fun windowsEnable(exe: String): List<String> =
        listOf("reg.exe", "add", WINDOWS_RUN_KEY, "/v", WINDOWS_VALUE, "/d", "\"\\\"$exe\\\" $BACKGROUND_FLAG\"", "/f")

    /** `reg.exe` arguments that remove the registration. */
    fun windowsDisable(): List<String> = listOf("reg.exe", "delete", WINDOWS_RUN_KEY, "/v", WINDOWS_VALUE, "/f")

    /** `reg.exe` arguments that exit with 0 when the registration exists. */
    fun windowsQuery(): List<String> = listOf("reg.exe", "query", WINDOWS_RUN_KEY, "/v", WINDOWS_VALUE)

    /** Where the macOS launch agent lives. */
    fun macAgentFile(home: Path): Path = home.resolve("Library/LaunchAgents/$MAC_LABEL.plist")

    /** A launch agent that runs [exe] at login. */
    fun macAgent(exe: String): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
            <key>Label</key>
            <string>$MAC_LABEL</string>
            <key>ProgramArguments</key>
            <array>
                <string>${xml(exe)}</string>
                <string>$BACKGROUND_FLAG</string>
            </array>
            <key>RunAtLoad</key>
            <true/>
        </dict>
        </plist>
        """.trimIndent() + "\n"

    /** Where the Linux autostart entry lives, following the XDG base directory rules. */
    fun linuxEntryFile(
        home: Path,
        xdgConfigHome: String?,
    ): Path {
        val config = xdgConfigHome?.takeIf { it.isNotBlank() }?.let { Path(it) } ?: home.resolve(".config")
        return config.resolve("autostart/revenant.desktop")
    }

    /** An XDG autostart entry that runs [exe] at login. */
    fun linuxEntry(exe: String): String =
        """
        [Desktop Entry]
        Type=Application
        Name=Revenant
        Comment=Catches silent sync overwrites in your notes
        Exec="${exe.replace("\\", "\\\\").replace("\"", "\\\"")}" $BACKGROUND_FLAG
        Terminal=false
        X-GNOME-Autostart-enabled=true
        """.trimIndent() + "\n"

    private fun xml(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

/**
 * Start at login for a packaged install. Only offered when the app runs from an installer, which
 * jpackage marks with the `jpackage.app-path` system property; [forThisInstall] returns null
 * otherwise, and Settings hides the option.
 *
 * @param run runs a command and returns its exit code; tests inject a fake.
 */
class DesktopStartAtLogin(
    private val os: DesktopOs,
    private val exe: String,
    private val home: Path,
    private val xdgConfigHome: String? = System.getenv("XDG_CONFIG_HOME"),
    private val run: (List<String>) -> Int = ::runCommand,
) : StartAtLogin {
    override suspend fun isEnabled(): Boolean =
        withContext(Dispatchers.IO) {
            when (os) {
                DesktopOs.WINDOWS -> run(StartAtLoginPlan.windowsQuery()) == 0
                DesktopOs.MAC -> StartAtLoginPlan.macAgentFile(home).exists()
                DesktopOs.LINUX -> StartAtLoginPlan.linuxEntryFile(home, xdgConfigHome).exists()
            }
        }

    override suspend fun setEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            when (os) {
                DesktopOs.WINDOWS -> {
                    val code =
                        run(if (enabled) StartAtLoginPlan.windowsEnable(exe) else StartAtLoginPlan.windowsDisable())
                    check(code == 0 || !enabled) { "reg.exe failed with exit code $code" }
                }

                DesktopOs.MAC -> {
                    val file = StartAtLoginPlan.macAgentFile(home)
                    if (enabled) {
                        AtomicFileWriter.writeText(
                            file,
                            StartAtLoginPlan.macAgent(exe),
                        )
                    } else {
                        Files.deleteIfExists(file)
                    }
                }

                DesktopOs.LINUX -> {
                    val file = StartAtLoginPlan.linuxEntryFile(home, xdgConfigHome)
                    if (enabled) {
                        AtomicFileWriter.writeText(
                            file,
                            StartAtLoginPlan.linuxEntry(exe),
                        )
                    } else {
                        Files.deleteIfExists(file)
                    }
                }
            }
        }
    }

    companion object {
        private const val COMMAND_TIMEOUT_SECONDS = 15L

        /** Start at login for this install, or null when the app does not run from an installer. */
        fun forThisInstall(home: Path): DesktopStartAtLogin? {
            val exe = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() } ?: return null
            val os = DesktopOs.of(System.getProperty("os.name").orEmpty()) ?: return null
            return DesktopStartAtLogin(os, exe, home)
        }

        private fun runCommand(command: List<String>): Int {
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            process.inputStream.use { it.readAllBytes() }
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroy()
                return -1
            }
            return process.exitValue()
        }
    }
}
