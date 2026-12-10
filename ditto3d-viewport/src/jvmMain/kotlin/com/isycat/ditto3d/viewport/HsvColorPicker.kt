package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_BYTE = 255
private const val HUE_CIRCLE = 360f
private const val HUE_SECTOR = 60f

/**
 * Unambiguous labeled PBR channel toggle chips (replaces cryptic single-letter `C R M H E` buttons).
 */
data class ChannelChipItem(val label: String, val enabled: Boolean, val dotColor: Color, val onToggle: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelToggleChips(items: List<ChannelChipItem>, modifier: Modifier = Modifier) {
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
            val bg = when {
                item.enabled -> colors.selection
                hover.hovered -> colors.hover
                else -> colors.field
            }
            val borderCol = if (item.enabled) colors.accent else colors.border
            val textCol = if (item.enabled) colors.text else colors.textMuted
            Row(
                modifier = Modifier
                    .height(22.dp)
                    .clip(chipShape)
                    .background(bg)
                    .border(1.dp, borderCol, chipShape)
                    .hoverable(hover.source)
                    .clickable(hover.source, indication = null, onClick = item.onToggle)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (item.enabled) item.dotColor else colors.textDisabled),
                )
                Label(item.label, style = type.small, color = textCol)
            }
        }
    }
}

/**
 * Interactive Substance-style HSV Color Swatch + expandable Saturation/Value square & Hue bar
 * with hex readout (`#BCB1F1`), routed strictly through `PointerSteps.canvasPointerDrag`.
 */
@Composable
fun HsvColorPicker(r: Float, g: Float, b: Float, onChange: (r: Float, g: Float, b: Float) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    var expanded by remember { mutableStateOf(false) }
    val hsv = remember(r, g, b) { rgbToHsv(r, g, b) }
    var hue by remember { mutableStateOf(hsv.first) }
    if (hsv.second > 0.01f) hue = hsv.first
    val sat = hsv.second
    val value = hsv.third
    val hexText = formatHexRgb(r, g, b)
    val swatchShape = RoundedCornerShape(5.dp)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(swatchShape)
                .background(colors.field)
                .border(1.dp, if (expanded) colors.accent else colors.border, swatchShape)
                .clickable { expanded = !expanded }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(16.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f)))
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(3.dp)),
            )
            Label(hexText, style = type.small, color = colors.textSecondary)
            Spacer(Modifier.width(2.dp))
        }
        if (expanded) {
            SvSquarePicker(hue = hue, sat = sat, value = value) { nextS, nextV ->
                val (nr, ng, nb) = hsvToRgb(hue, nextS, nextV)
                onChange(nr, ng, nb)
            }
            HueBarPicker(hue = hue) { nextH ->
                hue = nextH
                val (nr, ng, nb) = hsvToRgb(nextH, sat, value)
                onChange(nr, ng, nb)
            }
        }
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
            .height(96.dp)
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
            drawLine(Color.White, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2.5f)
        }
    }
}

private fun formatHexRgb(r: Float, g: Float, b: Float): String {
    val ri = (r.coerceIn(0f, 1f) * MAX_BYTE).roundToInt()
    val gi = (g.coerceIn(0f, 1f) * MAX_BYTE).roundToInt()
    val bi = (b.coerceIn(0f, 1f) * MAX_BYTE).roundToInt()
    return "#%02X%02X%02X".format(ri, gi, bi)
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

private const val SECTOR_2 = 2f
private const val SECTOR_3 = 3f
private const val SECTOR_4 = 4f
private const val SECTOR_5 = 5f
