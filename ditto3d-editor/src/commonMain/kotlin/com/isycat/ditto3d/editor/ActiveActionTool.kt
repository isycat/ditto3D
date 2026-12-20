package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings

enum class ActionToolKind(val title: String) {
    VoxelRemesh("Voxel Remesh"),
    Decimate("Decimate"),
    CleanUp("Clean Up"),
    SmoothMesh("Smooth Mesh"),
    Solidify("Solidify"),
    Mirror("Mirror"),
    MeshFilter("Mesh Filter"),
    ClothFilter("Cloth Filter"),
}

enum class SculptMeshFilterKind {
    Inflate,
    Smooth,
    SurfaceSmooth,
    Sharpen,
    Sphere,
    Random,
    RelaxFaceGroups,
    ;

    val code: Int get() = ordinal

    fun localizedLabel(): String = when (this) {
        Inflate -> Ditto3dStrings.filterKindInflate()
        Smooth -> Ditto3dStrings.filterKindSmooth()
        SurfaceSmooth -> Ditto3dStrings.filterKindSurfaceSmooth()
        Sharpen -> Ditto3dStrings.filterKindSharpen()
        Sphere -> Ditto3dStrings.filterKindSphere()
        Random -> Ditto3dStrings.filterKindRandom()
        RelaxFaceGroups -> Ditto3dStrings.filterKindRelaxGroups()
    }
}

enum class SculptClothForceKind {
    Gravity,
    Inflate,
    Expand,
    Pinch,
    ;

    val code: Int get() = ordinal

    fun localizedLabel(): String = when (this) {
        Gravity -> Ditto3dStrings.clothForceGravity()
        Inflate -> Ditto3dStrings.clothForceInflate()
        Expand -> Ditto3dStrings.clothForceExpand()
        Pinch -> Ditto3dStrings.clothForcePinch()
    }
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
    val meshFilterKind: SculptMeshFilterKind = SculptMeshFilterKind.Inflate,
    val meshFilterStrength: Float = 0.25f,
    val meshFilterIterations: Int = 3,
    val clothForceKind: SculptClothForceKind = SculptClothForceKind.Gravity,
    val clothStrength: Float = 0.25f,
    val clothSubsteps: Int = 4,
)
