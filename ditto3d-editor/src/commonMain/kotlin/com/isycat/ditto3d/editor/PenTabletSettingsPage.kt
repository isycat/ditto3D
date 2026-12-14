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
import com.isycat.ditto3d.core.BrushGestureAxis
import com.isycat.ditto3d.core.BrushGesturePreferences
import com.isycat.ditto3d.core.BrushGestureTrigger
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.PressureCurve
import com.isycat.ditto3d.core.PressureCurvePreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoCapsuleSlider
import com.isycat.ditto3d.viewport.DittoPillDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSettingRow
import com.isycat.ditto3d.viewport.DittoSwitch
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.ditto3d.viewport.formatFixed
import toolkit.appshell.PreferencesPage
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferencesPageHeader
import toolkit.ui.Separator
import kotlin.math.hypot
import kotlin.math.roundToInt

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
    title = Ditto3dStrings.prefBrushTitle(),
    icon = Icons.Paint,
    description = Ditto3dStrings.prefPenDesc(),
    id = "ditto3d.pen",
) { modifier ->
    PenTabletSettingsContent(modifier)
}

@Composable
private fun PenTabletSettingsContent(modifier: Modifier) {
    val prefs = Ditto3dPreferencesPages.penPrefs
    val gesture = Ditto3dPreferencesPages.brushGesturePrefs
    val update: ((PenTabletPreferences) -> PenTabletPreferences) -> Unit = { fn ->
        Ditto3dPreferencesPages.penPrefs = fn(Ditto3dPreferencesPages.penPrefs)
    }
    val updateGesture: ((BrushGesturePreferences) -> BrushGesturePreferences) -> Unit = { fn ->
        Ditto3dPreferencesPages.brushGesturePrefs = fn(Ditto3dPreferencesPages.brushGesturePrefs)
    }

    Column(modifier = modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PreferencesPageHeader(
            resetTip = Ditto3dStrings.prefBrushTitle(),
            enabled = prefs != PenTabletPreferences() || gesture != BrushGesturePreferences(),
            onReset = {
                Ditto3dPreferencesPages.penPrefs = PenTabletPreferences()
                Ditto3dPreferencesPages.brushGesturePrefs = BrushGesturePreferences()
            },
        ) {
            Label(Ditto3dStrings.prefBrushTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
        }
        HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(end = 6.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                MouseBrushGestureSection(gesture, updateGesture)
                Separator()
                PenMappingControls(prefs, update)
                Separator()
                PenCurveSection(prefs, update)
                LivePenTestPad(prefs)
            }
        }
    }
}

@Composable
private fun MouseBrushGestureSection(
    gesture: BrushGesturePreferences,
    update: ((BrushGesturePreferences) -> BrushGesturePreferences) -> Unit,
) {
    Label("Mouse Brush Gesture", style = LocalType.current.heading, color = LocalColors.current.accent)
    DittoSettingRow(
        label = "On-canvas brush drag",
        description = "Drag directly over the viewport in Sculpt or Paint mode to resize and tune the brush.",
    ) {
        DittoSwitch(checked = gesture.enabled, onCheckedChange = { on -> update { it.copy(enabled = on) } })
    }
    if (gesture.enabled) {
        DittoSettingRow(label = "Gesture trigger") {
            DittoPillDropdown(
                selected = gesture.trigger,
                options = BrushGestureTrigger.entries,
                label = ::brushTriggerLabel,
                onSelect = { t -> update { it.copy(trigger = t) } },
            )
        }
        DittoSettingRow(label = "Horizontal drag") {
            DittoPillDropdown(
                selected = gesture.horizontalAxis,
                options = BrushGestureAxis.entries,
                label = ::brushAxisLabel,
                onSelect = { a -> update { it.copy(horizontalAxis = a) } },
            )
        }
        DittoSettingRow(label = "Vertical drag") {
            DittoPillDropdown(
                selected = gesture.verticalAxis,
                options = BrushGestureAxis.entries,
                label = ::brushAxisLabel,
                onSelect = { a -> update { it.copy(verticalAxis = a) } },
            )
        }
        DittoSettingRow(label = "Sensitivity") {
            DittoCapsuleSlider(
                value = gesture.sensitivity,
                range = 0.25f..3.0f,
                onChange = { v -> update { it.copy(sensitivity = v) } },
                formatValue = { v -> "${formatFixed(v, 2)}x" },
            )
        }
        DittoSettingRow(
            label = "Axis deadzone",
            description = "Angle cone around horizontal and vertical that stays strictly single-axis across all brush modes.",
        ) {
            DittoCapsuleSlider(
                value = gesture.axisDeadzoneDeg,
                range = 0f..BrushGesturePreferences.MAX_AXIS_DEADZONE_DEG,
                onChange = { v -> update { it.copy(axisDeadzoneDeg = v) } },
                formatValue = { v -> "${v.toInt()}°" },
            )
        }
    }
}

private fun brushTriggerLabel(trigger: BrushGestureTrigger): String = when (trigger) {
    BrushGestureTrigger.CtrlAltDrag -> "Ctrl + Alt + Drag"
    BrushGestureTrigger.CtrlRightDrag -> "Ctrl + Right-Drag"
    BrushGestureTrigger.AltRightDrag -> "Alt + Right-Drag"
    BrushGestureTrigger.ShiftRightDrag -> "Shift + Right-Drag"
}

private fun brushAxisLabel(axis: BrushGestureAxis): String = when (axis) {
    BrushGestureAxis.Radius -> Ditto3dStrings.brushRadius()
    BrushGestureAxis.Strength -> Ditto3dStrings.brushStrength()
    BrushGestureAxis.Flow -> Ditto3dStrings.brushFlow()
    BrushGestureAxis.Spacing -> Ditto3dStrings.brushSpacing()
    BrushGestureAxis.None -> "None"
}

@Composable
private fun PenMappingControls(prefs: PenTabletPreferences, update: ((PenTabletPreferences) -> PenTabletPreferences) -> Unit) {
    Label(Ditto3dStrings.prefPenTitle(), style = LocalType.current.heading, color = LocalColors.current.accent)
    DittoSettingRow(label = Ditto3dStrings.prefPenEnable(), description = Ditto3dStrings.prefPenDesc()) {
        DittoSwitch(prefs.enabled, onCheckedChange = { on -> update { it.copy(enabled = on) } })
    }
    DittoSettingRow(label = Ditto3dStrings.prefPressureRadius(), description = Ditto3dStrings.prefPenRadiusTip()) {
        DittoCapsuleSlider(
            value = prefs.radiusMinRatio,
            range = 0f..1f,
            onChange = { v -> update { it.copy(radiusMinRatio = v) } },
            formatValue = { v -> "${(v * PERCENT_SCALE).roundToInt()}%" },
        )
        DittoSwitch(prefs.pressureAffectsRadius, onCheckedChange = { on -> update { it.copy(pressureAffectsRadius = on) } })
    }
    DittoSettingRow(label = Ditto3dStrings.prefPressureStrength(), description = Ditto3dStrings.prefPenStrengthTip()) {
        DittoCapsuleSlider(
            value = prefs.strengthMinRatio,
            range = 0f..1f,
            onChange = { v -> update { it.copy(strengthMinRatio = v) } },
            formatValue = { v -> "${(v * PERCENT_SCALE).roundToInt()}%" },
        )
        DittoSwitch(prefs.pressureAffectsStrength, onCheckedChange = { on -> update { it.copy(pressureAffectsStrength = on) } })
    }
    DittoSettingRow(label = Ditto3dStrings.prefPressureOpacity(), description = Ditto3dStrings.prefPenOpacityTip()) {
        DittoCapsuleSlider(
            value = prefs.opacityMinRatio,
            range = 0f..1f,
            onChange = { v -> update { it.copy(opacityMinRatio = v) } },
            formatValue = { v -> "${(v * PERCENT_SCALE).roundToInt()}%" },
        )
        DittoSwitch(prefs.pressureAffectsOpacity, onCheckedChange = { on -> update { it.copy(pressureAffectsOpacity = on) } })
    }
    DittoSettingRow(label = Ditto3dStrings.prefPenAutoEraser()) {
        DittoSwitch(prefs.autoSwitchEraser, onCheckedChange = { on -> update { it.copy(autoSwitchEraser = on) } })
    }
    DittoSettingRow(label = Ditto3dStrings.prefPenSmoothing()) {
        DittoCapsuleSlider(
            value = prefs.strokeSmoothing,
            range = 0f..0.9f,
            onChange = { v -> update { it.copy(strokeSmoothing = v) } },
            formatValue = { v -> "${(v * PERCENT_SCALE).roundToInt()}%" },
        )
    }
    DittoSettingRow(label = Ditto3dStrings.prefPenSpacing()) {
        DittoCapsuleSlider(
            value = prefs.strokeSpacing,
            range = 0.04f..0.5f,
            onChange = { v -> update { it.copy(strokeSpacing = v) } },
            formatValue = { v -> "${(v * PERCENT_SCALE).roundToInt()}%" },
        )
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
        DittoPillSegmented(
            selected = editingStrength,
            options = listOf(false, true),
            label = { if (it) Ditto3dStrings.brushStrength() else Ditto3dStrings.brushRadius() },
            onSelect = { editingStrength = it },
        )
    }
    val presets = listOf(
        PressureCurvePreset.Linear,
        PressureCurvePreset.Soft,
        PressureCurvePreset.Firm,
        PressureCurvePreset.SCurve,
    )
    DittoPillSegmented(
        selected = activeCurve.preset,
        options = presets,
        label = { preset ->
            when (preset) {
                PressureCurvePreset.Linear, PressureCurvePreset.Custom -> Ditto3dStrings.prefCurveLinear()
                PressureCurvePreset.Soft -> Ditto3dStrings.prefCurveSoft()
                PressureCurvePreset.Firm -> Ditto3dStrings.prefCurveFirm()
                PressureCurvePreset.SCurve -> Ditto3dStrings.prefCurveSCurve()
            }
        },
        onSelect = { setCurve(PressureCurve.preset(it)) },
    )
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
            text = "$pPct%  Â·  R $rPct%  Â·  S $sPct%${if (lastStylus) " (Stylus)" else ""}",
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
