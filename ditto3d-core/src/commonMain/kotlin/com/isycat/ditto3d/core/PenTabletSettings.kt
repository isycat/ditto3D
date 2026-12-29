package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable
import kotlin.math.pow

/**
 * Control point on a normalized `[0, 1] -> [0, 1]` stylus pressure response curve.
 */
@Serializable
data class CurvePoint(val x: Float, val y: Float)

enum class PressureCurvePreset {
    Linear,
    Soft,
    Firm,
    SCurve,
    Custom,
}

/**
 * Editable monotone piecewise-cubic response curve mapping raw stylus pressure `[0, 1]` to a
 * brush parameter multiplier `[0, 1]`.
 */
@Serializable
data class PressureCurve(
    val points: List<CurvePoint> = presetPoints(PressureCurvePreset.Linear),
    val preset: PressureCurvePreset = PressureCurvePreset.Linear,
) {
    fun evaluate(rawPressure: Float): Float {
        val x = rawPressure.coerceIn(0f, 1f)
        val sorted = points.sortedBy { it.x }
        return when {
            sorted.isEmpty() -> x
            x <= sorted.first().x -> sorted.first().y.coerceIn(0f, 1f)
            x >= sorted.last().x -> sorted.last().y.coerceIn(0f, 1f)
            else -> interpolateSegment(sorted, x)
        }
    }

    private fun interpolateSegment(sorted: List<CurvePoint>, x: Float): Float {
        val segIdx = sorted.indexOfLast { it.x <= x }.coerceIn(0, sorted.lastIndex - 1)
        val p0 = sorted[segIdx]
        val p1 = sorted[segIdx + 1]
        val dx = (p1.x - p0.x).coerceAtLeast(EPSILON)
        val t = ((x - p0.x) / dx).coerceIn(0f, 1f)
        val m0 = tangentAt(sorted, segIdx) * dx
        val m1 = tangentAt(sorted, segIdx + 1) * dx
        val t2 = t * t
        val t3 = t2 * t
        val h00 = 2f * t3 - 3f * t2 + 1f
        val h10 = t3 - 2f * t2 + t
        val h01 = -2f * t3 + 3f * t2
        val h11 = t3 - t2
        return (h00 * p0.y + h10 * m0 + h01 * p1.y + h11 * m1).coerceIn(0f, 1f)
    }

    private fun tangentAt(pts: List<CurvePoint>, idx: Int): Float {
        if (pts.size < 2) return 1f
        return when (idx) {
            0 -> slope(pts[0], pts[1])
            pts.lastIndex -> slope(pts[idx - 1], pts[idx])
            else -> {
                val sPrev = slope(pts[idx - 1], pts[idx])
                val sNext = slope(pts[idx], pts[idx + 1])
                if (sPrev * sNext <= 0f) 0f else (sPrev + sNext) * HALF
            }
        }
    }

    private fun slope(a: CurvePoint, b: CurvePoint): Float = (b.y - a.y) / (b.x - a.x).coerceAtLeast(EPSILON)

    fun withMovedPoint(index: Int, nextX: Float, nextY: Float): PressureCurve {
        if (index !in points.indices) return this
        val clampedY = nextY.coerceIn(0f, 1f)
        val clampedX = when (index) {
            0 -> 0f
            points.lastIndex -> 1f
            else -> nextX.coerceIn(points[index - 1].x + MIN_POINT_GAP, points[index + 1].x - MIN_POINT_GAP)
        }
        val updated = points.mapIndexed { i, pt -> if (i == index) CurvePoint(clampedX, clampedY) else pt }
        return copy(points = updated, preset = PressureCurvePreset.Custom)
    }

    fun withAddedPoint(x: Float, y: Float): PressureCurve {
        val cx = x.coerceIn(MIN_POINT_GAP, 1f - MIN_POINT_GAP)
        val cy = y.coerceIn(0f, 1f)
        if (points.any { kotlin.math.abs(it.x - cx) < MIN_POINT_GAP }) return this
        return copy(points = (points + CurvePoint(cx, cy)).sortedBy { it.x }, preset = PressureCurvePreset.Custom)
    }

    fun withRemovedPoint(index: Int): PressureCurve {
        if (index <= 0 || index >= points.lastIndex || points.size <= 2) return this
        return copy(points = points.filterIndexed { i, _ -> i != index }, preset = PressureCurvePreset.Custom)
    }

    companion object {
        private const val EPSILON = 1e-5f
        private const val QUARTER = 0.25f
        private const val HALF = 0.5f
        private const val THREE_QUARTERS = 0.75f
        private const val MIN_POINT_GAP = 0.04f
        private const val SOFT_MID_Y = 0.72f
        private const val FIRM_MID_Y = 0.28f
        private const val S_LOW_X = 0.28f
        private const val S_LOW_Y = 0.14f
        private const val S_HIGH_X = 0.72f
        private const val S_HIGH_Y = 0.86f
        private const val SOFT_POWER = 0.6f
        private const val FIRM_POWER = 1.75f

        fun preset(preset: PressureCurvePreset): PressureCurve = PressureCurve(presetPoints(preset), preset)

        fun presetPoints(preset: PressureCurvePreset): List<CurvePoint> = when (preset) {
            PressureCurvePreset.Linear, PressureCurvePreset.Custom -> listOf(
                CurvePoint(0f, 0f),
                CurvePoint(HALF, HALF),
                CurvePoint(1f, 1f),
            )
            PressureCurvePreset.Soft -> listOf(
                CurvePoint(0f, 0f),
                CurvePoint(QUARTER, QUARTER.pow(SOFT_POWER)),
                CurvePoint(HALF, SOFT_MID_Y),
                CurvePoint(1f, 1f),
            )
            PressureCurvePreset.Firm -> listOf(
                CurvePoint(0f, 0f),
                CurvePoint(HALF, FIRM_MID_Y),
                CurvePoint(THREE_QUARTERS, THREE_QUARTERS.pow(FIRM_POWER)),
                CurvePoint(1f, 1f),
            )
            PressureCurvePreset.SCurve -> listOf(
                CurvePoint(0f, 0f),
                CurvePoint(S_LOW_X, S_LOW_Y),
                CurvePoint(S_HIGH_X, S_HIGH_Y),
                CurvePoint(1f, 1f),
            )
        }
    }
}

/**
 * Full pen & graphics tablet configuration shared by Sculpt and Paint modes and edited in
 * Settings -> Pen & Tablet.
 */
@Serializable
data class PenTabletPreferences(
    val enabled: Boolean = true,
    val pressureAffectsRadius: Boolean = true,
    val radiusMinRatio: Float = DEFAULT_RADIUS_MIN,
    val pressureAffectsStrength: Boolean = true,
    val strengthMinRatio: Float = DEFAULT_STRENGTH_MIN,
    val pressureAffectsOpacity: Boolean = true,
    val opacityMinRatio: Float = DEFAULT_OPACITY_MIN,
    val autoSwitchEraser: Boolean = true,
    val strokeSmoothing: Float = DEFAULT_SMOOTHING,
    val strokeSpacing: Float = DEFAULT_SPACING,
    val radiusCurve: PressureCurve = PressureCurve.preset(PressureCurvePreset.Linear),
    val strengthCurve: PressureCurve = PressureCurve.preset(PressureCurvePreset.Soft),
) {
    fun radiusMultiplier(pressure: Float, isStylus: Boolean): Float {
        if (!enabled || !isStylus || !pressureAffectsRadius) return 1f
        val curved = radiusCurve.evaluate(pressure)
        return radiusMinRatio + (1f - radiusMinRatio) * curved
    }

    fun strengthMultiplier(pressure: Float, isStylus: Boolean): Float {
        if (!enabled || !isStylus || !pressureAffectsStrength) return 1f
        val curved = strengthCurve.evaluate(pressure)
        return strengthMinRatio + (1f - strengthMinRatio) * curved
    }

    fun opacityMultiplier(pressure: Float, isStylus: Boolean): Float {
        if (!enabled || !isStylus || !pressureAffectsOpacity) return 1f
        val curved = strengthCurve.evaluate(pressure)
        return opacityMinRatio + (1f - opacityMinRatio) * curved
    }

    companion object {
        private const val DEFAULT_RADIUS_MIN = 0.22f
        private const val DEFAULT_STRENGTH_MIN = 0.15f
        private const val DEFAULT_OPACITY_MIN = 0.12f
        private const val DEFAULT_SMOOTHING = 0.20f
        private const val DEFAULT_SPACING = 0.16f
    }
}

/** Mouse + modifier trigger for Photoshop / Affinity / Substance-style on-canvas brush resizing. */
enum class BrushGestureTrigger {
    CtrlAltDrag,
    CtrlRightDrag,
    AltRightDrag,
    ShiftRightDrag,
}

/** Brush parameter driven by horizontal or vertical drag during an interactive mouse brush gesture. */
enum class BrushGestureAxis {
    Radius,
    Strength,
    Flow,
    Spacing,
    None,
}

/**
 * Customizable on-canvas mouse brush gesture preferences (shared by Sculpt and Paint modes).
 */
@Serializable
data class BrushGesturePreferences(
    val enabled: Boolean = true,
    val trigger: BrushGestureTrigger = BrushGestureTrigger.CtrlAltDrag,
    val horizontalAxis: BrushGestureAxis = BrushGestureAxis.Radius,
    val verticalAxis: BrushGestureAxis = BrushGestureAxis.Strength,
    val sensitivity: Float = 1f,
    val axisDeadzoneDeg: Float = DEFAULT_AXIS_DEADZONE_DEG,
) {
    fun matches(primary: Boolean, secondary: Boolean, ctrl: Boolean, alt: Boolean, shift: Boolean): Boolean {
        if (!enabled) return false
        val expectedButton = if (trigger == BrushGestureTrigger.CtrlAltDrag) (primary || secondary) else secondary
        val mods = (if (ctrl) MOD_CTRL else 0) or (if (alt) MOD_ALT else 0) or (if (shift) MOD_SHIFT else 0)
        val expectedMods = when (trigger) {
            BrushGestureTrigger.CtrlAltDrag -> MOD_CTRL or MOD_ALT
            BrushGestureTrigger.CtrlRightDrag -> MOD_CTRL
            BrushGestureTrigger.AltRightDrag -> MOD_ALT
            BrushGestureTrigger.ShiftRightDrag -> MOD_SHIFT
        }
        return expectedButton && mods == expectedMods
    }

    companion object {
        const val DEFAULT_AXIS_DEADZONE_DEG = 45f
        const val MAX_AXIS_DEADZONE_DEG = 45f
        private const val MOD_CTRL = 1
        private const val MOD_ALT = 2
        private const val MOD_SHIFT = 4
    }
}
