package io.github.leoemaxie.revenant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

private val Rounded = RoundedCornerShape(10.dp)

/** Plain text in one of the [Type] styles. */
@Composable
fun Txt(
    text: String,
    style: TextStyle = Type.Body,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(text = text, modifier = modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** A bordered container used for every card in the app. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    accent: Color = Palette.Outline,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val clickable = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Column(
        modifier =
            modifier
                .clip(Rounded)
                .background(Palette.Surface)
                .border(1.dp, accent, Rounded)
                .then(clickable)
                .padding(Spacing.L),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
        content = content,
    )
}

/** Visual weight of an [ActionButton]. */
enum class ButtonKind { PRIMARY, SECONDARY, QUIET }

/** A button built from foundation primitives so it matches the theme on every platform. */
@Composable
fun ActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.SECONDARY,
    enabled: Boolean = true,
) {
    val (background, text, border) =
        when (kind) {
            ButtonKind.PRIMARY -> Triple(Palette.Ectoplasm, Palette.Background, Palette.Ectoplasm)
            ButtonKind.SECONDARY -> Triple(Palette.SurfaceRaised, Palette.Mist, Palette.Outline)
            ButtonKind.QUIET -> Triple(Color.Transparent, Palette.Faded, Palette.Outline)
        }
    val alpha = if (enabled) 1f else DISABLED_ALPHA
    Box(
        modifier =
            modifier
                .clip(Rounded)
                .background(background.copy(alpha = background.alpha * alpha))
                .border(1.dp, border.copy(alpha = border.alpha * alpha), Rounded)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = Spacing.L, vertical = Spacing.M),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, Type.Label.copy(color = text.copy(alpha = alpha)))
    }
}

/** A small rounded label, for example a severity. */
@Composable
fun Badge(
    label: String,
    color: Color,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(color.copy(alpha = BADGE_FILL_ALPHA))
                .border(1.dp, color, RoundedCornerShape(50))
                .padding(horizontal = Spacing.S, vertical = 2.dp),
    ) {
        Txt(label, Type.Caption.copy(color = color))
    }
}

/** A row of selectable tabs. */
@Composable
fun <T> Tabs(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
        items.forEach { item ->
            ActionButton(
                label = label(item),
                onClick = { onSelect(item) },
                kind = if (item == selected) ButtonKind.PRIMARY else ButtonKind.QUIET,
            )
        }
    }
}

/**
 * Shows note lines with removed lines highlighted. Long blocks are cut after [maxLines] with a
 * count of the remainder.
 */
@Composable
fun LineBlock(
    lines: List<String>,
    highlight: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 40,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(Rounded)
                .background(Palette.Background)
                .padding(Spacing.M),
    ) {
        lines.take(maxLines).forEach { line ->
            Txt(
                text = line.ifEmpty { " " },
                style = Type.Code,
                modifier = Modifier.fillMaxWidth().background(highlight).padding(horizontal = Spacing.Xs),
            )
        }
        if (lines.size > maxLines) {
            Txt("and ${lines.size - maxLines} more lines", Type.Caption, Modifier.padding(top = Spacing.Xs))
        }
    }
}

private const val DISABLED_ALPHA = 0.4f
private const val BADGE_FILL_ALPHA = 0.15f
