package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

fun DittoSceneMaterialStack.bakeFromHighPoly(params: BakeHighPolyParams): Int {
    if (!params.usesMatchedApi()) {
        return scene.native.creative.dmMatStackBakeFromHighpoly.invokeExact(
            stackPtr,
            scene.scenePtr,
            params.lowMeshId,
            params.highMeshId,
            params.cageExtrusion,
            params.aoRays,
            params.seamDilationPx,
            params.mapMask,
            0,
        ) as Int
    }
    val highIds = params.effectiveHighMeshIds()
    val occIds = params.occluderMeshIds.toLongArray()
    return Arena.ofConfined().use { arena ->
        val highSeg = allocLongs(arena, highIds)
        val occSeg = allocLongs(arena, occIds)
        if (params.cageMeshId != 0L) {
            scene.native.creative.dmMatStackBakeMatchedWithCage.invokeExact(
                stackPtr,
                scene.scenePtr,
                params.lowMeshId,
                highSeg,
                highIds.size,
                occSeg,
                occIds.size,
                params.cageMeshId,
                params.cageExtrusion,
                params.aoRays,
                params.seamDilationPx,
                params.mapMask,
                0,
                params.matchMode.code,
                params.aoOcclusion.code,
            ) as Int
        } else {
            scene.native.creative.dmMatStackBakeMatched.invokeExact(
                stackPtr,
                scene.scenePtr,
                params.lowMeshId,
                highSeg,
                highIds.size,
                occSeg,
                occIds.size,
                params.cageExtrusion,
                params.aoRays,
                params.seamDilationPx,
                params.mapMask,
                0,
                params.matchMode.code,
                params.aoOcclusion.code,
            ) as Int
        }
    }
}

private fun allocLongs(arena: Arena, values: LongArray): MemorySegment {
    if (values.isEmpty()) return MemorySegment.NULL
    val seg = arena.allocate(ValueLayout.JAVA_LONG, values.size.toLong())
    MemorySegment.copy(values, 0, seg, ValueLayout.JAVA_LONG, 0L, values.size)
    return seg
}

/** Chooses DirectX (-Y) green for exported normal maps. The layers and the viewport always use OpenGL green. */
fun DittoSceneMaterialStack.setExportNormalsFlipGreen(flipGreen: Boolean) {
    scene.native.creative.dmMatStackSetNormalFlipGreen.invokeExact(stackPtr, if (flipGreen) 1 else 0)
}

/** The distance in mesh units that white stands for in the baked height map, or 0 when there is none. */
fun DittoSceneMaterialStack.bakedHeightRange(): Float = scene.native.creative.dmMatStackBakedHeightRange.invokeExact(stackPtr) as Float

/** How many times brighter the glow is than its exported map, from 1 on. */
fun DittoSceneMaterialStack.glowStrength(): Float = scene.native.creative.dmMatStackGlowStrength.invokeExact(stackPtr) as Float

fun DittoSceneMaterialStack.hasBakedMap(mapIndex: Int): Boolean =
    (scene.native.creative.dmMatStackHasBakedMap.invokeExact(stackPtr, mapIndex) as Int) != 0
