package io.github.leoemaxie.revenant.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import io.github.leoemaxie.revenant.ui.App

/**
 * The browser build runs the Playground only. A web page cannot watch a folder, so
 * [WebServices.supportsVaults] is false and the app opens on the narrated scenarios.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val services = WebServices()
    ComposeViewport { App(services) }
}
