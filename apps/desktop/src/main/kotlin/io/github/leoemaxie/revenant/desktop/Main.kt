package io.github.leoemaxie.revenant.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import io.github.leoemaxie.revenant.files.InstanceLock
import io.github.leoemaxie.revenant.ui.App
import io.github.leoemaxie.revenant.ui.platform.SnapshotCipher
import io.github.leoemaxie.revenant.ui.presentation.VaultController
import io.github.leoemaxie.revenant.ui.presentation.VaultUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.SystemTray
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

private const val ICON_RESOURCE = "/icon.png"
private const val MIN_WIDTH = 480
private const val MIN_HEIGHT = 560
private const val PREFERRED_WIDTH = 1180
private const val PREFERRED_HEIGHT = 780
private const val SCREEN_MARGIN = 48
private const val SHOW_REQUEST_POLL_MILLIS = 1_000L
private const val TRAY_HINT_KEY = "app:tray-hint"
private const val TRAY_FALLBACK_COLOUR = 0xFF7CF5C4

/** Loads the app icon from the classpath, or returns null so the window falls back to the default. */
private fun loadIcon(): Painter? =
    object {}.javaClass.getResourceAsStream(ICON_RESOURCE)?.use { stream ->
        BitmapPainter(ImageIO.read(stream).toComposeImageBitmap())
    }

/**
 * The preferred window size, shrunk to leave room for the taskbar and a margin, so the window
 * never opens taller or wider than the usable screen.
 */
private fun initialWindowSize(): DpSize {
    val usable = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    return DpSize(
        width = minOf(PREFERRED_WIDTH, usable.width - SCREEN_MARGIN).dp,
        height = minOf(PREFERRED_HEIGHT, usable.height - SCREEN_MARGIN).dp,
    )
}

private fun tooltip(state: VaultUiState): String =
    when (val open = state.openFindings) {
        0 -> "Revenant: no open hauntings"
        1 -> "Revenant: 1 open haunting"
        else -> "Revenant: $open open hauntings"
    }

/**
 * Asks for the history passphrase when protection is on. Returns the cipher, null for plain
 * history, or throws [QuitRequested] when the user chose to quit.
 */
private fun unlockHistory(home: Path): SnapshotCipher? {
    val config = SealedConfig.read(home.resolve(SealedConfig.FILE_NAME)) ?: return null
    return when (val answer = SwingPassphrases.unlock(config)) {
        is SwingPassphrases.Unlock.Opened -> {
            answer.cipher
        }

        SwingPassphrases.Unlock.Reset -> {
            HistoryReset.moveAside(home, System.currentTimeMillis())
            null
        }

        SwingPassphrases.Unlock.Quit -> {
            throw QuitRequested()
        }
    }
}

private class QuitRequested : RuntimeException()

/** Shows the "still watching" hint the first time the window is closed to the tray. */
private suspend fun firstHideHint(
    services: DesktopServices,
    trayState: TrayState,
) {
    if (services.storage.load(TRAY_HINT_KEY) != null) return
    trayState.sendNotification(
        Notification("Revenant is still watching", "Quit from the tray icon.", Notification.Type.Info),
    )
    services.storage.save(TRAY_HINT_KEY, "shown")
}

/**
 * Starts Revenant on the desktop. Only one instance runs per user: a second launch asks the first
 * to show its window and exits. With `--background` the window starts hidden in the tray. Closing
 * the window keeps watching in the tray when the setting is on and the system has a tray.
 */
fun main(args: Array<String>) {
    val home = DesktopServices.defaultHome()
    Files.createDirectories(home)
    val lock = InstanceLock.tryAcquire(home.resolve("instance.lock"))
    if (lock == null) {
        ShowRequest.send(home)
        return
    }
    val cipher =
        try {
            unlockHistory(home)
        } catch (_: QuitRequested) {
            lock.close()
            return
        }

    val services = DesktopServices(home, cipher)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val controller = VaultController(services, scope)
    controller.start()
    val trayAvailable = SystemTray.isSupported()
    val background = StartAtLoginPlan.BACKGROUND_FLAG in args && trayAvailable

    application {
        val icon = remember { loadIcon() }
        val trayIcon = icon ?: remember { ColorPainter(Color(TRAY_FALLBACK_COLOUR)) }
        val trayState = rememberTrayState()
        val state by controller.state.collectAsState()
        var visible by remember { mutableStateOf(!background) }
        var raise by remember { mutableIntStateOf(0) }
        var noticeFinding by remember { mutableStateOf<String?>(null) }
        val keepWatching = trayAvailable && state.settings.keepWatchingWhenClosed

        fun quit() {
            scope.cancel()
            lock.close()
            exitApplication()
        }

        fun show(findingId: String? = null) {
            visible = true
            raise++
            findingId?.let(controller::openFinding)
        }

        DisposableEffect(trayState) {
            services.notifier =
                if (trayAvailable) {
                    { notice ->
                        noticeFinding = notice.findingId
                        trayState.sendNotification(Notification(notice.title, notice.body, Notification.Type.Warning))
                    }
                } else {
                    null
                }
            onDispose { services.notifier = null }
        }

        LaunchedEffect(Unit) {
            while (isActive) {
                delay(SHOW_REQUEST_POLL_MILLIS)
                if (withContext(Dispatchers.IO) { ShowRequest.consume(home) }) show()
            }
        }

        if (trayAvailable) {
            Tray(
                icon = trayIcon,
                state = trayState,
                tooltip = tooltip(state),
                onAction = { show(noticeFinding) },
                menu = {
                    Item("Open Revenant", onClick = { show() })
                    Item("Scan now", onClick = controller::scanNow)
                    Item(
                        if (state.paused) "Resume watching" else "Pause watching",
                        onClick = { controller.setPaused(!state.paused) },
                    )
                    Item("Quit", onClick = { quit() })
                },
            )
        }

        if (visible) {
            Window(
                onCloseRequest = {
                    if (keepWatching) {
                        visible = false
                        scope.launch { runCatching { firstHideHint(services, trayState) } }
                    } else {
                        quit()
                    }
                },
                title = "Revenant",
                icon = icon,
                state =
                    rememberWindowState(
                        position = WindowPosition.Aligned(Alignment.Center),
                        size = initialWindowSize(),
                    ),
            ) {
                window.minimumSize = Dimension(MIN_WIDTH, MIN_HEIGHT)
                // No menu bar: choosing a folder, scanning and pausing are in the app, and the tray
                // menu has Pause, Scan now and Quit. A second bar under the title bar looked foreign.
                LaunchedEffect(raise) {
                    if (raise > 0) {
                        window.isVisible = true
                        window.toFront()
                        window.requestFocus()
                    }
                }
                App(services, controller)
            }
        }
    }
}
