package com.isycat.ditto3d.kernel

fun DittoSceneMaterialStack.setBrushFrontFace(enabled: Boolean, nx: Float, ny: Float, nz: Float): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetBrushFrontFace.invokeExact(
        stackPtr,
        if (enabled) 1 else 0,
        nx,
        ny,
        nz,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.setBrushSymmetryFrame(
    originX: Float,
    originY: Float,
    originZ: Float,
    radialCount: Int,
    radialAxis: Int,
): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetBrushSymmetryFrame.invokeExact(
        stackPtr,
        originX,
        originY,
        originZ,
        radialCount,
        radialAxis,
    ) as Int
    ) != 0
