package com.isycat.ditto3d.kernel

enum class BakeMatchMode(val code: Int) {
    ALL(0),
    BY_NAME(1),
}

enum class BakeAoOcclusion(val code: Int) {
    ALWAYS(0),
    ONLY_SAME_NAME(1),
}

data class BakeHighPolyParams(
    val lowMeshId: Long,
    val highMeshId: Long = 0L,
    val cageExtrusion: Float = AUTOMATIC_CAGE,
    val aoRays: Int = DEFAULT_AO_RAYS,
    val seamDilationPx: Int = DEFAULT_SEAM_DILATION_PX,
    val mapMask: Int = BakeMapFlags.ALL,
    val highMeshIds: List<Long> = emptyList(),
    val occluderMeshIds: List<Long> = emptyList(),
    val matchMode: BakeMatchMode = BakeMatchMode.ALL,
    val aoOcclusion: BakeAoOcclusion = BakeAoOcclusion.ALWAYS,
    val cageMeshId: Long = 0L,
) {
    fun effectiveHighMeshIds(): LongArray = when {
        highMeshIds.isNotEmpty() -> highMeshIds.toLongArray()
        highMeshId != 0L -> longArrayOf(highMeshId)
        else -> LongArray(0)
    }

    fun usesMatchedApi(): Boolean = highMeshIds.isNotEmpty() ||
        occluderMeshIds.isNotEmpty() ||
        matchMode != BakeMatchMode.ALL ||
        aoOcclusion != BakeAoOcclusion.ALWAYS ||
        cageMeshId != 0L

    companion object {
        /** Fits the cage to the two meshes, point by point. */
        const val AUTOMATIC_CAGE: Float = 0f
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

    /** For export and material graphs only, so it is not part of [ALL]. */
    const val HEIGHT: Int = 1 shl 8
    const val ALL: Int = 0xFF
}
