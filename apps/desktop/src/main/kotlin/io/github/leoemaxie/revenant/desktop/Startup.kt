package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.files.AtomicFileWriter
import io.github.leoemaxie.revenant.ui.platform.SnapshotCipher
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.swing.BoxLayout
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JPasswordField
import javax.swing.SwingUtilities
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/** Asks for passphrases with plain Swing dialogs, on the Swing event thread. */
object SwingPassphrases : PassphrasePrompt {
    private const val MIN_LENGTH = 8

    /** Runs [block] on the Swing event thread, directly when already there. */
    private fun onSwingThread(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeAndWait(block)
    }

    override fun newPassphrase(): CharArray? {
        var result: CharArray? = null
        onSwingThread {
            while (true) {
                val first = JPasswordField(24)
                val second = JPasswordField(24)
                val panel =
                    JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        add(JLabel("Choose a passphrase of at least $MIN_LENGTH characters."))
                        add(first)
                        add(JLabel("Type it again."))
                        add(second)
                        add(JLabel("If you forget it, the history is reset. Your notes are not affected."))
                    }
                val answer =
                    JOptionPane.showConfirmDialog(
                        null,
                        panel,
                        "Protect history",
                        JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.PLAIN_MESSAGE,
                    )
                if (answer != JOptionPane.OK_OPTION) break
                val a = first.password
                val b = second.password
                when {
                    a.size < MIN_LENGTH -> {
                        JOptionPane.showMessageDialog(null, "The passphrase is too short.")
                    }

                    !a.contentEquals(b) -> {
                        JOptionPane.showMessageDialog(null, "The two passphrases differ.")
                    }

                    else -> {
                        b.fill(' ')
                        result = a
                        break
                    }
                }
            }
        }
        return result
    }

    /** What the user chose at the unlock prompt. */
    sealed interface Unlock {
        /** The passphrase opened the history. */
        class Opened(
            val cipher: SnapshotCipher,
        ) : Unlock

        /** The user chose to reset the history. */
        data object Reset : Unlock

        /** The user chose to quit. */
        data object Quit : Unlock
    }

    /** Asks for the passphrase until it is right, or the user resets or quits. */
    fun unlock(config: SealedConfig): Unlock {
        var outcome: Unlock = Unlock.Quit
        onSwingThread {
            var message = "Enter the passphrase that protects Revenant's history."
            while (true) {
                val field = JPasswordField(24)
                val panel =
                    JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        add(JLabel(message))
                        add(field)
                    }
                val options = arrayOf("Unlock", "Reset history", "Quit")
                val answer =
                    JOptionPane.showOptionDialog(
                        null,
                        panel,
                        "Revenant",
                        JOptionPane.DEFAULT_OPTION,
                        JOptionPane.PLAIN_MESSAGE,
                        null,
                        options,
                        options[0],
                    )
                when (answer) {
                    0 -> {
                        val passphrase = field.password
                        val cipher = config.unlock(passphrase)
                        passphrase.fill(' ')
                        if (cipher != null) {
                            outcome = Unlock.Opened(cipher)
                            break
                        }
                        message = "That passphrase is not right. Try again."
                    }

                    1 -> {
                        val sure =
                            JOptionPane.showConfirmDialog(
                                null,
                                "Reset the history? The encrypted history is kept as a backup, " +
                                    "and your notes are not affected.",
                                "Reset history",
                                JOptionPane.YES_NO_OPTION,
                            )
                        if (sure == JOptionPane.YES_OPTION) {
                            outcome = Unlock.Reset
                            break
                        }
                    }

                    else -> {
                        outcome = Unlock.Quit
                        break
                    }
                }
            }
        }
        return outcome
    }
}

/** Moves encrypted history aside after the user chose to reset it, as the ADR describes. */
object HistoryReset {
    /** Moves every snapshot file and the protection config in [home] into a dated backup folder. */
    fun moveAside(
        home: Path,
        nowMillis: Long,
    ): Path {
        val backup = home.resolve("sealed-backup-$nowMillis")
        Files.createDirectories(backup)
        home.listDirectoryEntries().forEach { entry ->
            val keep =
                entry.name == "device-id" || entry.name == "instance.lock" || entry.name.startsWith("sealed-backup-")
            if (!keep) Files.move(entry, backup.resolve(entry.name), StandardCopyOption.REPLACE_EXISTING)
        }
        return backup
    }
}

/**
 * Lets a second launch ask the running instance to show its window, instead of starting a second
 * instance that would write the same history.
 */
object ShowRequest {
    private const val FILE = "show-request"

    /** Called by a second launch: asks the running instance to come forward. */
    fun send(home: Path) {
        AtomicFileWriter.writeText(home.resolve(FILE), System.currentTimeMillis().toString())
    }

    /** Called by the running instance: true once per request. */
    fun consume(home: Path): Boolean {
        val file = home.resolve(FILE)
        if (!file.exists() || !file.isRegularFile()) return false
        Files.deleteIfExists(file)
        return true
    }
}
