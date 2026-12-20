package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushGestureAxis
import com.isycat.ditto3d.core.BrushGesturePreferences
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tan

private const val RADIUS_EXP_PER_PX = 0.0055f
private const val LINEAR_PER_PX = 0.0035f
private const val SPACING_PER_PX = 0.0018f
private const val MIN_PAINT_R = 0.002f
private const val MAX_PAINT_R = 2.5f
private const val FINE_RADIUS_THRESHOLD = 0.05f
private const val FINE_RADIUS_DECIMALS = 3
private const val MIN_STRENGTH = 0.05f
private const val MIN_SPACING = 0.04f
private const val MAX_SPACING = 0.60f
private const val DEG_TO_RAD = PI / 180.0
private const val FULL_GAP_DEG = 44.5f
private const val SMOOTH_DECAY = 0.78f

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
 *
 * Uses a smoothed drag direction vector with the user-configured [BrushGesturePreferences.axisDeadzoneDeg]
 * (default 45° full gap) so tiny 1px off-axis mouse wiggles never leak into the perpendicular control.
 */
internal object Ditto3dBrushGesture {
    private var smoothDx: Float = 0f
    private var smoothDy: Float = 0f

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
        smoothDx = smoothDx * SMOOTH_DECAY + dxPx
        smoothDy = smoothDy * SMOOTH_DECAY + dyPx
        val (filteredDx, filteredDy) = applyAngularDeadzone(dxPx, dyPx, prefs.axisDeadzoneDeg, smoothDx, smoothDy)
        val sens = prefs.sensitivity.coerceIn(0.25f, 3.0f)
        val hDelta = filteredDx * sens
        val vDelta = -filteredDy * sens
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> adjustSculpt(doc, prefs.horizontalAxis, hDelta, prefs.verticalAxis, vDelta)
            ModelToolMode.Paint -> adjustPaint(doc, prefs.horizontalAxis, hDelta, prefs.verticalAxis, vDelta)
            ModelToolMode.MeshEdit -> Unit
        }
    }

    internal fun applyAngularDeadzone(
        dxPx: Float,
        dyPx: Float,
        deadzoneDeg: Float = BrushGesturePreferences.DEFAULT_AXIS_DEADZONE_DEG,
        dirX: Float = dxPx,
        dirY: Float = dyPx,
    ): Pair<Float, Float> {
        val deg = deadzoneDeg.coerceIn(0f, BrushGesturePreferences.MAX_AXIS_DEADZONE_DEG)
        if (deg <= 0f) return dxPx to dyPx
        val ax = abs(dirX)
        val ay = abs(dirY)
        if (deg >= FULL_GAP_DEG) {
            return if (ax >= ay) dxPx to 0f else 0f to dyPx
        }
        val tanLimit = tan(deg.toDouble() * DEG_TO_RAD).toFloat()
        return when {
            ay <= ax * tanLimit -> dxPx to 0f
            ax <= ay * tanLimit -> 0f to dyPx
            else -> dxPx to dyPx
        }
    }

    fun endDrag(doc: Ditto3dDocument) {
        smoothDx = 0f
        smoothDy = 0f
        if (doc.liveHeadsUp.isNotEmpty()) {
            doc.liveHeadsUp = ""
        }
    }

    private fun adjustSculpt(doc: Ditto3dDocument, hAxis: BrushGestureAxis, hDelta: Float, vAxis: BrushGestureAxis, vDelta: Float) {
        val maxRadius = maxSculptRadiusFor(doc)
        var next = doc.state.brushPrefs
        next = applySculptAxis(next, hAxis, hDelta, maxRadius)
        next = applySculptAxis(next, vAxis, vDelta, maxRadius)
        doc.state = doc.state.copy(brushPrefs = next)
        doc.sculptCursor = doc.sculptCursor?.copy(radius = next.radius, innerRatio = next.falloffHardness)
        doc.liveHeadsUp = formatHud(next.radius, next.strength, flow = null)
    }

    private fun applySculptAxis(
        cur: com.isycat.ditto3d.core.BrushPreferencesState,
        axis: BrushGestureAxis,
        deltaPx: Float,
        maxRadius: Float,
    ): com.isycat.ditto3d.core.BrushPreferencesState = when (axis) {
        BrushGestureAxis.Radius -> cur.copy(
            radius = (cur.radius * exp(deltaPx * RADIUS_EXP_PER_PX)).coerceIn(MIN_SCULPT_RADIUS, maxRadius),
        )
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
        doc.sculptCursor = doc.sculptCursor?.copy(radius = next.radius, innerRatio = next.falloffHardness)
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
            Ditto3dStrings.brushHudPaint(radius = rStr, strength = sStr, flow = NumberFormatter.decimal(flow.toDouble(), 2))
        } else {
            Ditto3dStrings.brushHudSculpt(radius = rStr, strength = sStr)
        }
    }
}
