package com.isycat.ditto3d.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.PressureCurve
import com.isycat.ditto3d.core.PressureCurvePreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.canvasPointerDrag
import kotlin.math.hypot

private const val CURVE_SAMPLES = 48
private const val CURVE_GRID_STEPS = 4
private const val POINT_HIT_PX = 16f
private const val MAX_TEST_STROKE_POINTS = 96
private const val MAX_TEST_STROKE_PX = 18f
private const val PERCENT_SCALE = 100
private val CURVE_WIDTH = 260.dp
private val CURVE_HEIGHT = 144.dp
private val HEADING_HEIGHT = 40.dp
private val PAD_SHAPE = RoundedCornerShape(12.dp)

/** The curves from pressure to radius and strength, and beside them a pad that shows what the pen does with them. */
@Composable
internal fun PenCurveAndPad(prefs: PenTabletPreferences, update: ((PenTabletPreferences) -> PenTabletPreferences) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(32.dp)) {
        PenCurves(prefs, update, Modifier.width(CURVE_WIDTH))
        LivePenTestPad(prefs, Modifier.weight(1f))
    }
}

@Composable
private fun PartName(name: String, modifier: Modifier = Modifier) =
    Text(name, modifier, Ditto.type.small.copy(fontWeight = FontWeight.SemiBold), Ditto.colors.primary, lines = 2)

@Composable
private fun PenCurves(prefs: PenTabletPreferences, update: ((PenTabletPreferences) -> PenTabletPreferences) -> Unit, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        var ofStrength by remember { mutableStateOf(false) }
        val curve = if (ofStrength) prefs.strengthCurve else prefs.radiusCurve
        val setCurve: (PressureCurve) -> Unit = { next ->
            update { if (ofStrength) it.copy(strengthCurve = next) else it.copy(radiusCurve = next) }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = HEADING_HEIGHT), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            PartName(Ditto3dStrings.prefPenCurveTitle(), Modifier.weight(1f))
            ButtonGroup(
                listOf(Choice(false, Ditto3dStrings.brushRadius()), Choice(true, Ditto3dStrings.brushStrength())),
                ofStrength,
                { ofStrength = it },
            )
        }
        PressureCurveCanvas(curve = curve, onChange = setCurve)
        ButtonGroup(
            listOf(
                Choice(PressureCurvePreset.Linear, Ditto3dStrings.prefCurveLinear()),
                Choice(PressureCurvePreset.Soft, Ditto3dStrings.prefCurveSoft()),
                Choice(PressureCurvePreset.Firm, Ditto3dStrings.prefCurveFirm()),
                Choice(PressureCurvePreset.SCurve, Ditto3dStrings.prefCurveSCurve()),
            ),
            curve.preset,
            { setCurve(PressureCurve.preset(it)) },
        )
    }

@Composable
private fun PressureCurveCanvas(curve: PressureCurve, onChange: (PressureCurve) -> Unit) {
    val colors = Ditto.colors
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var draggedIndex by remember { mutableIntStateOf(-1) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(CURVE_HEIGHT)
            .clip(PAD_SHAPE)
            .background(colors.well)
            .onSizeChanged { canvasSize = it }
            .canvasPointerDrag(
                onPress = { sample ->
                    val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                    val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                    val hitIdx = curve.points.indexOfFirst { pt ->
                        hypot(pt.x * w - sample.x, (1f - pt.y) * h - sample.y) <= POINT_HIT_PX
                    }
                    when {
                        sample.secondary && hitIdx >= 0 -> onChange(curve.withRemovedPoint(hitIdx))
                        hitIdx >= 0 -> draggedIndex = hitIdx
                        else -> {
                            val nx = (sample.x / w).coerceIn(0f, 1f)
                            val ny = (1f - sample.y / h).coerceIn(0f, 1f)
                            val added = curve.withAddedPoint(nx, ny)
                            onChange(added)
                            draggedIndex = added.points.indexOfFirst { hypot(it.x - nx, it.y - ny) < 0.05f }
                        }
                    }
                },
                onDrag = { sample ->
                    if (draggedIndex in curve.points.indices) {
                        val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                        val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                        onChange(curve.withMovedPoint(draggedIndex, sample.x / w, 1f - sample.y / h))
                    }
                },
                onRelease = { draggedIndex = -1 },
            ),
    ) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val w = size.width
            val h = size.height
            for (i in 1 until CURVE_GRID_STEPS) {
                val gx = w * i / CURVE_GRID_STEPS
                val gy = h * i / CURVE_GRID_STEPS
                drawLine(colors.outlineVariant, Offset(gx, 0f), Offset(gx, h), 1f)
                drawLine(colors.outlineVariant, Offset(0f, gy), Offset(w, gy), 1f)
            }
            drawLine(colors.outlineVariant, Offset(0f, h), Offset(w, 0f), 1f)
            val path = Path()
            for (i in 0..CURVE_SAMPLES) {
                val u = i.toFloat() / CURVE_SAMPLES
                val v = curve.evaluate(u)
                val px = u * w
                val py = (1f - v) * h
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, color = colors.primary, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
            for ((idx, pt) in curve.points.withIndex()) {
                val cx = pt.x * w
                val cy = (1f - pt.y) * h
                val active = idx == draggedIndex
                drawCircle(color = colors.well, radius = if (active) 7f else 5.5f, center = Offset(cx, cy))
                drawCircle(
                    color = if (active) colors.onSurface else colors.primary,
                    radius = if (active) 6f else 4.5f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2f),
                )
            }
        }
    }
}

private data class TestDot(val x: Float, val y: Float, val radiusPx: Float, val alpha: Float)

@Composable
private fun LivePenTestPad(prefs: PenTabletPreferences, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(6.dp)) {
    val colors = Ditto.colors
    var lastPressure by remember { mutableFloatStateOf(0f) }
    var lastStylus by remember { mutableStateOf(false) }
    var dots by remember { mutableStateOf<List<TestDot>>(emptyList()) }

    val rPct = (prefs.radiusMultiplier(lastPressure, isStylus = true) * PERCENT_SCALE).toInt()
    val sPct = (prefs.strengthMultiplier(lastPressure, isStylus = true) * PERCENT_SCALE).toInt()
    val pPct = (lastPressure * PERCENT_SCALE).toInt()

    Row(Modifier.fillMaxWidth().heightIn(min = HEADING_HEIGHT), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        PartName(Ditto3dStrings.prefPenTestPad(), Modifier.weight(1f))
        val pen = if (lastStylus) " (${Ditto3dStrings.prefPenStylus()})" else ""
        Text("$pPct% \u00B7 R $rPct% \u00B7 S $sPct%$pen", style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(CURVE_HEIGHT)
            .clip(PAD_SHAPE)
            .background(colors.well)
            .canvasPointerDrag(
                onPress = { s ->
                    lastPressure = s.pressure
                    lastStylus = s.isStylus
                    val r = MAX_TEST_STROKE_PX * prefs.radiusMultiplier(s.pressure, isStylus = true)
                    val a = prefs.strengthMultiplier(s.pressure, isStylus = true)
                    dots = listOf(TestDot(s.x, s.y, r, a))
                },
                onDrag = { s ->
                    lastPressure = s.pressure
                    lastStylus = s.isStylus
                    val r = MAX_TEST_STROKE_PX * prefs.radiusMultiplier(s.pressure, isStylus = true)
                    val a = prefs.strengthMultiplier(s.pressure, isStylus = true)
                    dots = (dots + TestDot(s.x, s.y, r, a)).takeLast(MAX_TEST_STROKE_POINTS)
                },
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            for (dot in dots) {
                drawCircle(
                    color = colors.primary.copy(alpha = dot.alpha.coerceIn(0.12f, 1f)),
                    radius = dot.radiusPx.coerceAtLeast(1.5f),
                    center = Offset(dot.x, dot.y),
                )
            }
        }
    }
}
