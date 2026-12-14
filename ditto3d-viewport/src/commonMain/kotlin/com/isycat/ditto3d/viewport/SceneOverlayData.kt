package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.SymmetryKind
import com.isycat.ditto3d.core.Vec3

data class BoneOverlaySegment(val head: Vec3, val tail: Vec3, val selected: Boolean = false)

data class MeasureOverlayData(val pointA: Vec3, val pointB: Vec3? = null)

data class SculptCursorState(
    val center: Vec3,
    val normal: Vec3,
    val radius: Float,
    val stroking: Boolean = false,
    val inverted: Boolean = false,
    val innerRatio: Float = 0.5f,
)

/** Optional 3D symmetry plane / radial sector indicator drawn depth-tested through meshes. */
data class SymmetryPlaneOverlay(
    val kind: SymmetryKind = SymmetryKind.Planar,
    val mirrorX: Boolean = false,
    val mirrorY: Boolean = false,
    val mirrorZ: Boolean = false,
    val radialCount: Int = 0,
    val radialAxis: Int = 1,
    val origin: Vec3 = Vec3.ZERO,
    val extent: Float = 1.6f,
    val showPlane: Boolean = false,
) {
    val anyActive: Boolean
        get() = showPlane && (
            (kind == SymmetryKind.Planar && (mirrorX || mirrorY || mirrorZ)) ||
                (kind == SymmetryKind.Radial && radialCount >= 2)
            )
}
