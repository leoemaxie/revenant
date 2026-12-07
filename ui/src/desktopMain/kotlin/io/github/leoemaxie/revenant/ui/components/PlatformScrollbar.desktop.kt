package io.github.leoemaxie.revenant.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun PlatformScrollbar(
    state: ScrollState,
    modifier: Modifier,
) {
    VerticalScrollbar(adapter = rememberScrollbarAdapter(state), modifier = modifier)
}
