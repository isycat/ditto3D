package com.isycat.ditto3d.kernel

import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

const val PACK_CH_BASE: Int = 1 shl 0
const val PACK_CH_AORM: Int = 1 shl 1
const val PACK_CH_NORMAL: Int = 1 shl 2
const val PACK_CH_EMISSIVE: Int = 1 shl 3
const val PACK_CH_ALL: Int = PACK_CH_BASE or PACK_CH_AORM or PACK_CH_NORMAL or PACK_CH_EMISSIVE
const val DM_USE_CACHED_BRUSH_STAMP: Int = -1

class PackedDirtyTilesResult(val rectsXywh: IntArray, val rectCount: Int, val channelMask: Int)

data class DirtyTilePackArgs(
    val targets: DirtyPbrPackTargets,
    val rectsSeg: MemorySegment,
    val maxRects: Int,
    val channelMaskSeg: MemorySegment,
    val pixelCap: Int,
    val fullRepack: Boolean,
)

fun DittoSceneMaterialStack.setBrushFrontFace(enabled: Boolean, nx: Float, ny: Float, nz: Float): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetBrushFrontFace.invokeExact(
        stackPtr,
        if (enabled) 1 else 0,
        nx,
        ny,
        nz,
    ) as Int
    ) != 0

/** The angle for [setBrushAlpha] that points the top of the tip along [ahead] for a dab at [at]. */
fun DittoSceneMaterialStack.brushPathAngle(meshId: Long, at: FloatArray, ahead: FloatArray, radius: Float): Float =
    scene.native.udimFaceGroup.dmMatStackBrushPathAngle.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        at[0],
        at[1],
        at[2],
        ahead[0],
        ahead[1],
        ahead[2],
        radius,
    ) as Float

fun DittoSceneMaterialStack.setBrushHardness(hardness: Float): Boolean =
    (scene.native.udimFaceGroup.dmMatStackSetBrushHardness.invokeExact(stackPtr, hardness.coerceIn(0f, 1f)) as Int) != 0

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

fun DittoSceneMaterialStack.setBrushMaterialMaps(maps: NativePbrMapBuffers?): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetBrushMaterialMaps.invokeExact(
        stackPtr,
        maps?.width ?: 0,
        maps?.height ?: 0,
        maps?.baseArgb ?: MemorySegment.NULL,
        maps?.aormArgb ?: MemorySegment.NULL,
        maps?.emissiveArgb ?: MemorySegment.NULL,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.paint3dMaterialRibbon(meshId: Long, pointsXyz: MemorySegment, pointCount: Int, p: MaterialDab3dParams): Int {
    val texW = if (p.useCachedStamp) DM_USE_CACHED_BRUSH_STAMP else (p.maps?.width ?: 0)
    val texH = if (p.useCachedStamp) 0 else (p.maps?.height ?: 0)
    val baseSeg = if (p.useCachedStamp) MemorySegment.NULL else (p.maps?.baseArgb ?: MemorySegment.NULL)
    val aormSeg = if (p.useCachedStamp) MemorySegment.NULL else (p.maps?.aormArgb ?: MemorySegment.NULL)
    val emSeg = if (p.useCachedStamp) MemorySegment.NULL else (p.maps?.emissiveArgb ?: MemorySegment.NULL)
    return scene.native.udimFaceGroup.dmMatStackPaint3dMaterialRibbon.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        p.dab.layerId,
        pointsXyz,
        pointCount,
        p.dab.channelMask,
        p.dab.r,
        p.dab.g,
        p.dab.b,
        p.dab.a,
        p.dab.metallic,
        p.dab.roughness,
        p.dab.height,
        p.dab.radius,
        p.dab.strength,
        p.dab.falloff.code,
        p.dab.symmetryMask,
        p.symOriginX,
        p.symOriginY,
        p.symOriginZ,
        p.radialCount,
        p.radialAxis,
        if (p.dab.eraser) 1 else 0,
        p.tiling,
        texW,
        texH,
        baseSeg,
        aormSeg,
        emSeg,
    ) as Int
}

fun DittoSceneMaterialStack.paintMask3dRibbon(meshId: Long, pointsXyz: MemorySegment, pointCount: Int, p: MaskDab3dParams): Int =
    scene.native.udimFaceGroup.dmMatStackPaintMask3dRibbon.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        p.layerId,
        pointsXyz,
        pointCount,
        p.targetValue,
        p.radius,
        p.strength,
        p.falloff.code,
        p.symmetryMask,
    ) as Int

fun DittoSceneMaterialStack.packDirtyPbrTiles(args: DirtyTilePackArgs): PackedDirtyTilesResult {
    val cnt = scene.native.udimFaceGroup.dmMatStackPackDirtyPbrTiles.invokeExact(
        stackPtr,
        args.targets.baseArgbSeg,
        args.targets.aormArgbSeg,
        args.targets.normalArgbSeg,
        args.targets.emissiveArgbSeg,
        args.pixelCap,
        if (args.fullRepack) 1 else 0,
        args.rectsSeg,
        args.maxRects,
        args.channelMaskSeg,
    ) as Int
    if (cnt <= 0) return PackedDirtyTilesResult(IntArray(0), 0, 0)
    val outRects = IntArray(cnt * 4)
    MemorySegment.copy(args.rectsSeg, ValueLayout.JAVA_INT, 0L, outRects, 0, outRects.size)
    val chMask = args.channelMaskSeg.get(ValueLayout.JAVA_INT, 0L)
    return PackedDirtyTilesResult(outRects, cnt, chMask)
}
