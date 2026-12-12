package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PaintBrushState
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

internal fun Ditto3dPaintController.fillConfigFor(layerId: Int): FillLayerConfig {
    val meshId = doc.state.activeObjectId ?: return FillLayerConfig()
    return fillConfigs[meshId to layerId] ?: FillLayerConfig()
}

internal fun Ditto3dPaintController.invalidateMaterialCache(presetName: String) {
    cachedMaterialMaps.remove(presetName)
}

internal fun Ditto3dPaintController.paintAtSync(
    scene: DittoScene,
    meshId: Long,
    hitPos: Vec3,
    triIndex: Int,
    recordUndo: Boolean,
    pressure: Float = 1f,
    isStylus: Boolean = false,
    isEraser: Boolean = false,
): PbrTextureSet = paintRibbonSync(
    scene = scene,
    meshId = meshId,
    points = listOf(hitPos),
    triIndex = triIndex,
    recordUndo = recordUndo,
    pressure = pressure,
    isStylus = isStylus,
    isEraser = isEraser,
)

internal fun Ditto3dPaintController.updateBrush(transform: (PaintBrushState) -> PaintBrushState) {
    doc.state = doc.state.copy(paintBrush = transform(doc.state.paintBrush))
    doc.sculptCursor = doc.sculptCursor?.copy(radius = doc.state.paintBrush.radius)
    doc.requestFastRender()
}

internal fun Ditto3dPaintController.resolveTargetLayerId(stack: DittoSceneMaterialStack, tool: PaintToolKind): Int {
    val chosen = doc.activePaintLayerId
    val cachedHit = chosen?.let { id -> doc.materialLayers.firstOrNull { it.id == id } }
        ?.takeIf { tool == PaintToolKind.MaskPaint || it.kind == "Paint" }
    return when {
        cachedHit != null -> cachedHit.id
        tool == PaintToolKind.MaskPaint -> {
            val existing = stack.listLayers()
            if (chosen != null && existing.any { it.id == chosen }) {
                chosen
            } else {
                (existing.lastOrNull()?.id ?: stack.addPaintLayer()).also { doc.activePaintLayerId = it }
            }
        }
        else -> resolvePaintableLayerId(stack)
    }
}

internal fun Ditto3dPaintController.beginPaintStrokeSync(scene: DittoScene, meshId: Long) {
    val stack = ensureStackSync(scene, meshId)
    val tool = doc.state.paintBrush.tool
    if (tool == PaintToolKind.MaskPaint) return
    val layerId = resolvePaintableLayerId(stack)
    stack.beginPaintStroke(layerId)
}

internal fun Ditto3dPaintController.endPaintStrokeSync(meshId: Long): Boolean = stacks[meshId]?.endPaintStroke() ?: false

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
