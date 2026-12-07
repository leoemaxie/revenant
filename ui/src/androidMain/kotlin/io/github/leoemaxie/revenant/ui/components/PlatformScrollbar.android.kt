package io.github.leoemaxie.revenant.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun PlatformScrollbar(
    state: ScrollState,
    modifier: Modifier,
) {
    // Touch platforms scroll by dragging and show no scroll bar.
}
