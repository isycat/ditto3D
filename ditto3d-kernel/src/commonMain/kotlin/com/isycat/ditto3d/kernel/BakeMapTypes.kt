package com.isycat.ditto3d.kernel

data class BakeHighPolyParams(
    val lowMeshId: Long,
    val highMeshId: Long = 0L,
    val cageExtrusion: Float = DEFAULT_CAGE_EXTRUSION,
    val aoRays: Int = DEFAULT_AO_RAYS,
    val seamDilationPx: Int = DEFAULT_SEAM_DILATION_PX,
    val mapMask: Int = BakeMapFlags.ALL,
    val flipGreen: Boolean = false,
) {
    companion object {
        const val DEFAULT_CAGE_EXTRUSION: Float = 0.08f
        const val DEFAULT_AO_RAYS: Int = 16
        const val DEFAULT_SEAM_DILATION_PX: Int = 4
    }
}

object BakeMapFlags {
    const val TANGENT_NORMAL: Int = 1 shl 0
    const val AO: Int = 1 shl 1
    const val CURVATURE: Int = 1 shl 2
    const val WORLD_NORMAL: Int = 1 shl 3
    const val BENT_NORMAL: Int = 1 shl 4
    const val THICKNESS: Int = 1 shl 5
    const val POSITION: Int = 1 shl 6
    const val ID_MAP: Int = 1 shl 7
    const val ALL: Int = 0xFF
}
