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

fun DittoSceneMaterialStack.undoPaint(): Boolean = (scene.native.ops.dmMatStackUndo.invokeExact(stackPtr) as Int) != 0

fun DittoSceneMaterialStack.redoPaint(): Boolean = (scene.native.ops.dmMatStackRedo.invokeExact(stackPtr) as Int) != 0

fun DittoSceneMaterialStack.refreshDimensionsFromNative(meshId: Long): Boolean {
    val prevW = width
    val prevH = height
    Arena.ofConfined().use { arena ->
        val outW = arena.allocate(ValueLayout.JAVA_INT)
        val outH = arena.allocate(ValueLayout.JAVA_INT)
        scene.native.creative.dmMatStackChannelPtr.invokeExact(stackPtr, 0, outW, outH) as MemorySegment
        val w = outW.get(ValueLayout.JAVA_INT, 0L)
        val h = outH.get(ValueLayout.JAVA_INT, 0L)
        if (w > 0 && h > 0) {
            width = w
            height = h
        }
    }
    val changed = width != prevW || height != prevH
    if (changed) {
        val (cols, rows) = scene.detectUdimGrid(meshId)
        udimCols = if (cols > 0 && width % cols == 0) {
            cols
        } else {
            (width / height.coerceAtLeast(1)).coerceAtLeast(1)
        }
        udimRows = if (rows > 0 && height % rows == 0) rows else 1
    }
    return changed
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
