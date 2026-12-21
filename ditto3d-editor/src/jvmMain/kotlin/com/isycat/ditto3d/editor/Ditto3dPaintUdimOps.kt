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
import com.isycat.ditto3d.kernel.packCustomChannel
import com.isycat.ditto3d.kernel.packDirtyPbrTiles
import com.isycat.ditto3d.kernel.packOpenPbrLobes
import com.isycat.ditto3d.kernel.pushUndoSnapshot
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.nativePixels
import com.isycat.ditto3d.viewport.nativeTexture2D
import kotlinx.coroutines.launch
import java.lang.foreign.ValueLayout

internal fun Ditto3dPaintController.syncAfterUvChangeSync(scene: DittoScene, meshId: Long, saveUndo: Boolean = true): PbrTextureSet? {
    val stack = stacks[meshId] ?: return null
    val shape = paintTileShape(scene.detectUdimGrid(meshId).first)
    val cols = shape.columns
    val rows = 1
    val tileRes = shape.tileSize
    bakedMeshes.remove(meshId)
    if (saveUndo) stack.pushUndoSnapshot()
    stack.reprojectStrokes(ReprojectStrokesParams(meshId, tileRes, tileRes, cols, rows))
    reusableTextures.remove(meshId)
    packBuffers.remove(meshId)
    pushedBrushStamps.remove(meshId)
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
    doc.customChannelSolo?.let { chName ->
        packCustomSoloSync(meshId, stack, chName)?.let { soloTex ->
            if (doc.customSoloTextures[meshId] !== soloTex) {
                doc.customSoloTextures = doc.customSoloTextures + (meshId to soloTex)
            }
        }
    }
    return packOpenPbrLobes(meshId, stack, set, packed, isFullRect)
}

internal fun Ditto3dPaintController.packCustomSoloSync(meshId: Long, stack: DittoSceneMaterialStack, channelName: String): Texture2D? {
    val w = stack.width
    val h = stack.height
    val count = w * h
    if (count <= 0) return null
    val existing = doc.customSoloTextures[meshId]?.takeIf { it.width == w && it.height == h && it.nativePixels != null }
    val seg = existing?.nativePixels ?: mapArena.allocate(ValueLayout.JAVA_INT, count.toLong())
    if (!stack.packCustomChannel(channelName, seg, count)) return null
    val tex = existing ?: nativeTexture2D(w, h, seg)
    tex.bumpRevision()
    return tex
}

private fun Ditto3dPaintController.packOpenPbrLobes(
    meshId: Long,
    stack: DittoSceneMaterialStack,
    set: PbrTextureSet,
    packed: PackedDirtyTilesResult,
    isFullRect: Boolean,
): PbrTextureSet {
    val hasCustom = doc.paint.customChannels.isNotEmpty() || doc.state.projectSettings.customChannels().isNotEmpty()
    val staging = packBuffers[meshId]
    if ((!hasCustom && set.openPbr == null) || staging == null) return set
    val count = stack.width * stack.height
    val lobeSeg = staging.openPbrArgbSeg ?: mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()).also {
        staging.openPbrArgbSeg = it
    }
    if (!stack.packOpenPbrLobes(lobeSeg, staging.targets.baseArgbSeg, count, tileRectsSeg, packed.rectCount)) return set
    val existing = set.openPbr
    val lobeTex = existing ?: nativeTexture2D(stack.width, stack.height, lobeSeg)
    markChannelTilesDirty(true, lobeTex, packed, isFullRect || existing == null)
    return if (existing != null) set else set.copy(openPbr = lobeTex).also { reusableTextures[meshId] = it }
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
