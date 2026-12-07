package io.github.leoemaxie.revenant.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import io.github.leoemaxie.revenant.ui.theme.Spacing

/**
 * A vertical scroll bar for [state] on platforms that show one, which is the desktop. Touch
 * platforms draw nothing.
 */
@Composable
internal expect fun PlatformScrollbar(
    state: ScrollState,
    modifier: Modifier,
)

/**
 * A page that scrolls vertically, with a scroll bar where the platform has one. The content is
 * limited to [maxContentWidth] and centered, so a wide window does not stretch it and does not
 * leave the space on one side only.
 */
@Composable
fun ScrollPage(
    modifier: Modifier = Modifier,
    maxContentWidth: Dp = Dp.Unspecified,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(Spacing.Xl),
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberScrollState()
    Box(modifier) {
        Column(Modifier.fillMaxSize().verticalScroll(state), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.widthIn(max = maxContentWidth).fillMaxWidth().padding(vertical = Spacing.L),
                verticalArrangement = verticalArrangement,
                content = content,
            )
        }
        PlatformScrollbar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}
