package com.isycat.ditto3d.editor

enum class ActionToolKind(val title: String) {
    VoxelRemesh("Voxel Remesh"),
    Decimate("Decimate"),
    CleanUp("Clean Up"),
    SmoothMesh("Smooth Mesh"),
    Solidify("Solidify"),
    Mirror("Mirror"),
}

data class ActiveActionTool(
    val kind: ActionToolKind,
    val voxelSize: Float = 0.08f,
    val voxelSmoothIters: Int = 2,
    val decimateRatio: Float = 0.5f,
    val decimatePreserveBorders: Boolean = true,
    val mergeDistance: Float = 0.002f,
    val limitedDissolveDeg: Float = 5f,
    val cleanDeleteLoose: Boolean = true,
    val cleanFillHoles: Boolean = false,
    val cleanMergeByDist: Boolean = true,
    val cleanLimitedDissolve: Boolean = false,
    val cleanRecalcNormals: Boolean = true,
    val smoothFactor: Float = 0.5f,
    val smoothIterations: Int = 3,
    val solidifyThickness: Float = 0.08f,
    val solidifyOffset: Float = 0f,
    val mirrorAxis: Int = 0,
    val mirrorBisect: Boolean = true,
    val mirrorWeldThreshold: Float = 0.002f,
)
