package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.beginPaintStroke
import com.isycat.ditto3d.kernel.endPaintStroke
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

internal fun Ditto3dPaintController.paintAtSync(
    scene: DittoScene,
    set: PaintSet,
    hitPos: Vec3,
    triIndex: Int,
    recordUndo: Boolean,
    pen: PaintPen = PaintPen(1f, false, false),
): PbrTextureSet = paintRibbonSync(
    scene = scene,
    set = set,
    points = listOf(hitPos),
    triIndex = triIndex,
    recordUndo = recordUndo,
    pen = pen,
)

/** See [strokeLayer]. */
internal fun Ditto3dPaintController.strokeLayer(
    set: PaintSet,
    stack: DittoSceneMaterialStack,
    mask: Boolean,
    chosen: Int? = chosenLayer(set),
): Int = strokeLayer(
    set,
    chosen,
    mask,
    read = { stack.listLayers().map { MaterialLayerItem(it.id, it.name, ScenePaintLayers.kindLabel(it.kind)) } },
    addPaintLayer = stack::addPaintLayer,
)

internal fun Ditto3dPaintController.beginPaintStrokeSync(scene: DittoScene, set: PaintSet) {
    val stack = ensureStackSync(scene, set)
    livePreviews.release(set, stack)
    val layerId = strokeLayer(set, stack, mask = doc.state.paintBrush.tool == PaintToolKind.MaskPaint)
    stack.beginPaintStroke(layerId)
}

internal fun Ditto3dPaintController.endPaintStrokeSync(set: PaintSet): Boolean {
    val recorded = stacks[set]?.endPaintStroke() ?: false
    memoryLimit.enforce()
    return recorded
}

internal fun syncPackedTexture(srcSeg: MemorySegment, tex: Texture2D, dirty: IntArray, isFullRect: Boolean) {
    copyDirtyRectFromNative(srcSeg, tex.pixels, tex.width, dirty)
    if (isFullRect) {
        tex.bumpRevision()
    } else {
        tex.markDirtyRect(dirty[0], dirty[1], dirty[2], dirty[RECT_H_IDX])
    }
}

internal fun syncPackedTextureTiles(srcSeg: MemorySegment, tex: Texture2D, rectsXywh: IntArray, rectCount: Int, isFullRect: Boolean) {
    val stride = tex.width
    val pixels = tex.pixels
    val intBytes = Ditto3dPaintController.BYTES_PER_RGBA.toLong()
    for (i in 0 until rectCount) {
        val base = i * RECT_STRIDE
        val dx = rectsXywh[base]
        val dy = rectsXywh[base + 1]
        val dw = rectsXywh[base + 2]
        val dh = rectsXywh[base + RECT_H_IDX]
        if (dx == 0 && dw == stride) {
            val startIdx = dy * stride
            MemorySegment.copy(srcSeg, ValueLayout.JAVA_INT, startIdx.toLong() * intBytes, pixels, startIdx, dw * dh)
        } else {
            for (row in 0 until dh) {
                val rowStart = (dy + row) * stride + dx
                MemorySegment.copy(srcSeg, ValueLayout.JAVA_INT, rowStart.toLong() * intBytes, pixels, rowStart, dw)
            }
        }
    }
    if (isFullRect) {
        tex.bumpRevision()
    } else {
        tex.markDirtyRects(rectsXywh, rectCount)
    }
}

internal fun copyDirtyRectFromNative(srcSeg: MemorySegment, dstPixels: IntArray, stride: Int, dirty: IntArray) {
    val dx = dirty[0]
    val dy = dirty[1]
    val dw = dirty[2]
    val dh = dirty[RECT_H_IDX]
    val intBytes = Ditto3dPaintController.BYTES_PER_RGBA.toLong()
    if (dx == 0 && dw == stride) {
        val startIdx = dy * stride
        MemorySegment.copy(srcSeg, ValueLayout.JAVA_INT, startIdx.toLong() * intBytes, dstPixels, startIdx, dw * dh)
        return
    }
    for (row in 0 until dh) {
        val rowStart = (dy + row) * stride + dx
        MemorySegment.copy(srcSeg, ValueLayout.JAVA_INT, rowStart.toLong() * intBytes, dstPixels, rowStart, dw)
    }
}

private const val RECT_H_IDX = 3
private const val RECT_STRIDE = 4
