package com.isycat.ditto3d.kernel

fun DittoSceneMaterialStack.bakeFromHighPoly(params: BakeHighPolyParams): Int =
    scene.native.creative.dmMatStackBakeFromHighpoly.invokeExact(
        stackPtr,
        scene.scenePtr,
        params.lowMeshId,
        params.highMeshId,
        params.cageExtrusion,
        params.aoRays,
        params.seamDilationPx,
        params.mapMask,
        if (params.flipGreen) 1 else 0,
    ) as Int

fun DittoSceneMaterialStack.hasBakedMap(mapIndex: Int): Boolean =
    (scene.native.creative.dmMatStackHasBakedMap.invokeExact(stackPtr, mapIndex) as Int) != 0
