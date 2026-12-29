package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color
import com.isycat.ditto3d.core.SymmetryKind
import com.isycat.ditto3d.core.Vec3

data class SculptCursorState(
    val center: Vec3,
    val normal: Vec3,
    val radius: Float,
    val stroking: Boolean = false,
    val inverted: Boolean = false,
    val innerRatio: Float = 0.5f,
    /** The smallest ring that can still be seen here. A smaller brush is shown with this one. */
    val leastRadius: Float = 0f,
) {
    val shownRadius: Float get() = maxOf(radius, leastRadius)
}

/** A face group whose faces are lit in [color], over the shading of the mesh. */
data class LitFaceGroup(val meshId: Long, val groupId: Int, val color: Color) {
    /** Red, green, blue and how much of the shading it covers, as much as chosen faces do. */
    fun rgba(): FloatArray = floatArrayOf(color.red, color.green, color.blue, FACE_FILL_ALPHA)

    private companion object {
        const val FACE_FILL_ALPHA = 0.55f
    }
}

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
