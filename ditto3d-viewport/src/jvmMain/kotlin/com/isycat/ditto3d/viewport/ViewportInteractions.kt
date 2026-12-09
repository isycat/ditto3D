package com.isycat.ditto3d.viewport

/** Coalesced per-frame drag payload for primary viewport drags (sculpting, painting, and gizmos). */
data class ViewportDragEvent(val normX: Float, val normY: Float, val dxPx: Float, val dyPx: Float, val shift: Boolean, val ctrl: Boolean)

/**
 * Interactive viewport callback bundle for navigation, picking, continuous sculpting/gizmo drags,
 * right-click context menus, and surface hover cursor updates.
 */
data class ViewportInteractions(
    val onViewportResize: (widthPx: Int, heightPx: Int) -> Unit,
    val onOrbit: (deltaYawRad: Float, deltaPitchRad: Float) -> Unit,
    val onPan: (deltaRight: Float, deltaUp: Float) -> Unit,
    val onZoom: (factor: Float) -> Unit,
    val onLookFrom: (CubeView) -> Unit,
    val onSpinQuarter: (Int) -> Unit,
    val onZoomAt: ((factor: Float, normX: Float, normY: Float) -> Unit)? = null,
    val onPrimaryPick: (normX: Float, normY: Float, shift: Boolean) -> Unit = { _, _, _ -> },
    val onPrimaryPress: (normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, alt: Boolean) -> Unit = { _, _, _, _, _ -> },
    val onPrimaryDrag: (ViewportDragEvent) -> Unit = {},
    val onPrimaryRelease: (normX: Float, normY: Float, wasDrag: Boolean) -> Unit = { _, _, _ -> },
    val onHover: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    val onHoverExit: () -> Unit = {},
    val onSecondaryClick: (pxX: Float, pxY: Float) -> Unit = { _, _ -> },
)
