package com.isycat.ditto3d.kernel

import java.lang.foreign.MemorySegment

fun DittoSceneMaterialStack.undoPaint(): Boolean = (scene.native.ops.dmMatStackUndo.invokeExact(stackPtr) as Int) != 0

fun DittoSceneMaterialStack.redoPaint(): Boolean = (scene.native.ops.dmMatStackRedo.invokeExact(stackPtr) as Int) != 0

fun DittoSceneMaterialStack.setFillValues(p: FillValuesParams): Boolean = (
    scene.native.ops.dmMatStackSetFillValues.invokeExact(
        stackPtr,
        p.layerId,
        p.r,
        p.g,
        p.b,
        p.a,
        p.metallic,
        p.roughness,
        p.height,
        p.emissiveR,
        p.emissiveG,
        p.emissiveB,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.setFillPbrMaps(layerId: Int, maps: NativePbrMapBuffers?): Boolean = (
    scene.native.ops.dmMatStackSetFillPbrMaps.invokeExact(
        stackPtr,
        layerId,
        maps?.width ?: 0,
        maps?.height ?: 0,
        maps?.baseArgb ?: MemorySegment.NULL,
        maps?.aormArgb ?: MemorySegment.NULL,
        maps?.emissiveArgb ?: MemorySegment.NULL,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.paint3dMaterialDab(meshId: Long, params: MaterialDab3dParams): Int {
    val p = params.dab
    val m = params.maps
    return scene.native.ops.dmMatStackPaint3dMaterialDab.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        p.layerId,
        p.cx,
        p.cy,
        p.cz,
        p.channelMask,
        p.r,
        p.g,
        p.b,
        p.a,
        p.metallic,
        p.roughness,
        p.height,
        p.radius,
        p.strength,
        p.falloff.code,
        p.symmetryMask,
        params.symOriginX,
        params.symOriginY,
        params.symOriginZ,
        params.radialCount,
        params.radialAxis,
        if (p.eraser) 1 else 0,
        params.tiling,
        m?.width ?: 0,
        m?.height ?: 0,
        m?.baseArgb ?: MemorySegment.NULL,
        m?.aormArgb ?: MemorySegment.NULL,
        m?.emissiveArgb ?: MemorySegment.NULL,
    ) as Int
}
