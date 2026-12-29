package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

fun DittoSceneMaterialStack.beginPaintStroke(layerId: Int): Boolean =
    (scene.native.ops.dmMatStackBeginPaintStroke.invokeExact(stackPtr, layerId) as Int) != 0

fun DittoSceneMaterialStack.endPaintStroke(): Boolean = (scene.native.ops.dmMatStackEndPaintStroke.invokeExact(stackPtr) as Int) != 0

class DirtyPbrPackTargets(
    val baseArgbSeg: MemorySegment,
    val aormArgbSeg: MemorySegment,
    val normalArgbSeg: MemorySegment = MemorySegment.NULL,
    val emissiveArgbSeg: MemorySegment = MemorySegment.NULL,
    val rectSeg: MemorySegment,
)

fun DittoSceneMaterialStack.packDirtyPbr(targets: DirtyPbrPackTargets, pixelCap: Int, fullRepack: Boolean): IntArray? {
    val changed = (
        scene.native.ops.dmMatStackPackDirtyPbr.invokeExact(
            stackPtr,
            targets.baseArgbSeg,
            targets.aormArgbSeg,
            targets.normalArgbSeg,
            targets.emissiveArgbSeg,
            pixelCap,
            if (fullRepack) 1 else 0,
            targets.rectSeg,
        ) as Int
        ) != 0
    if (!changed) return null
    val dx = targets.rectSeg.get(ValueLayout.JAVA_INT, 0L)
    val dy = targets.rectSeg.get(ValueLayout.JAVA_INT, INT_BYTE_STRIDE)
    val dw = targets.rectSeg.get(ValueLayout.JAVA_INT, INT_BYTE_STRIDE * 2L)
    val dh = targets.rectSeg.get(ValueLayout.JAVA_INT, INT_BYTE_STRIDE * 3L)
    return if (dw > 0 && dh > 0) intArrayOf(dx, dy, dw, dh) else null
}

fun DittoSceneMaterialStack.packDirtyBaseAorm(
    baseArgbSeg: MemorySegment,
    aormArgbSeg: MemorySegment,
    pixelCap: Int,
    fullRepack: Boolean,
    rectSeg: MemorySegment,
): IntArray? {
    val changed = (
        scene.native.ops.dmMatStackPackDirtyBaseAorm.invokeExact(
            stackPtr,
            baseArgbSeg,
            aormArgbSeg,
            pixelCap,
            if (fullRepack) 1 else 0,
            rectSeg,
        ) as Int
        ) != 0
    if (!changed) return null
    val dx = rectSeg.get(ValueLayout.JAVA_INT, 0L)
    val dy = rectSeg.get(ValueLayout.JAVA_INT, INT_BYTE_STRIDE)
    val dw = rectSeg.get(ValueLayout.JAVA_INT, INT_BYTE_STRIDE * 2L)
    val dh = rectSeg.get(ValueLayout.JAVA_INT, INT_BYTE_STRIDE * 3L)
    return if (dw > 0 && dh > 0) intArrayOf(dx, dy, dw, dh) else null
}

private const val INT_BYTE_STRIDE = 4L

fun DittoSceneMaterialStack.refreshDimensionsFromNative(): Boolean {
    val before = listOf(width, height, udimCols, udimRows)
    Arena.ofConfined().use { arena ->
        val first = arena.allocate(ValueLayout.JAVA_INT)
        val second = arena.allocate(ValueLayout.JAVA_INT)
        scene.native.creative.dmMatStackChannelPtr.invokeExact(stackPtr, 0, first, second) as MemorySegment
        width = first.get(ValueLayout.JAVA_INT, 0L)
        height = second.get(ValueLayout.JAVA_INT, 0L)
        if ((scene.native.creative.dmMatStackUdimGrid.invokeExact(stackPtr, first, second) as Int) != 0) {
            udimCols = first.get(ValueLayout.JAVA_INT, 0L)
            udimRows = second.get(ValueLayout.JAVA_INT, 0L)
        }
    }
    return before != listOf(width, height, udimCols, udimRows)
}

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

/** Bakes which face group each texel belongs to, for masks. */
fun DittoSceneMaterialStack.bakeFaceGroups(meshId: Long): Boolean =
    (scene.native.creative.dmMatStackBakeFaceGroups.invokeExact(stackPtr, scene.scenePtr, meshId) as Int) != 0

/** Bakes the maps that there are none of yet, and keeps the others, which may come from a high-poly mesh. */
fun DittoSceneMaterialStack.bakeMissingMeshMaps(meshId: Long): Int = scene.native.creative.dmMatStackBakeMissingMeshMaps.invokeExact(
    stackPtr,
    scene.scenePtr,
    meshId,
    DEFAULT_AO_RAYS,
    SEAM_DILATION_PX,
) as Int

internal const val DEFAULT_AO_RAYS = 16
internal const val SEAM_DILATION_PX = 4
