package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushGestureAxis
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NumberFormatter
import kotlin.math.abs
import kotlin.math.exp

private const val RADIUS_EXP_PER_PX = 0.0055f
private const val LINEAR_PER_PX = 0.0035f
private const val SPACING_PER_PX = 0.0018f
private const val MIN_SCULPT_R = 0.002f
private const val MAX_SCULPT_R = 3.0f
private const val MIN_PAINT_R = 0.002f
private const val MAX_PAINT_R = 2.5f
private const val FINE_RADIUS_THRESHOLD = 0.05f
private const val FINE_RADIUS_DECIMALS = 3
private const val MIN_STRENGTH = 0.05f
private const val MIN_SPACING = 0.04f
private const val MAX_SPACING = 0.60f

// tan(28°): drags within +/-28° of horizontal or vertical stay strictly single-axis.
private const val AXIS_DEADZONE_TAN = 0.5317f

internal data class BrushGestureInput(
    val primary: Boolean,
    val secondary: Boolean,
    val ctrl: Boolean,
    val alt: Boolean,
    val shift: Boolean,
)

/**
 * Applies Photoshop / Affinity / Substance-style on-canvas mouse drag adjustments to the active
 * Sculpt or Paint brush according to [Ditto3dPreferencesPages.brushGesturePrefs].
 */
internal object Ditto3dBrushGesture {
    fun matches(doc: Ditto3dDocument, input: BrushGestureInput): Boolean {
        if (doc.state.macroMode != MacroMode.Model) return false
        if (doc.state.toolMode != ModelToolMode.Sculpt && doc.state.toolMode != ModelToolMode.Paint) return false
        return Ditto3dPreferencesPages.brushGesturePrefs.matches(
            input.primary,
            input.secondary,
            input.ctrl,
            input.alt,
            input.shift,
        )
    }

    fun applyDrag(doc: Ditto3dDocument, dxPx: Float, dyPx: Float) {
        val prefs = Ditto3dPreferencesPages.brushGesturePrefs
        if (!prefs.enabled) return
        val (filteredDx, filteredDy) = applyAngularDeadzone(dxPx, dyPx)
        val sens = prefs.sensitivity.coerceIn(0.25f, 3.0f)
        val hDelta = filteredDx * sens
        val vDelta = -filteredDy * sens
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> adjustSculpt(doc, prefs.horizontalAxis, hDelta, prefs.verticalAxis, vDelta)
            ModelToolMode.Paint -> adjustPaint(doc, prefs.horizontalAxis, hDelta, prefs.verticalAxis, vDelta)
            ModelToolMode.MeshEdit -> Unit
        }
    }

    internal fun applyAngularDeadzone(dxPx: Float, dyPx: Float): Pair<Float, Float> {
        val ax = abs(dxPx)
        val ay = abs(dyPx)
        return when {
            ay <= ax * AXIS_DEADZONE_TAN -> dxPx to 0f
            ax <= ay * AXIS_DEADZONE_TAN -> 0f to dyPx
            else -> dxPx to dyPx
        }
    }

    fun endDrag(doc: Ditto3dDocument) {
        if (doc.liveHeadsUp.isNotEmpty()) {
            doc.liveHeadsUp = ""
        }
    }

    private fun adjustSculpt(doc: Ditto3dDocument, hAxis: BrushGestureAxis, hDelta: Float, vAxis: BrushGestureAxis, vDelta: Float) {
        var next = doc.state.brushPrefs
        next = applySculptAxis(next, hAxis, hDelta)
        next = applySculptAxis(next, vAxis, vDelta)
        doc.state = doc.state.copy(brushPrefs = next)
        doc.sculptCursor = doc.sculptCursor?.copy(radius = next.radius)
        doc.liveHeadsUp = formatHud(next.radius, next.strength, flow = null)
    }

    private fun applySculptAxis(
        cur: com.isycat.ditto3d.core.BrushPreferencesState,
        axis: BrushGestureAxis,
        deltaPx: Float,
    ): com.isycat.ditto3d.core.BrushPreferencesState = when (axis) {
        BrushGestureAxis.Radius -> cur.copy(radius = (cur.radius * exp(deltaPx * RADIUS_EXP_PER_PX)).coerceIn(MIN_SCULPT_R, MAX_SCULPT_R))
        BrushGestureAxis.Strength, BrushGestureAxis.Flow ->
            cur.copy(strength = (cur.strength + deltaPx * LINEAR_PER_PX).coerceIn(MIN_STRENGTH, 1f))
        BrushGestureAxis.Spacing -> cur.copy(
            strokeSpacing = (cur.strokeSpacing + deltaPx * SPACING_PER_PX).coerceIn(MIN_SPACING, MAX_SPACING),
        )
        BrushGestureAxis.None -> cur
    }

    private fun adjustPaint(doc: Ditto3dDocument, hAxis: BrushGestureAxis, hDelta: Float, vAxis: BrushGestureAxis, vDelta: Float) {
        var next = doc.state.paintBrush
        next = applyPaintAxis(next, hAxis, hDelta)
        next = applyPaintAxis(next, vAxis, vDelta)
        doc.state = doc.state.copy(paintBrush = next)
        doc.sculptCursor = doc.sculptCursor?.copy(radius = next.radius)
        doc.liveHeadsUp = formatHud(next.radius, next.strength, flow = next.flow)
    }

    private fun applyPaintAxis(
        cur: com.isycat.ditto3d.core.PaintBrushState,
        axis: BrushGestureAxis,
        deltaPx: Float,
    ): com.isycat.ditto3d.core.PaintBrushState = when (axis) {
        BrushGestureAxis.Radius -> cur.copy(radius = (cur.radius * exp(deltaPx * RADIUS_EXP_PER_PX)).coerceIn(MIN_PAINT_R, MAX_PAINT_R))
        BrushGestureAxis.Strength -> cur.copy(strength = (cur.strength + deltaPx * LINEAR_PER_PX).coerceIn(MIN_STRENGTH, 1f))
        BrushGestureAxis.Flow -> cur.copy(flow = (cur.flow + deltaPx * LINEAR_PER_PX).coerceIn(MIN_STRENGTH, 1f))
        BrushGestureAxis.Spacing -> cur.copy(spacing = (cur.spacing + deltaPx * SPACING_PER_PX).coerceIn(MIN_SPACING, MAX_SPACING))
        BrushGestureAxis.None -> cur
    }

    private fun formatHud(radius: Float, strength: Float, flow: Float?): String {
        val decimals = if (radius < FINE_RADIUS_THRESHOLD) FINE_RADIUS_DECIMALS else 2
        val rStr = NumberFormatter.decimal(radius.toDouble(), decimals)
        val sStr = NumberFormatter.decimal(strength.toDouble(), 2)
        return if (flow != null) {
            "Radius $rStr · Strength $sStr · Flow ${NumberFormatter.decimal(flow.toDouble(), 2)}"
        } else {
            "Radius $rStr · Strength $sStr"
        }
    }
}
