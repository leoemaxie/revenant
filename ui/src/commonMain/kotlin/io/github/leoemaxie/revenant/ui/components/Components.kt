@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.leoemaxie.revenant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leoemaxie.revenant.ui.theme.Metrics
import io.github.leoemaxie.revenant.ui.theme.Palette
import io.github.leoemaxie.revenant.ui.theme.Spacing
import io.github.leoemaxie.revenant.ui.theme.Type

/** A [Type] style with no color of its own, for text inside a Material component that sets it. */
private fun TextStyle.inherit(): TextStyle = copy(color = Color.Unspecified)

/** Plain text in one of the [Type] styles. */
@Composable
fun Txt(
    text: String,
    style: TextStyle = Type.Body,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(text = text, modifier = modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** A one pixel rule that separates regions. */
@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Palette.Outline))
}

/** The vertical counterpart of [Divider]. */
@Composable
fun VerticalDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxHeight().width(1.dp).background(Palette.Outline))
}

/** A card: a lighter surface with a hairline border, as Windows 11 and Material both draw them. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    accent: Color = Palette.Outline,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        shape = Metrics.CardShape,
        colors = CardDefaults.cardColors(containerColor = Palette.Surface, contentColor = Palette.Mist),
        border = BorderStroke(1.dp, accent),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.L),
            verticalArrangement = Arrangement.spacedBy(Spacing.S),
            content = content,
        )
    }
}

/** A heading with its content in a card under it. */
@Composable
fun Section(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        Txt(title, Type.Heading, Modifier.padding(start = Spacing.Xs))
        Panel(Modifier.fillMaxWidth(), content = content)
    }
}

/** Visual weight of an [ActionButton]. */
enum class ButtonKind { PRIMARY, SECONDARY, QUIET }

/**
 * A button. [ButtonKind.PRIMARY] is the filled accent button, [ButtonKind.SECONDARY] the standard
 * one and [ButtonKind.QUIET] the low emphasis one. On desktop buttons are 32 points high with 4
 * point corners; on phones they follow Material's size and shape.
 */
@Composable
fun ActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.SECONDARY,
    enabled: Boolean = true,
) {
    val sized = if (Metrics.desktop) modifier.height(Metrics.ControlHeight) else modifier
    val padding = PaddingValues(horizontal = Metrics.pick(Spacing.L, Spacing.Xl))
    val shape = Metrics.ControlShape
    val outline = BorderStroke(1.dp, Palette.Outline)
    val text: @Composable RowScope.() -> Unit = { Text(label, style = Type.Label.inherit(), maxLines = 1) }
    when (kind) {
        ButtonKind.PRIMARY -> {
            Button(
                onClick = onClick,
                modifier = sized,
                enabled = enabled,
                shape = shape,
                contentPadding = padding,
                content = text,
            )
        }

        ButtonKind.SECONDARY -> {
            FilledTonalButton(
                onClick = onClick,
                modifier = sized,
                enabled = enabled,
                shape = shape,
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = Palette.SurfaceRaised,
                        contentColor = Palette.Mist,
                    ),
                border = if (Metrics.desktop) outline else null,
                contentPadding = padding,
                content = text,
            )
        }

        ButtonKind.QUIET -> {
            if (Metrics.desktop) {
                OutlinedButton(
                    onClick = onClick,
                    modifier = sized,
                    enabled = enabled,
                    shape = shape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Mist),
                    border = outline,
                    contentPadding = padding,
                    content = text,
                )
            } else {
                TextButton(
                    onClick = onClick,
                    modifier = sized,
                    enabled = enabled,
                    shape = shape,
                    contentPadding = padding,
                    content = text,
                )
            }
        }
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
 * One destination in the sidebar, or a choice in a list such as the playground stories. The
 * selected item is tinted, and on desktop it also shows the accent bar of Windows 11 navigation.
 * A [count] above zero shows as a red badge.
 */
@Composable
fun NavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 0,
    icon: ImageVector? = null,
) {
    val container = if (selected) Palette.Scheme.secondaryContainer else Color.Transparent
    val content = if (selected) Palette.Scheme.onSecondaryContainer else Palette.Mist
    Surface(
        onClick = onClick,
        modifier =
            modifier
                .heightIn(min = Metrics.NavHeight)
                .semantics {
                    role = Role.Tab
                    this.selected = selected
                },
        shape = Metrics.NavShape,
        color = container,
        contentColor = content,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Metrics.NavHeight)
                .drawSelectionBar(selected && Metrics.desktop, Palette.Ectoplasm)
                .padding(horizontal = Spacing.M, vertical = Spacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.M),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(ICON_SIZE))
            Txt(label, Type.Label.copy(color = content), Modifier.weight(1f), maxLines = 1)
            if (count > 0) Badge(count.toString(), Palette.Blood)
        }
    }
}

/** The short accent bar on the left of the selected sidebar item, as in Windows 11 navigation. */
private fun Modifier.drawSelectionBar(
    show: Boolean,
    color: Color,
): Modifier =
    if (!show) {
        this
    } else {
        drawWithContent {
            drawContent()
            val barHeight = size.height * SELECTION_BAR_SHARE
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, (size.height - barHeight) / 2),
                size = Size(SELECTION_BAR_WIDTH.toPx(), barHeight),
                cornerRadius = CornerRadius(SELECTION_BAR_WIDTH.toPx() / 2),
            )
        }
    }

/**
 * A list entry: a card with a coloured edge. The selected entry is tinted. Hover, press and focus
 * states come from the Material surface.
 */
@Composable
fun ListRow(
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics { this.selected = selected },
        shape = Metrics.FieldShape,
        color = if (selected) Palette.Scheme.secondaryContainer else Palette.Surface,
        contentColor = Palette.Mist,
        border = BorderStroke(1.dp, if (selected) Palette.Ectoplasm else Palette.Outline),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(EDGE_WIDTH).fillMaxHeight().background(accent))
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.M, vertical = Spacing.M),
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                content = content,
            )
        }
    }
}

/**
 * A segmented control for a choice between a few short items, such as two views of the same data.
 * For a setting with several or long choices use [Choice].
 */
@Composable
fun <T> Tabs(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(if (Metrics.desktop) modifier else modifier.fillMaxWidth()) {
        items.forEachIndexed { index, item ->
            SegmentedButton(
                selected = item == selected,
                onClick = { onSelect(item) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = items.size),
                label = { Text(label(item), style = Type.Label.inherit(), maxLines = 1) },
            )
        }
    }
}

/**
 * A setting with one value out of several. Desktop shows a drop down, as Windows settings do. On a
 * phone, up to three choices show as a segmented control and more become a drop down.
 */
@Composable
fun <T> Choice(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!Metrics.desktop && items.size <= SEGMENT_LIMIT) {
        Tabs(items, selected, label, onSelect, modifier)
        return
    }
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { open = true },
            modifier = if (Metrics.desktop) Modifier.height(Metrics.ControlHeight) else Modifier,
            shape = Metrics.ControlShape,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Mist),
            border = BorderStroke(1.dp, Palette.Outline),
            contentPadding = PaddingValues(start = Spacing.M, end = Spacing.S),
        ) {
            Text(label(selected), style = Type.Label.inherit(), maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { item ->
                val mark: (@Composable () -> Unit)? =
                    if (item == selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    }
                DropdownMenuItem(
                    text = { Text(label(item), style = Type.Body.inherit()) },
                    onClick = {
                        open = false
                        onSelect(item)
                    },
                    leadingIcon = mark,
                )
            }
        }
    }
}

/** A title with an optional explanation on the left and its control on the right. */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    control: @Composable () -> Unit,
) {
    if (!Metrics.desktop) {
        // A phone has no room for the control beside the text. A wide control, such as a segmented
        // button, would squeeze the title into a column one letter wide. Stack them instead.
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                Txt(title, Type.Label)
                description?.let { Txt(it, Type.Caption) }
            }
            control()
        }
        return
    }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.L),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            Txt(title, Type.Label)
            description?.let { Txt(it, Type.Caption) }
        }
        control()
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
 * Shows a comparison, one line per row, with a symbol column for lost and added lines. It sits
 * inside a card, so it is drawn as an inset with the window color and no border of its own.
 */
@Composable
fun DiffBlock(
    lines: List<DiffLine>,
    modifier: Modifier = Modifier,
    maxLines: Int = 60,
    showMarks: Boolean = true,
    highlightFor: @Composable (LineMark) -> Color = { defaultHighlight(it) },
    description: String = diffDescription(lines),
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(Metrics.FieldShape)
                .background(Palette.Background)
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

@Composable
@ReadOnlyComposable
private fun defaultHighlight(mark: LineMark): Color =
    when (mark) {
        LineMark.LOST -> Palette.LostLine
        LineMark.ADDED -> Palette.KeptLine
        LineMark.SAME -> Color.Transparent
    }

@Composable
@ReadOnlyComposable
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

/** A check box with its label. The whole row toggles it. */
@Composable
fun CheckRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(Metrics.FieldShape)
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onToggle)
                .padding(Spacing.S),
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            Txt(label, Type.Label)
            content()
        }
    }
}

/** A setting that is on or off, with a one line explanation and the switch at the trailing edge. */
@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    val alpha = if (enabled) 1f else DISABLED_ALPHA
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(Metrics.FieldShape)
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
                .padding(vertical = Spacing.S),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.L),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            Txt(label, Type.Label.copy(color = Palette.Mist.copy(alpha = alpha)))
            description?.let { Txt(it, Type.Caption) }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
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
    val state = rememberTextFieldState(value)
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onValueChange)
    // The caller owns the text. Push its changes into the field and report the user's typing back.
    LaunchedEffect(value) {
        if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { typed -> if (typed != latestValue) latestChange(typed) }
    }
    Box(
        modifier =
            modifier
                .heightIn(min = Metrics.ControlHeight)
                .clip(Metrics.FieldShape)
                .background(Palette.Background)
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused) Palette.Ectoplasm else Palette.Outline,
                    Metrics.FieldShape,
                ).padding(horizontal = Spacing.M, vertical = Spacing.S),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) Txt(placeholder, Type.Body.copy(color = Palette.Faded))
        BasicTextField(
            state = state,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = Type.Body,
            cursorBrush = SolidColor(Palette.Ectoplasm),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { onDone() },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = label }
                    .onFocusChanged { focus ->
                        if (focused && !focus.isFocused) onFocusLost()
                        focused = focus.isFocused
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

/** A small value, such as a file extension. With [onRemove] set, pressing it removes the value. */
@Composable
fun Chip(
    label: String,
    onRemove: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(CHIP_RADIUS)
    if (onRemove == null) {
        Surface(shape = shape, color = Palette.SurfaceRaised) {
            Txt(label, Type.Label, Modifier.padding(horizontal = Spacing.M, vertical = Spacing.Xs))
        }
    } else {
        InputChip(
            selected = false,
            onClick = onRemove,
            label = { Text(label, style = Type.Label.inherit(), maxLines = 1) },
            modifier = Modifier.semantics { contentDescription = "Remove $label" },
            trailingIcon = {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(CHIP_ICON))
            },
            shape = shape,
        )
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

/** A label on the left and its value on the right, for lists of counts. */
@Composable
fun ValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = Spacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.L),
    ) {
        Txt(label, Type.Body, Modifier.weight(1f))
        Txt(value, Type.Label)
    }
}

/**
 * A bar chart built from layouts, one bar per value with its count above and its label underneath.
 * The chart has a content description that reads every value, so it is not only visual.
 */
@Composable
fun BarChart(
    values: List<Int>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    description: String,
) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(
        modifier.fillMaxWidth().semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { index, value ->
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
            ) {
                Box(Modifier.fillMaxWidth().height(CHART_HEIGHT), contentAlignment = Alignment.BottomCenter) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (value > 0) Txt(value.toString(), Type.Caption)
                        Box(
                            Modifier
                                .fillMaxWidth(BAR_SHARE)
                                .height(if (value == 0) EMPTY_BAR else BAR_AREA * (value.toFloat() / max))
                                .clip(RoundedCornerShape(topStart = BAR_RADIUS, topEnd = BAR_RADIUS))
                                .background(if (value == 0) Palette.Outline else Palette.Ectoplasm),
                        )
                    }
                }
                Txt(
                    labels.getOrElse(index) { "" },
                    Type.Caption.copy(textAlign = TextAlign.Center),
                    Modifier.fillMaxWidth(),
                    maxLines = 1,
                )
            }
        }
    }
}

private val SELECTION_BAR_WIDTH = 3.dp
private const val SELECTION_BAR_SHARE = 0.55f
private val EDGE_WIDTH = 3.dp
private val ICON_SIZE = 20.dp
private val MARK_COLUMN = 20.dp
private val CHIP_RADIUS = 8.dp
private val CHIP_ICON = 16.dp
private val CHART_HEIGHT = 112.dp
private val BAR_AREA = 88.dp
private val EMPTY_BAR = 2.dp
private val BAR_RADIUS = 4.dp
private const val BAR_SHARE = 0.55f
private const val SEGMENT_LIMIT = 3
private const val DISABLED_ALPHA = 0.4f
private const val BADGE_FILL_ALPHA = 0.15f
