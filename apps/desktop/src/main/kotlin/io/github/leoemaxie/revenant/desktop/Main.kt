package io.github.leoemaxie.revenant.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.leoemaxie.revenant.ui.App

fun main() =
    application {
        val services = remember { DesktopServices() }
        Window(
            onCloseRequest = ::exitApplication,
            title = "Revenant",
            state = rememberWindowState(width = 1180.dp, height = 780.dp),
        ) {
            App(services)
        }
    }
