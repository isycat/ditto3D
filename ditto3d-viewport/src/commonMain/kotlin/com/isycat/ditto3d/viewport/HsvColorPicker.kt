package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.TextInput
import toolkit.ui.rememberHover
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_BYTE = 255
private const val HUE_CIRCLE = 360f
private const val HUE_SECTOR = 60f
private const val SECTOR_2 = 2f
private const val SECTOR_3 = 3f
private const val SECTOR_4 = 4f
private const val SECTOR_5 = 5f
private const val LUMA_RED = 0.2126f
private const val LUMA_GREEN = 0.7152f
private const val LUMA_BLUE = 0.0722f
private const val LUMA_LIGHT = 0.55f
private const val DARK_INK = 0xCC000000
private const val LIGHT_INK = 0xDDFFFFFF
private const val HEX_LEN = 6
private const val HEX_RADIX = 16
private val SWATCH_HEIGHT = 26.dp
private val POPUP_WIDTH = 248.dp
private val POPUP_GAP = 16.dp
private val POPUP_CORNER = 10.dp
private val SQUARE_HEIGHT = 120.dp

/**
 * Unambiguous labeled PBR channel toggle chips (replaces cryptic single-letter `C R M H E` buttons).
 */
data class ChannelChipItem(
    val label: String,
    val enabled: Boolean,
    val dotColor: Color,
    val onRemove: (() -> Unit)? = null,
    val contextMenuItems: (() -> List<MenuItem>)? = null,
    val onToggle: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelToggleChips(items: List<ChannelChipItem>, modifier: Modifier = Modifier, trailingContent: (@Composable () -> Unit)? = null) {
    val colors = LocalColors.current
    val type = LocalType.current
    val chipShape = RoundedCornerShape(5.dp)
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (item in items) {
            val hover = rememberHover()
            var menuOpen by remember { mutableStateOf(false) }
            val bg = when {
                item.enabled -> item.dotColor.copy(alpha = if (hover.hovered) 0.30f else 0.22f)
                hover.hovered -> item.dotColor.copy(alpha = 0.12f)
                else -> colors.field
            }
            val borderCol = when {
                item.enabled -> item.dotColor.copy(alpha = 0.82f)
                hover.hovered -> item.dotColor.copy(alpha = 0.45f)
                else -> colors.border
            }
            val textCol = when {
                item.enabled -> colors.text
                hover.hovered -> colors.textSecondary
                else -> colors.textMuted
            }
            val menuMod = if (item.contextMenuItems != null) {
                Modifier.onSecondaryClick { menuOpen = true }
            } else {
                Modifier
            }
            Box {
                Row(
                    modifier = Modifier
                        .height(22.dp)
                        .clip(chipShape)
                        .background(bg)
                        .border(1.dp, borderCol, chipShape)
                        .hoverable(hover.source)
                        .then(menuMod)
                        .clickable(hover.source, indication = null, onClick = item.onToggle)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(start = 8.dp, end = if (item.onRemove != null) 4.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Label(item.label, style = type.small, color = textCol)
                    val removeAction = item.onRemove
                    if (removeAction != null) {
                        val removeHover = rememberHover()
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(if (removeHover.hovered) colors.error.copy(alpha = 0.25f) else Color.Transparent)
                                .hoverable(removeHover.source)
                                .clickable(removeHover.source, indication = null, onClick = removeAction)
                                .pointerHoverIcon(PointerIcon.Hand),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                icon = Icons.Close,
                                size = 9.dp,
                                tint = if (removeHover.hovered) colors.error else colors.textMuted,
                            )
                        }
                    }
                }
                if (menuOpen && item.contextMenuItems != null) {
                    val menuItems = item.contextMenuItems.invoke()
                    if (menuItems.isNotEmpty()) {
                        ActionBarPopupMenu(items = menuItems, onDismiss = { menuOpen = false }, preferAbove = false)
                    } else {
                        menuOpen = false
                    }
                }
            }
        }
        trailingContent?.invoke()
    }
}

/**
 * Color field row matching `dittoCAD`'s `MaterialField.kt`:
 * - Full-width solid color swatch with uppercase hex code in adaptive dark/light ink directly on it
 * - Clicking opens a floating HSV + Hex popup **beside** the Inspector (never pushing panel rows around)
 * - Escape or outside click closes it cleanly; all drag input stays routed through `PointerSteps.canvasPointerDrag`
 */
@Composable
fun HsvColorFieldRow(
    label: String,
    r: Float,
    g: Float,
    b: Float,
    onChange: (r: Float, g: Float, b: Float) -> Unit,
    modifier: Modifier = Modifier,
    tooltip: String? = null,
) {
    TippedFieldRow(label = label, tooltip = tooltip, modifier = modifier) {
        HsvColorPicker(r = r, g = g, b = b, onChange = onChange, modifier = Modifier.weight(1f))
    }
}

@Composable
fun HsvColorPicker(r: Float, g: Float, b: Float, onChange: (r: Float, g: Float, b: Float) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }

    Box(modifier) {
        DittoColorSwatch(
            r = r,
            g = g,
            b = b,
            open = open,
            onToggle = { open = !open },
            modifier = Modifier.fillMaxWidth(),
        )
        if (open) {
            BesideColorPopup(
                r = r,
                g = g,
                b = b,
                onChange = onChange,
                onDismiss = { open = false },
            )
        }
    }
}

@Composable
private fun DittoColorSwatch(r: Float, g: Float, b: Float, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    val fill = Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    val ink = inkOn(fill)
    val border = if (open) colors.accent else colors.borderStrong
    val shape = RoundedCornerShape(6.dp)

    Row(
        modifier = modifier
            .height(SWATCH_HEIGHT)
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .clickable(onClick = onToggle)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(formatHexRgb(r, g, b), style = type.small, color = ink, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun BesideColorPopup(r: Float, g: Float, b: Float, onChange: (Float, Float, Float) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    val gapPx = with(density) { POPUP_GAP.roundToPx() }
    val shape = RoundedCornerShape(POPUP_CORNER)
    val hsv = remember(r, g, b) { rgbToHsv(r, g, b) }
    var keptHue by remember { mutableStateOf(hsv.first) }
    if (hsv.second > 0.01f && hsv.third > 0.01f) keptHue = hsv.first
    val sat = hsv.second
    val value = hsv.third

    Popup(
        popupPositionProvider = remember(gapPx) { BesidePanelPositionProvider(gapPx) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
        Column(
            modifier = Modifier
                .width(POPUP_WIDTH)
                .shadow(10.dp, shape)
                .clip(shape)
                .background(colors.panelRaised)
                .border(1.dp, colors.borderStrong, shape)
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                }
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SvSquarePicker(hue = keptHue, sat = sat, value = value) { nextS, nextV ->
                val (nr, ng, nb) = hsvToRgb(keptHue, nextS, nextV)
                onChange(nr, ng, nb)
            }
            HueBarPicker(hue = keptHue) { nextH ->
                keptHue = nextH
                val activeS = if (sat < 0.01f) 1f else sat
                val activeV = if (value < 0.01f) 1f else value
                val (nr, ng, nb) = hsvToRgb(nextH, activeS, activeV)
                onChange(nr, ng, nb)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Label("Hex", style = LocalType.current.small, color = colors.textSecondary)
                TextInput(
                    value = formatHexRgb(r, g, b),
                    onCommit = { typed ->
                        parseHexRgb(typed)?.let { (nr, ng, nb) ->
                            val parsedHsv = rgbToHsv(nr, ng, nb)
                            if (parsedHsv.second > 0.01f) keptHue = parsedHsv.first
                            onChange(nr, ng, nb)
                        }
                    },
                    selectOnFocus = true,
                    onEscape = onDismiss,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private class BesidePanelPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val left = anchorBounds.left - gapPx - popupContentSize.width
        val right = (anchorBounds.right + gapPx).coerceAtMost(windowSize.width - popupContentSize.width)
        val top = anchorBounds.top.coerceAtMost(windowSize.height - popupContentSize.height)
        return IntOffset(if (left >= 0) left else right.coerceAtLeast(0), top.coerceAtLeast(0))
    }
}

@Composable
private fun SvSquarePicker(hue: Float, sat: Float, value: Float, onPick: (Float, Float) -> Unit) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(6.dp)
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val pureHue = remember(hue) {
        val (hr, hg, hb) = hsvToRgb(hue, 1f, 1f)
        Color(hr, hg, hb)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(SQUARE_HEIGHT)
            .clip(shape)
            .border(1.dp, colors.border, shape)
            .onSizeChanged { sizePx = it }
            .canvasPointerDrag(
                onPress = { s ->
                    val w = sizePx.width.toFloat().coerceAtLeast(1f)
                    val h = sizePx.height.toFloat().coerceAtLeast(1f)
                    onPick((s.x / w).coerceIn(0f, 1f), (1f - s.y / h).coerceIn(0f, 1f))
                },
                onDrag = { s ->
                    val w = sizePx.width.toFloat().coerceAtLeast(1f)
                    val h = sizePx.height.toFloat().coerceAtLeast(1f)
                    onPick((s.x / w).coerceIn(0f, 1f), (1f - s.y / h).coerceIn(0f, 1f))
                },
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, pureHue)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val cx = sat * size.width
            val cy = (1f - value) * size.height
            drawCircle(Color.Black, radius = 6f, center = Offset(cx, cy), style = Stroke(width = 2.5f))
            drawCircle(Color.White, radius = 5f, center = Offset(cx, cy), style = Stroke(width = 1.5f))
        }
    }
}

@Composable
private fun HueBarPicker(hue: Float, onPick: (Float) -> Unit) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(4.dp)
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val rainbow = remember {
        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(shape)
            .border(1.dp, colors.border, shape)
            .onSizeChanged { sizePx = it }
            .canvasPointerDrag(
                onPress = { s ->
                    val w = sizePx.width.toFloat().coerceAtLeast(1f)
                    onPick((s.x / w).coerceIn(0f, 1f) * HUE_CIRCLE)
                },
                onDrag = { s ->
                    val w = sizePx.width.toFloat().coerceAtLeast(1f)
                    onPick((s.x / w).coerceIn(0f, 1f) * HUE_CIRCLE)
                },
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.horizontalGradient(rainbow))
            val cx = (hue / HUE_CIRCLE).coerceIn(0f, 1f) * size.width
            drawLine(Color.White, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 3f)
        }
    }
}

private fun inkOn(fill: Color): Color =
    if (LUMA_RED * fill.red + LUMA_GREEN * fill.green + LUMA_BLUE * fill.blue > LUMA_LIGHT) Color(DARK_INK) else Color(LIGHT_INK)

private fun formatHexRgb(r: Float, g: Float, b: Float): String {
    val ri = (r.coerceIn(0f, 1f) * MAX_BYTE).roundToInt()
    val gi = (g.coerceIn(0f, 1f) * MAX_BYTE).roundToInt()
    val bi = (b.coerceIn(0f, 1f) * MAX_BYTE).roundToInt()
    return "#" + listOf(ri, gi, bi).joinToString("") { it.toString(HEX_RADIX).padStart(2, '0').uppercase() }
}

private fun parseHexRgb(text: String): Triple<Float, Float, Float>? {
    val clean = text.trim().removePrefix("#")
    if (clean.length != HEX_LEN) return null
    val rgb = clean.toIntOrNull(HEX_RADIX) ?: return null
    val r = ((rgb ushr 16) and MAX_BYTE) / MAX_BYTE.toFloat()
    val g = ((rgb ushr 8) and MAX_BYTE) / MAX_BYTE.toFloat()
    val b = (rgb and MAX_BYTE) / MAX_BYTE.toFloat()
    return Triple(r, g, b)
}

private fun rgbToHsv(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
    val cr = r.coerceIn(0f, 1f)
    val cg = g.coerceIn(0f, 1f)
    val cb = b.coerceIn(0f, 1f)
    val maxC = max(cr, max(cg, cb))
    val minC = min(cr, min(cg, cb))
    val delta = maxC - minC
    val h = when {
        delta < 1e-5f -> 0f
        maxC == cr -> HUE_SECTOR * (((cg - cb) / delta) % 6f)
        maxC == cg -> HUE_SECTOR * (((cb - cr) / delta) + 2f)
        else -> HUE_SECTOR * (((cr - cg) / delta) + 4f)
    }.let { if (it < 0f) it + HUE_CIRCLE else it }
    val s = if (maxC < 1e-5f) 0f else delta / maxC
    return Triple(h, s, maxC)
}

private fun hsvToRgb(h: Float, s: Float, v: Float): Triple<Float, Float, Float> {
    val c = v * s
    val x = c * (1f - abs((h / HUE_SECTOR) % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        h < HUE_SECTOR -> Triple(c, x, 0f)
        h < HUE_SECTOR * SECTOR_2 -> Triple(x, c, 0f)
        h < HUE_SECTOR * SECTOR_3 -> Triple(0f, c, x)
        h < HUE_SECTOR * SECTOR_4 -> Triple(0f, x, c)
        h < HUE_SECTOR * SECTOR_5 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Triple((r1 + m).coerceIn(0f, 1f), (g1 + m).coerceIn(0f, 1f), (b1 + m).coerceIn(0f, 1f))
}
