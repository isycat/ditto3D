package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.detectUdimGrid
import com.isycat.ditto3d.kernel.displaceMeshFromHeight
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.launch
import java.lang.foreign.ValueLayout

private const val MAX_SEAM_BLEND_PX = 8
private const val DISPLACE_MIDLEVEL = 0.5f

internal fun Ditto3dPaintController.syncAfterUvChangeSync(scene: DittoScene, meshId: Long): PbrTextureSet? {
    val stack = stacks[meshId] ?: return null
    val (cols, rows) = scene.detectUdimGrid(meshId)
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

internal fun Ditto3dPaintController.packStackTextures(meshId: Long, stack: DittoSceneMaterialStack): PbrTextureSet {
    val w = stack.width
    val h = stack.height
    val count = w * h
    doc.paintStrokeCount = stack.strokeCount()
    val (set, needsRecreate) = resolveOrCreateTextureSet(meshId, stack)
    val staging = resolveStagingBuffers(meshId, w, h, count)
    val dirty = stack.packDirtyPbr(staging.targets, pixelCap = count, fullRepack = needsRecreate) ?: return set
    val isFullRect = needsRecreate || (dirty[2] == w && dirty[3] == h)
    set.baseColor?.let { syncPackedTexture(staging.targets.baseArgbSeg, it, dirty, isFullRect) }
    set.aorm?.let { syncPackedTexture(staging.targets.aormArgbSeg, it, dirty, isFullRect) }
    set.normal?.let { syncPackedTexture(staging.targets.normalArgbSeg, it, dirty, isFullRect) }
    set.emissive?.let { syncPackedTexture(staging.targets.emissiveArgbSeg, it, dirty, isFullRect) }
    return set
}

private fun Ditto3dPaintController.resolveOrCreateTextureSet(meshId: Long, stack: DittoSceneMaterialStack): Pair<PbrTextureSet, Boolean> {
    val w = stack.width
    val h = stack.height
    val existing = reusableTextures[meshId]
    val matches = existing != null &&
        existing.baseColor?.width == w &&
        existing.baseColor?.height == h &&
        existing.udimCols == stack.udimCols &&
        existing.udimRows == stack.udimRows
    if (matches) return existing to false
    val count = w * h
    val created = PbrTextureSet(
        baseColor = Texture2D(w, h, IntArray(count)),
        aorm = Texture2D(w, h, IntArray(count)),
        emissive = Texture2D(w, h, IntArray(count)),
        normal = Texture2D(w, h, IntArray(count)),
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
