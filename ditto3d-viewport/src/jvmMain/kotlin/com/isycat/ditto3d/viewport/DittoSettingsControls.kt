package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.rememberHover
import java.awt.Cursor

private val PILL_SHAPE = RoundedCornerShape(50)
private val SWITCH_W = 44.dp
private val SWITCH_H = 26.dp
private val THUMB_ON = 20.dp
private val THUMB_OFF = 14.dp
private val PILL_CONTROL_H = 30.dp
private val CAPSULE_TRACK_H = 12.dp
private val BADGE_SHAPE = RoundedCornerShape(7.dp)

/**
 * Clean Material 3 settings row matching `dittoCAD` Settings: left-aligned title + muted subtitle,
 * right-aligned Material 3 control (switch, pill dropdown, pill segmented buttons, or capsule slider).
 */
@Composable
fun DittoSettingRow(label: String, modifier: Modifier = Modifier, description: String? = null, control: @Composable RowScope.() -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(label, style = type.label, color = colors.text)
            if (!description.isNullOrBlank()) {
                Label(description, style = type.small, color = colors.textMuted, maxLines = 2)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = control,
        )
    }
}

/**
 * Material 3 pill toggle switch matching `dittoCAD`'s Settings switches:
 * lavender filled track + dark circular thumb on right when ON; outlined dark track + muted thumb on left when OFF.
 */
@Composable
fun DittoSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val hover = rememberHover()
    val trackBg = when {
        checked -> colors.accent
        hover.hovered -> colors.hover
        else -> colors.field
    }
    val borderCol = if (checked) colors.accent else colors.borderStrong
    val thumbColor = if (checked) colors.window else colors.textSecondary
    val thumbSize = if (checked) THUMB_ON else THUMB_OFF

    Box(
        modifier = modifier
            .size(SWITCH_W, SWITCH_H)
            .clip(PILL_SHAPE)
            .background(trackBg)
            .border(1.5.dp, borderCol, PILL_SHAPE)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null) { onCheckedChange(!checked) }
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(horizontal = if (checked) 0.dp else 2.dp)
                .size(thumbSize)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

/**
 * Material 3 pill-rounded segmented button group (`Selection | Cursor | View`) matching `dittoCAD`.
 */
@Composable
fun <T> DittoPillSegmented(selected: T, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    Row(
        modifier = modifier
            .height(PILL_CONTROL_H)
            .clip(PILL_SHAPE)
            .background(colors.field)
            .border(1.dp, colors.borderStrong, PILL_SHAPE),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { idx, opt ->
            val isSel = opt == selected
            val hover = rememberHover()
            val bg = when {
                isSel -> colors.selection
                hover.hovered -> colors.hover
                else -> Color.Transparent
            }
            if (idx > 0) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.borderStrong))
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .background(bg)
                    .hoverable(hover.source)
                    .clickable(hover.source, indication = null) { onSelect(opt) }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(
                    text = label(opt),
                    style = type.small,
                    color = if (isSel) colors.accent else colors.text,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Material 3 pill-rounded dropdown trigger matching `dittoCAD` Settings dropdowns.
 */
@Composable
fun <T> DittoPillDropdown(selected: T, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    var open by remember { mutableStateOf(false) }

    Box(modifier) {
        Row(
            modifier = Modifier
                .height(PILL_CONTROL_H)
                .clip(PILL_SHAPE)
                .background(if (hover.hovered || open) colors.hover else colors.field)
                .border(1.dp, if (open) colors.accent else colors.borderStrong, PILL_SHAPE)
                .hoverable(hover.source)
                .clickable(hover.source, indication = null) { open = true }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Label(label(selected), style = type.small, color = colors.accent, maxLines = 1)
            Icon(Icons.ChevronDown, size = 12.dp, tint = colors.accent)
        }
        if (open) {
            ActionBarPopupMenu(
                onDismiss = { open = false },
                preferAbove = false,
                alignEnd = true,
                items = options.map { opt ->
                    MenuItem(label(opt), checked = opt == selected) { onSelect(opt) }
                },
            )
        }
    }
}

/**
 * Material 3 capsule progress slider paired with a dark numeric readout badge matching `dittoCAD`.
 */
@Composable
fun DittoCapsuleSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    formatValue: (Float) -> String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-6f)
    val clamped = value.coerceIn(range.start, range.endInclusive)
    val frac = ((clamped - range.start) / span).coerceIn(0f, 1f)
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val resizeCursor = remember { PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)) }

    Row(
        modifier = modifier.width(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(148.dp)
                .height(CAPSULE_TRACK_H)
                .clip(PILL_SHAPE)
                .background(colors.field)
                .drawBehind {
                    val fillW = (size.width * frac).coerceIn(0f, size.width)
                    if (fillW > 1f) {
                        val r = size.height * 0.5f
                        drawRoundRect(
                            color = colors.accent,
                            topLeft = Offset.Zero,
                            size = Size(fillW, size.height),
                            cornerRadius = CornerRadius(r, r),
                        )
                    }
                }
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerHoverIcon(resizeCursor)
                .canvasPointerDrag(
                    onPress = { s ->
                        val next = range.start + (s.x / trackWidthPx).coerceIn(0f, 1f) * span
                        onChange(next)
                    },
                    onDrag = { s ->
                        val next = range.start + (s.x / trackWidthPx).coerceIn(0f, 1f) * span
                        onChange(next)
                    },
                ),
        )
        Box(
            modifier = Modifier
                .widthIn(min = 52.dp)
                .height(26.dp)
                .clip(BADGE_SHAPE)
                .background(colors.field)
                .border(1.dp, colors.border, BADGE_SHAPE)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Label(formatValue(clamped), style = type.mono, color = colors.text, maxLines = 1)
        }
    }
}
