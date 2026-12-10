package com.isycat.ditto3d.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.PressureCurve
import com.isycat.ditto3d.core.PressureCurvePreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.FlatSegmentItem
import com.isycat.ditto3d.viewport.FlatSegmentedRail
import com.isycat.ditto3d.viewport.canvasPointerDrag
import toolkit.appshell.PreferencesPage
import toolkit.ui.Checkbox
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferenceRow
import toolkit.ui.PreferencesPageHeader
import toolkit.ui.ScrollColumn
import toolkit.ui.Separator
import kotlin.math.hypot

private const val CURVE_SAMPLES = 48
private const val CURVE_GRID_STEPS = 4
private const val POINT_HIT_PX = 16f
private const val MAX_TEST_STROKE_POINTS = 96
private const val MAX_TEST_STROKE_PX = 18f
private const val PERCENT_SCALE = 100

/**
 * Dedicated Settings -> Pen & Tablet preferences page:
 * - Pressure enablement & routing (Radius, Strength/Flow, Opacity) with configurable min floors
 * - Tilt & Stylus Eraser end auto-switch, stroke smoothing & spacing
 * - Interactive editable pressure response curves (Radius & Strength) with draggable control points & presets
 * - Live stylus pressure test pad showing live pressure & evaluated brush multipliers
 */
internal fun createPenTabletPreferencesPage(): PreferencesPage = PreferencesPage(
    title = Ditto3dStrings.prefPenTitle(),
    icon = Icons.Pen,
    description = Ditto3dStrings.prefPenDesc(),
    id = "ditto3d.pen",
) { modifier ->
    PenTabletSettingsContent(modifier)
}

@Composable
private fun PenTabletSettingsContent(modifier: Modifier) {
    val prefs = Ditto3dPreferencesPages.penPrefs
    val update: ((PenTabletPreferences) -> PenTabletPreferences) -> Unit = { fn ->
        Ditto3dPreferencesPages.penPrefs = fn(Ditto3dPreferencesPages.penPrefs)
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PreferencesPageHeader(
            resetTip = Ditto3dStrings.prefPenTitle(),
            enabled = prefs != PenTabletPreferences(),
            onReset = { Ditto3dPreferencesPages.penPrefs = PenTabletPreferences() },
        ) {
            Label(Ditto3dStrings.prefPenTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
        }
        ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(end = 6.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PenMappingControls(prefs, update)
                Separator()
                PenCurveSection(prefs, update)
                Separator()
                LivePenTestPad(prefs)
            }
        }
    }
}

@Composable
private fun PenMappingControls(prefs: PenTabletPreferences, update: ((PenTabletPreferences) -> PenTabletPreferences) -> Unit) {
    val defaults = PenTabletPreferences()
    PreferenceRow(
        label = Ditto3dStrings.prefPenEnable(),
        tooltip = Ditto3dStrings.prefPenDesc(),
        changed = prefs.enabled != defaults.enabled,
        defaultName = "on",
        onReset = { update { it.copy(enabled = defaults.enabled) } },
    ) {
        Checkbox(prefs.enabled, onChange = { on -> update { it.copy(enabled = on) } })
        Spacer(Modifier.weight(1f))
    }
    PreferenceRow(
        label = Ditto3dStrings.prefPressureRadius(),
        tooltip = Ditto3dStrings.prefPenRadiusTip(),
        changed = prefs.pressureAffectsRadius != defaults.pressureAffectsRadius || prefs.radiusMinRatio != defaults.radiusMinRatio,
        defaultName = "on",
        onReset = { update { it.copy(pressureAffectsRadius = defaults.pressureAffectsRadius, radiusMinRatio = defaults.radiusMinRatio) } },
    ) {
        Checkbox(prefs.pressureAffectsRadius, onChange = { on -> update { it.copy(pressureAffectsRadius = on) } })
        DpiMatchedSlider(prefs.radiusMinRatio, 0.0..1.0, { v -> update { it.copy(radiusMinRatio = v) } }, Modifier.weight(1f))
    }
    PreferenceRow(
        label = Ditto3dStrings.prefPressureStrength(),
        tooltip = Ditto3dStrings.prefPenStrengthTip(),
        changed = prefs.pressureAffectsStrength != defaults.pressureAffectsStrength ||
            prefs.strengthMinRatio != defaults.strengthMinRatio,
        defaultName = "on",
        onReset = {
            update { it.copy(pressureAffectsStrength = defaults.pressureAffectsStrength, strengthMinRatio = defaults.strengthMinRatio) }
        },
    ) {
        Checkbox(prefs.pressureAffectsStrength, onChange = { on -> update { it.copy(pressureAffectsStrength = on) } })
        DpiMatchedSlider(prefs.strengthMinRatio, 0.0..1.0, { v -> update { it.copy(strengthMinRatio = v) } }, Modifier.weight(1f))
    }
    PreferenceRow(
        label = Ditto3dStrings.prefPressureOpacity(),
        tooltip = Ditto3dStrings.prefPenOpacityTip(),
        changed = prefs.pressureAffectsOpacity != defaults.pressureAffectsOpacity || prefs.opacityMinRatio != defaults.opacityMinRatio,
        defaultName = "on",
        onReset = {
            update { it.copy(pressureAffectsOpacity = defaults.pressureAffectsOpacity, opacityMinRatio = defaults.opacityMinRatio) }
        },
    ) {
        Checkbox(prefs.pressureAffectsOpacity, onChange = { on -> update { it.copy(pressureAffectsOpacity = on) } })
        DpiMatchedSlider(prefs.opacityMinRatio, 0.0..1.0, { v -> update { it.copy(opacityMinRatio = v) } }, Modifier.weight(1f))
    }
    PreferenceRow(
        label = Ditto3dStrings.prefPenAutoEraser(),
        tooltip = Ditto3dStrings.prefPenDesc(),
        changed = prefs.autoSwitchEraser != defaults.autoSwitchEraser,
        defaultName = "on",
        onReset = { update { it.copy(autoSwitchEraser = defaults.autoSwitchEraser) } },
    ) {
        Checkbox(prefs.autoSwitchEraser, onChange = { on -> update { it.copy(autoSwitchEraser = on) } })
        Spacer(Modifier.weight(1f))
    }
    PreferenceRow(
        label = Ditto3dStrings.prefPenSmoothing(),
        tooltip = Ditto3dStrings.prefPenDesc(),
        changed = prefs.strokeSmoothing != defaults.strokeSmoothing,
        defaultName = "0.20",
        onReset = { update { it.copy(strokeSmoothing = defaults.strokeSmoothing) } },
    ) {
        DpiMatchedSlider(prefs.strokeSmoothing, 0.0..0.9, { v -> update { it.copy(strokeSmoothing = v) } }, Modifier.weight(1f))
    }
    PreferenceRow(
        label = Ditto3dStrings.prefPenSpacing(),
        tooltip = Ditto3dStrings.prefPenDesc(),
        changed = prefs.strokeSpacing != defaults.strokeSpacing,
        defaultName = "0.16",
        onReset = { update { it.copy(strokeSpacing = defaults.strokeSpacing) } },
    ) {
        DpiMatchedSlider(prefs.strokeSpacing, 0.04..0.5, { v -> update { it.copy(strokeSpacing = v) } }, Modifier.weight(1f))
    }
}

@Composable
private fun PenCurveSection(prefs: PenTabletPreferences, update: ((PenTabletPreferences) -> PenTabletPreferences) -> Unit) {
    var editingStrength by remember { mutableStateOf(false) }
    val activeCurve = if (editingStrength) prefs.strengthCurve else prefs.radiusCurve
    val setCurve: (PressureCurve) -> Unit = { next ->
        update { if (editingStrength) it.copy(strengthCurve = next) else it.copy(radiusCurve = next) }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(Ditto3dStrings.prefPenCurveTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
        Spacer(Modifier.weight(1f))
        FlatSegmentedRail {
            FlatSegmentItem(Ditto3dStrings.brushRadius(), !editingStrength) { editingStrength = false }
            FlatSegmentItem(Ditto3dStrings.brushStrength(), editingStrength) { editingStrength = true }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FlatSegmentedRail {
            val presets = listOf(
                PressureCurvePreset.Linear to Ditto3dStrings.prefCurveLinear(),
                PressureCurvePreset.Soft to Ditto3dStrings.prefCurveSoft(),
                PressureCurvePreset.Firm to Ditto3dStrings.prefCurveFirm(),
                PressureCurvePreset.SCurve to Ditto3dStrings.prefCurveSCurve(),
            )
            for ((preset, label) in presets) {
                FlatSegmentItem(label, activeCurve.preset == preset) { setCurve(PressureCurve.preset(preset)) }
            }
        }
    }
    PressureCurveCanvas(curve = activeCurve, onChange = setCurve)
}

@Composable
private fun PressureCurveCanvas(curve: PressureCurve, onChange: (PressureCurve) -> Unit) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(8.dp)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var draggedIndex by remember { mutableIntStateOf(-1) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(shape)
            .background(colors.field)
            .border(1.dp, colors.border, shape)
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
                drawLine(colors.border.copy(alpha = 0.45f), Offset(gx, 0f), Offset(gx, h), 1f)
                drawLine(colors.border.copy(alpha = 0.45f), Offset(0f, gy), Offset(w, gy), 1f)
            }
            drawLine(colors.textDisabled.copy(alpha = 0.45f), Offset(0f, h), Offset(w, 0f), 1f)
            val path = Path()
            for (i in 0..CURVE_SAMPLES) {
                val u = i.toFloat() / CURVE_SAMPLES
                val v = curve.evaluate(u)
                val px = u * w
                val py = (1f - v) * h
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, color = colors.accent, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
            for ((idx, pt) in curve.points.withIndex()) {
                val cx = pt.x * w
                val cy = (1f - pt.y) * h
                val active = idx == draggedIndex
                drawCircle(color = colors.window, radius = if (active) 7f else 5.5f, center = Offset(cx, cy))
                drawCircle(
                    color = if (active) colors.accentStrong else colors.accent,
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
private fun LivePenTestPad(prefs: PenTabletPreferences) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(8.dp)
    var lastPressure by remember { mutableFloatStateOf(0f) }
    var lastStylus by remember { mutableStateOf(false) }
    var dots by remember { mutableStateOf<List<TestDot>>(emptyList()) }

    val rPct = (prefs.radiusMultiplier(lastPressure, isStylus = true) * PERCENT_SCALE).toInt()
    val sPct = (prefs.strengthMultiplier(lastPressure, isStylus = true) * PERCENT_SCALE).toInt()
    val pPct = (lastPressure * PERCENT_SCALE).toInt()

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(Ditto3dStrings.prefPenTestPad(), style = type.heading, color = colors.text, modifier = Modifier.weight(1f))
        Label(
            text = "$pPct%  ·  R $rPct%  ·  S $sPct%${if (lastStylus) " (Stylus)" else ""}",
            style = type.small,
            color = colors.textMuted,
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(shape)
            .background(colors.field)
            .border(1.dp, colors.border, shape)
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
                    color = colors.accent.copy(alpha = dot.alpha.coerceIn(0.12f, 1f)),
                    radius = dot.radiusPx.coerceAtLeast(1.5f),
                    center = Offset(dot.x, dot.y),
                )
            }
        }
    }
}
