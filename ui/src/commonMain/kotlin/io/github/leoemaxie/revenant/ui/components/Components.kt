@file:OptIn(ExperimentalComposeUiApi::class)

package io.github.leoemaxie.revenant.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

private val Rounded = RoundedCornerShape(8.dp)
private val RoundedSmall = RoundedCornerShape(6.dp)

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

/** A one pixel rule that separates regions, as desktop apps do instead of boxing them. */
@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Palette.Outline))
}

/** The vertical counterpart of [Divider]. */
@Composable
fun VerticalDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxHeight().width(1.dp).background(Palette.Outline))
}

/** Hover, focus and press state for one clickable element, as desktop users expect. */
private class Interaction(
    val source: MutableInteractionSource,
    val hovered: Boolean,
    val focused: Boolean,
    val pressed: Boolean,
) {
    /** [base] with a light wash on top while the pointer is over it or it is pressed. */
    fun wash(base: Color): Color =
        when {
            pressed -> Palette.Mist.copy(alpha = PRESS_WASH).compositeOver(base)
            hovered -> Palette.Mist.copy(alpha = HOVER_WASH).compositeOver(base)
            else -> base
        }

    fun ringWidth() = if (focused) 2.dp else 0.dp

    fun ringColor() = if (focused) Palette.Ectoplasm else Color.Transparent
}

/** The focus ring only shows for keyboard focus, so a mouse click never leaves one behind. */
@Composable
private fun rememberInteraction(): Interaction {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    return Interaction(source, hovered, focused && keyboard, pressed)
}

private fun Modifier.pressable(
    interaction: Interaction,
    enabled: Boolean,
    role: Role,
    onClick: () -> Unit,
): Modifier =
    this
        .hoverable(interaction.source, enabled)
        .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
        .clickable(
            interactionSource = interaction.source,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )

/** A bordered container for content that needs to stand apart, such as a code sample. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    accent: Color = Palette.Outline,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .clip(Rounded)
                .background(Palette.Surface)
                .border(1.dp, accent, Rounded)
                .padding(Spacing.L),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
        content = content,
    )
}

/** A heading with content under it, laid out flat with no box around it. */
@Composable
fun Section(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        Txt(title, Type.Heading)
        content()
    }
}

/** Visual weight of an [ActionButton]. */
enum class ButtonKind { PRIMARY, SECONDARY, QUIET }

/** A compact button built from foundation primitives so it matches the theme on every platform. */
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
            ButtonKind.QUIET -> Triple(Color.Transparent, Palette.Mist, Palette.Outline)
        }
    val alpha = if (enabled) 1f else DISABLED_ALPHA
    val interaction = rememberInteraction()
    val fill = if (enabled) interaction.wash(background) else background
    val ring = if (interaction.focused && enabled) Palette.Ectoplasm else border
    Box(
        modifier =
            modifier
                .heightIn(min = BUTTON_HEIGHT)
                .clip(Rounded)
                .background(fill.copy(alpha = fill.alpha * alpha))
                .border(
                    if (interaction.focused &&
                        enabled
                    ) {
                        2.dp
                    } else {
                        1.dp
                    },
                    ring.copy(alpha = ring.alpha * alpha),
                    Rounded,
                ).pressable(interaction, enabled, Role.Button, onClick)
                .padding(horizontal = Spacing.L, vertical = Spacing.S),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, Type.Label.copy(color = text.copy(alpha = alpha)), maxLines = 1)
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
                .padding(horizontal = Spacing.M, vertical = Spacing.Xs),
    ) {
        Txt(label, Type.Caption.copy(color = color, fontWeight = FontWeight.Medium, lineHeight = 16.sp))
    }
}

/**
 * One destination in the sidebar or the bottom bar. The selected item is tinted. A [count] above
 * zero shows as a red dot with a number. [centered] stacks nothing and centres the label for the
 * bottom bar.
 */
@Composable
fun NavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 0,
    centered: Boolean = false,
) {
    val interaction = rememberInteraction()
    val base = if (selected) Palette.Ectoplasm.copy(alpha = TAB_FILL_ALPHA) else Color.Transparent
    Row(
        modifier =
            modifier
                .heightIn(min = NAV_HEIGHT)
                .clip(RoundedSmall)
                .background(interaction.wash(base))
                .border(interaction.ringWidth(), interaction.ringColor(), RoundedSmall)
                .pressable(interaction, true, Role.Tab, onClick)
                .padding(horizontal = Spacing.M, vertical = Spacing.S),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centered) Arrangement.Center else Arrangement.spacedBy(Spacing.S),
    ) {
        val style = Type.Label.copy(color = if (selected) Palette.Ectoplasm else Palette.Mist)
        if (centered) {
            Txt(label, style, maxLines = 1)
        } else {
            Txt(label, style, Modifier.weight(1f), maxLines = 1)
        }
        if (count > 0) {
            Box(
                Modifier
                    .padding(start = Spacing.S)
                    .clip(CircleShape)
                    .background(Palette.Blood)
                    .padding(horizontal = Spacing.S, vertical = 1.dp),
            ) {
                Txt(count.toString(), Type.Caption.copy(color = Color.White, lineHeight = 16.sp))
            }
        }
    }
}

/**
 * A flat list entry with a coloured edge. It has no border; the selection is a tint and the
 * edge carries the [accent], so a long list reads as a list and not a stack of cards.
 */
@Composable
fun ListRow(
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = rememberInteraction()
    val base = if (selected) Palette.Ectoplasm.copy(alpha = TAB_FILL_ALPHA) else Color.Transparent
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedSmall)
                .background(interaction.wash(base))
                .border(interaction.ringWidth(), interaction.ringColor(), RoundedSmall)
                .pressable(interaction, true, Role.Button, onClick),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = Spacing.M, vertical = Spacing.M),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
            content = content,
        )
    }
}

/**
 * A segmented control: one rounded track with the selected item lifted out of it. The track
 * scrolls sideways when the items do not fit, so long labels never wrap or clip.
 */
@Composable
fun <T> Tabs(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .clip(Rounded)
                .background(Palette.SurfaceRaised)
                .horizontalScroll(rememberScrollState())
                .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items.forEach { item ->
            val active = item == selected
            val interaction = rememberInteraction()
            val base = if (active) Palette.Surface else Color.Transparent
            Box(
                modifier =
                    Modifier
                        .clip(RoundedSmall)
                        .background(interaction.wash(base))
                        .border(interaction.ringWidth(), interaction.ringColor(), RoundedSmall)
                        .pressable(interaction, true, Role.Tab) { onSelect(item) }
                        .padding(horizontal = Spacing.L, vertical = Spacing.S),
                contentAlignment = Alignment.Center,
            ) {
                Txt(
                    label(item),
                    Type.Label.copy(color = if (active) Palette.Mist else Palette.Faded),
                    maxLines = 1,
                )
            }
        }
    }
}

/** How a line in a [LineBlock] or [DiffBlock] differs, shown by a symbol as well as a colour. */
enum class LineMark(
    val symbol: String,
    val spoken: String,
) {
    LOST("−", "lost"),
    ADDED("+", "added"),
    SAME(" ", "unchanged"),
}

/** One line of a comparison. */
data class DiffLine(
    val mark: LineMark,
    val text: String,
)

/**
 * Shows note lines. With [mark] set, each line carries that mark's symbol in its own column, so the
 * meaning never depends on colour alone. Long blocks are cut after [maxLines] with a count of the
 * remainder. The block has a content description such as "12 lost lines".
 */
@Composable
fun LineBlock(
    lines: List<String>,
    highlight: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 40,
    mark: LineMark? = null,
) {
    DiffBlock(
        lines.map { DiffLine(mark ?: LineMark.SAME, it) },
        modifier = modifier,
        maxLines = maxLines,
        showMarks = mark != null,
        highlightFor = { highlight },
        description =
            when (mark) {
                null, LineMark.SAME -> "${lines.size} lines"
                else -> "${lines.size} ${mark.spoken} lines"
            },
    )
}

/**
 * Shows a comparison, one line per row, with a symbol column for lost and added lines.
 */
@Composable
fun DiffBlock(
    lines: List<DiffLine>,
    modifier: Modifier = Modifier,
    maxLines: Int = 60,
    showMarks: Boolean = true,
    highlightFor: (LineMark) -> Color = { defaultHighlight(it) },
    description: String = diffDescription(lines),
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(Rounded)
                .background(Palette.Surface)
                .border(1.dp, Palette.Outline, Rounded)
                .padding(Spacing.M)
                .semantics { contentDescription = description },
    ) {
        lines.take(maxLines).forEach { line ->
            Row(Modifier.fillMaxWidth().background(highlightFor(line.mark))) {
                if (showMarks) {
                    Txt(
                        line.mark.symbol,
                        Type.Code.copy(color = markColor(line.mark)),
                        Modifier.width(MARK_COLUMN).padding(start = Spacing.Xs),
                    )
                }
                Txt(
                    text = line.text.ifEmpty { " " },
                    style = Type.Code,
                    modifier = Modifier.weight(1f).padding(horizontal = Spacing.Xs),
                )
            }
        }
        if (lines.size > maxLines) {
            Txt("and ${lines.size - maxLines} more lines", Type.Caption, Modifier.padding(top = Spacing.Xs))
        }
    }
}

private fun defaultHighlight(mark: LineMark): Color =
    when (mark) {
        LineMark.LOST -> Palette.LostLine
        LineMark.ADDED -> Palette.KeptLine
        LineMark.SAME -> Color.Transparent
    }

private fun markColor(mark: LineMark): Color =
    when (mark) {
        LineMark.LOST -> Palette.Blood
        LineMark.ADDED -> Palette.Ectoplasm
        LineMark.SAME -> Palette.Faded
    }

private fun diffDescription(lines: List<DiffLine>): String {
    val lost = lines.count { it.mark == LineMark.LOST }
    val added = lines.count { it.mark == LineMark.ADDED }
    return "$lost lost lines and $added added lines"
}

/** A square check box with its label. The whole row toggles it. */
@Composable
fun CheckRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val interaction = rememberInteraction()
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedSmall)
                .background(interaction.wash(Color.Transparent))
                .border(interaction.ringWidth(), interaction.ringColor(), RoundedSmall)
                .toggleable(
                    value = checked,
                    interactionSource = interaction.source,
                    indication = null,
                    role = Role.Checkbox,
                    onValueChange = onToggle,
                ).padding(Spacing.S),
        horizontalArrangement = Arrangement.spacedBy(Spacing.M),
    ) {
        Box(
            Modifier
                .padding(top = 2.dp)
                .size(CHECK_SIZE)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) Palette.Ectoplasm else Color.Transparent)
                .border(2.dp, if (checked) Palette.Ectoplasm else Palette.Faded, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Txt(
                    "✓",
                    Type.Caption.copy(color = Palette.Background, fontWeight = FontWeight.Bold, lineHeight = 14.sp),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            Txt(label, Type.Label)
            content()
        }
    }
}

/** A setting that is on or off, with a one line explanation. */
@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    val interaction = rememberInteraction()
    val alpha = if (enabled) 1f else DISABLED_ALPHA
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedSmall)
                .background(interaction.wash(Color.Transparent))
                .border(interaction.ringWidth(), interaction.ringColor(), RoundedSmall)
                .toggleable(
                    value = checked,
                    interactionSource = interaction.source,
                    indication = null,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onChange,
                ).padding(Spacing.S),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.M),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            Txt(label, Type.Label.copy(color = Palette.Mist.copy(alpha = alpha)))
            description?.let { Txt(it, Type.Caption) }
        }
        val track = if (checked) Palette.Ectoplasm else Palette.Outline
        Box(
            Modifier
                .size(width = SWITCH_WIDTH, height = SWITCH_HEIGHT)
                .clip(CircleShape)
                .background(track.copy(alpha = track.alpha * alpha))
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(SWITCH_HEIGHT - 6.dp).clip(CircleShape).background(Palette.Background))
        }
        Txt(if (checked) "On" else "Off", Type.Caption)
    }
}

/**
 * A one line text field in the app's style. [onFocusLost] runs when focus leaves, so a setting
 * can save once the user finishes typing.
 */
@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String = placeholder,
    onDone: () -> Unit = {},
    onFocusLost: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier =
            modifier
                .heightIn(min = BUTTON_HEIGHT)
                .clip(Rounded)
                .background(Palette.Surface)
                .border(if (focused) 2.dp else 1.dp, if (focused) Palette.Ectoplasm else Palette.Outline, Rounded)
                .padding(horizontal = Spacing.M, vertical = Spacing.S),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) Txt(placeholder, Type.Body.copy(color = Palette.Faded))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = Type.Body,
            cursorBrush = SolidColor(Palette.Ectoplasm),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = label }
                    .onFocusChanged { state ->
                        if (focused && !state.isFocused) onFocusLost()
                        focused = state.isFocused
                    }.onKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                            onDone()
                            true
                        } else {
                            false
                        }
                    },
        )
    }
}

/** A small removable value, such as a file extension. */
@Composable
fun Chip(
    label: String,
    onRemove: (() -> Unit)?,
) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Palette.SurfaceRaised)
            .border(1.dp, Palette.Outline, CircleShape)
            .padding(start = Spacing.M, end = if (onRemove == null) Spacing.M else Spacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(label, Type.Label, Modifier.padding(vertical = Spacing.Xs))
        if (onRemove != null) {
            val interaction = rememberInteraction()
            Box(
                Modifier
                    .padding(start = Spacing.Xs)
                    .size(CHIP_REMOVE_SIZE)
                    .clip(CircleShape)
                    .background(interaction.wash(Color.Transparent))
                    .border(interaction.ringWidth(), interaction.ringColor(), CircleShape)
                    .pressable(interaction, true, Role.Button, onRemove)
                    .semantics { contentDescription = "Remove $label" },
                contentAlignment = Alignment.Center,
            ) {
                Txt("×", Type.Label.copy(color = Palette.Faded))
            }
        }
    }
}

/** Items laid out in rows that wrap, so buttons fit at any text size. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrapRow(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        content()
    }
}

/**
 * A plain bar chart drawn with [Canvas], one bar per value with its label underneath. The chart
 * has a content description that reads every value, so it is not only visual.
 */
@Composable
fun BarChart(
    values: List<Int>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    description: String,
) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val bar = Palette.Ectoplasm
    val empty = Palette.Outline
    Column(
        modifier.semantics {
            contentDescription = description
        },
        verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
    ) {
        Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT)) {
            if (values.isEmpty()) return@Canvas
            val slot = size.width / values.size
            val width = slot * BAR_SHARE
            values.forEachIndexed { index, value ->
                val height = if (value == 0) 2f else size.height * value / max
                drawRect(
                    color = if (value == 0) empty else bar,
                    topLeft = Offset(index * slot + (slot - width) / 2, size.height - height),
                    size = Size(width, height),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEach { label ->
                Txt(label, Type.Caption.copy(textAlign = TextAlign.Center), Modifier.weight(1f), maxLines = 1)
            }
        }
    }
}

private val BUTTON_HEIGHT = 36.dp
private val NAV_HEIGHT = 40.dp
private val MARK_COLUMN = 20.dp
private val CHECK_SIZE = 18.dp
private val SWITCH_WIDTH = 40.dp
private val SWITCH_HEIGHT = 22.dp
private val CHIP_REMOVE_SIZE = 24.dp
private val CHART_HEIGHT = 96.dp
private const val BAR_SHARE = 0.6f
private const val DISABLED_ALPHA = 0.4f
private const val BADGE_FILL_ALPHA = 0.15f
private const val TAB_FILL_ALPHA = 0.16f
private const val HOVER_WASH = 0.07f
private const val PRESS_WASH = 0.13f
