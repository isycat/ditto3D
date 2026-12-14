package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DirtyTilePackArgs
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.PACK_CH_AORM
import com.isycat.ditto3d.kernel.PACK_CH_BASE
import com.isycat.ditto3d.kernel.PACK_CH_EMISSIVE
import com.isycat.ditto3d.kernel.PACK_CH_NORMAL
import com.isycat.ditto3d.kernel.PackedDirtyTilesResult
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.detectUdimGrid
import com.isycat.ditto3d.kernel.displaceMeshFromHeight
import com.isycat.ditto3d.kernel.packDirtyPbrTiles
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.nativePixels
import com.isycat.ditto3d.viewport.nativeTexture2D
import kotlinx.coroutines.launch
import java.lang.foreign.ValueLayout

private const val MAX_SEAM_BLEND_PX = 8
private const val DISPLACE_MIDLEVEL = 0.5f

internal fun Ditto3dPaintController.syncAfterUvChangeSync(scene: DittoScene, meshId: Long): PbrTextureSet? {
    val stack = stacks[meshId] ?: return null
    val allowedCols = doc.state.uvPrefs.udimTiles.coerceAtLeast(1)
    val (detectedCols, _) = scene.detectUdimGrid(meshId)
    val cols = detectedCols.coerceIn(1, allowedCols)
    val rows = 1
    val baseRes = doc.state.paintBrush.textureResolution.coerceIn(
        Ditto3dPaintController.MIN_TILE_RES,
        Ditto3dPaintController.MAX_TILE_RES,
    )
    val tileRes = if (cols * rows > Ditto3dPaintController.LARGE_UDIM_THRESHOLD) {
        baseRes.coerceAtMost(Ditto3dPaintController.LARGE_UDIM_TILE_RES)
    } else {
        baseRes
    }
    bakedMeshes.remove(meshId)
    stack.reprojectStrokes(ReprojectStrokesParams(meshId, tileRes, tileRes, cols, rows))
    reusableTextures.remove(meshId)
    packBuffers.remove(meshId)
    return packStackTextures(meshId, stack)
}

internal fun Ditto3dPaintController.packStackTextures(
    meshId: Long,
    stack: DittoSceneMaterialStack,
    updateStrokeCount: Boolean = true,
): PbrTextureSet {
    val w = stack.width
    val h = stack.height
    val count = w * h
    if (updateStrokeCount) {
        val strokes = stack.strokeCount()
        if (doc.paintStrokeCount != strokes) doc.paintStrokeCount = strokes
    }
    val staging = resolveStagingBuffers(meshId, w, h, count)
    val (set, needsRecreate) = resolveOrCreateTextureSet(meshId, stack, staging)
    val packed = stack.packDirtyPbrTiles(
        DirtyTilePackArgs(
            targets = staging.targets,
            rectsSeg = tileRectsSeg,
            maxRects = Ditto3dPaintController.MAX_DIRTY_TILE_RECTS,
            channelMaskSeg = channelMaskSeg,
            pixelCap = count,
            fullRepack = needsRecreate,
        ),
    )
    if (packed.rectCount <= 0) return set
    val isFullRect = needsRecreate || (packed.rectCount == 1 && packed.rectsXywh[2] == w && packed.rectsXywh[3] == h)
    val ch = if (isFullRect) -1 else packed.channelMask
    markChannelTilesDirty((ch and PACK_CH_BASE) != 0, set.baseColor, packed, isFullRect)
    markChannelTilesDirty((ch and PACK_CH_AORM) != 0, set.aorm, packed, isFullRect)
    markChannelTilesDirty((ch and PACK_CH_NORMAL) != 0, set.normal, packed, isFullRect)
    markChannelTilesDirty((ch and PACK_CH_EMISSIVE) != 0, set.emissive, packed, isFullRect)
    return set
}

private fun markChannelTilesDirty(dirty: Boolean, tex: Texture2D?, packed: PackedDirtyTilesResult, isFullRect: Boolean) {
    if (dirty && tex != null) {
        tex.markDirtyRectsNative(packed.rectsXywh, packed.rectCount, isFullRect)
    }
}

private fun Ditto3dPaintController.resolveOrCreateTextureSet(
    meshId: Long,
    stack: DittoSceneMaterialStack,
    staging: Ditto3dPaintController.PackStagingBuffers,
): Pair<PbrTextureSet, Boolean> {
    val w = stack.width
    val h = stack.height
    val existing = reusableTextures[meshId]
    val matches = existing != null &&
        existing.baseColor?.width == w &&
        existing.baseColor?.height == h &&
        existing.baseColor?.nativePixels === staging.targets.baseArgbSeg &&
        existing.udimCols == stack.udimCols &&
        existing.udimRows == stack.udimRows
    if (matches) return existing to false
    val created = PbrTextureSet(
        baseColor = nativeTexture2D(w, h, staging.targets.baseArgbSeg),
        aorm = nativeTexture2D(w, h, staging.targets.aormArgbSeg),
        emissive = nativeTexture2D(w, h, staging.targets.emissiveArgbSeg),
        normal = nativeTexture2D(w, h, staging.targets.normalArgbSeg),
        udimCols = stack.udimCols,
        udimRows = stack.udimRows,
    )
    reusableTextures[meshId] = created
    return created to true
}

private fun Ditto3dPaintController.resolveStagingBuffers(
    meshId: Long,
    w: Int,
    h: Int,
    count: Int,
): Ditto3dPaintController.PackStagingBuffers = packBuffers[meshId]?.takeIf { it.width == w && it.height == h }
    ?: Ditto3dPaintController.PackStagingBuffers(
        width = w,
        height = h,
        targets = DirtyPbrPackTargets(
            baseArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
            aormArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
            normalArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
            emissiveArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
            rectSeg = mapArena.allocate(ValueLayout.JAVA_INT, Ditto3dPaintController.RECT_INT_COUNT),
        ),
    ).also { packBuffers[meshId] = it }

internal fun Ditto3dPaintController.setSeamBlendPx(seamBlendPx: Int) {
    val clamped = seamBlendPx.coerceIn(0, MAX_SEAM_BLEND_PX)
    doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(seamBlendPx = clamped))
    scheduleLiveStackMutation { stack -> stack.setSeamBlendPx(clamped) }
}

internal fun Ditto3dPaintController.reprojectActiveResolution(tileResolution: Int) {
    val meshId = doc.state.activeObjectId ?: return
    val res = tileResolution.coerceIn(Ditto3dPaintController.MIN_TILE_RES, Ditto3dPaintController.MAX_TILE_RES)
    doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(textureResolution = res))
    doc.context.scope.launch {
        val (replayed, tex) = doc.actor.runOnKernel { scene ->
            val stack = ensureStackSync(scene, meshId)
            val (cols, rows) = scene.detectUdimGrid(meshId)
            val dabs = stack.reprojectStrokes(ReprojectStrokesParams(meshId, res, res, cols, rows))
            dabs to packStackTextures(meshId, stack)
        }
        doc.attachMeshTexture(meshId, tex)
        doc.announce("Re-projected $replayed dabs @ ${res}px")
    }
}

internal fun Ditto3dPaintController.applyCrackFreeDisplacement() {
    val meshId = doc.state.activeObjectId ?: return
    val strength = doc.state.paintBrush.displacementStrength
    doc.context.scope.launch {
        val (moved, summary) = doc.actor.runOnKernel { scene ->
            val stack = ensureStackSync(scene, meshId)
            stack.evaluateDirty()
            val cnt = stack.displaceMeshFromHeight(meshId, strength = strength, midlevel = DISPLACE_MIDLEVEL)
            cnt to doc.actor.summarizeSync(scene, meshId)
        }
        if (moved > 0) {
            doc.actions.applySummary(meshId, "Height Displacement", summary, announceOp = true)
        }
    }
}
