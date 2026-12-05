package io.github.leoemaxie.revenant.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.leoemaxie.revenant.ui.App
import java.awt.Dimension
import javax.imageio.ImageIO

private const val ICON_RESOURCE = "/icon.png"
private const val MIN_WIDTH = 480
private const val MIN_HEIGHT = 560

/** Loads the app icon from the classpath, or returns null so the window falls back to the default. */
private fun loadIcon(): Painter? =
    object {}.javaClass.getResourceAsStream(ICON_RESOURCE)?.use { stream ->
        BitmapPainter(ImageIO.read(stream).toComposeImageBitmap())
    }

fun main() =
    application {
        val services = remember { DesktopServices() }
        val icon = remember { loadIcon() }
        Window(
            onCloseRequest = ::exitApplication,
            title = "Revenant",
            icon = icon,
            state = rememberWindowState(width = 1180.dp, height = 780.dp),
        ) {
            window.minimumSize = Dimension(MIN_WIDTH, MIN_HEIGHT)
            App(services)
        }
    }
