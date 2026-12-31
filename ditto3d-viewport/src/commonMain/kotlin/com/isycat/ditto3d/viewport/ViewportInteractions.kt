package com.isycat.ditto3d.viewport

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.core.Flight
import com.isycat.ditto3d.core.SixAxis
import com.isycat.ditto3d.core.Vec3

/** Governs what an unmodified left-button drag in the viewport performs. */
enum class LeftDragMode {
    /** Matches dittoCAD Object mode: left-drag orbits, middle/right-drag pans. */
    Orbit,

    /** Sculpt / Paint mode: left-drag starting on mesh strokes; left-drag on void orbits. */
    SculptOrOrbit,

    /** Edit mode (Vertex / Edge / Face): left-drag on gizmo transforms; elsewhere draws box select. */
    BoxSelect,

    /** Edit mode: left-drag paints a circle selection brush (`dm_select_circle_ndc`). */
    CircleSelect,

    /** Edit mode: left-drag draws a freeform lasso selection polygon (`dm_select_lasso_ndc`). */
    LassoSelect,
}

/** Coalesced per-frame drag payload for primary viewport drags (sculpting, painting, and gizmos). */
data class ViewportDragEvent(
    val normX: Float,
    val normY: Float,
    val dxPx: Float,
    val dyPx: Float,
    val shift: Boolean,
    val ctrl: Boolean,
    val pressure: Float = 1f,
    val isStylus: Boolean = false,
    val isEraser: Boolean = false,
    /** Where the pointer went on its way here from the last event, in the same units, where that was not a straight line. */
    val path: List<PenPoint> = emptyList(),
)

/** A primary press in the viewport, with what a pen that made it reported. */
data class ViewportPressEvent(
    val normX: Float,
    val normY: Float,
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val pressure: Float = 1f,
    val isStylus: Boolean = false,
    val isEraser: Boolean = false,
)

/**
 * Interactive viewport callback bundle for dittoCAD-identical navigation, orbit-pivot locking,
 * SpaceMouse flight, picking, marquee box selection, continuous sculpting/painting/gizmo drags,
 * right-click context menus, and surface hover cursor updates.
 */
data class ViewportInteractions(
    val onViewportResize: (widthPx: Int, heightPx: Int) -> Unit,
    val onOrbit: (deltaYawRad: Float, deltaPitchRad: Float) -> Unit,
    val onPan: (deltaRight: Float, deltaUp: Float) -> Unit,
    val onZoom: (factor: Float) -> Unit,
    /** The view cube turns the view to be seen from [facing], with [right] of the model at the right. */
    val onTurn: (facing: Vec3, right: Vec3) -> Unit,
    val onOrbitStart: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    val onPanStart: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    val onPanPixels: ((dxPx: Float, dyPx: Float, heightPx: Int) -> Unit)? = null,
    val onViewDragEnd: () -> Unit = {},
    val onZoomAt: ((factor: Float, normX: Float, normY: Float) -> Unit)? = null,
    val onSpaceMouseFly: ((motion: SixAxis, seconds: Double, pivot: Vec3, flight: Flight) -> Unit)? = null,
    val findSpaceMousePivot: (() -> Vec3)? = null,
    val onPrimaryPick: (normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) -> Unit = { _, _, _, _ -> },
    val onPrimaryPress: (ViewportPressEvent) -> Unit = {},
    val onPrimaryDrag: (ViewportDragEvent) -> Unit = {},
    val onPrimaryRelease: (normX: Float, normY: Float, wasDrag: Boolean) -> Unit = { _, _, _ -> },
    /** A second finger came down: what the press and its drag did is taken back. Neither a release nor a pick follows. */
    val onPrimaryGiveUp: () -> Unit = {},
    /** The primary button is held still at [at], in pixels of the view. The press goes on, and [onPrimaryHoldEnd] tells of its end. */
    val onPrimaryHold: (at: Offset) -> Unit = {},
    /** A held press ends: it was let go where it began, or it [goesOn] as a drag or with another button. */
    val onPrimaryHoldEnd: (goesOn: Boolean) -> Unit = {},
    val isPrimaryToolDragActive: () -> Boolean = { false },
    /** Whether a drag that began as the tool's turned out to have begun on empty space, so that it turns the view. */
    val pressedOnNothing: () -> Boolean = { false },
    val onBoxSelect: (startX: Float, startY: Float, endX: Float, endY: Float, shift: Boolean, ctrl: Boolean) -> Unit =
        { _, _, _, _, _, _ -> },
    val onCircleSelect: (normX: Float, normY: Float, radiusNdc: Float, shift: Boolean, ctrl: Boolean) -> Unit =
        { _, _, _, _, _ -> },
    val onLassoSelect: (polyNormXY: FloatArray, shift: Boolean, ctrl: Boolean) -> Unit = { _, _, _ -> },
    val onHover: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    val onHoverExit: () -> Unit = {},
    val onSecondaryClick: (pxX: Float, pxY: Float) -> Unit = { _, _ -> },
    val matchesBrushGesture: (primary: Boolean, secondary: Boolean, ctrl: Boolean, alt: Boolean, shift: Boolean) -> Boolean =
        { _, _, _, _, _ -> false },
    val onBrushAdjust: (dxPx: Float, dyPx: Float) -> Unit = { _, _ -> },
    val onBrushAdjustEnd: () -> Unit = {},
)
