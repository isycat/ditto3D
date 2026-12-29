package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DirtyTilePackArgs
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.NativePbrMapBuffers
import com.isycat.ditto3d.kernel.PACK_CH_AORM
import com.isycat.ditto3d.kernel.PACK_CH_BASE
import com.isycat.ditto3d.kernel.PACK_CH_EMISSIVE
import com.isycat.ditto3d.kernel.PACK_CH_NORMAL
import com.isycat.ditto3d.kernel.PackedDirtyTilesResult
import com.isycat.ditto3d.kernel.RemeshOutcome
import com.isycat.ditto3d.kernel.RemeshReport
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.detectUdimGrid
import com.isycat.ditto3d.kernel.joinSlotMaps
import com.isycat.ditto3d.kernel.livePreview
import com.isycat.ditto3d.kernel.memoryBytes
import com.isycat.ditto3d.kernel.packCustomChannel
import com.isycat.ditto3d.kernel.packDirtyPbrTiles
import com.isycat.ditto3d.kernel.packOpenPbrLobes
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.rest
import com.isycat.ditto3d.kernel.setHistoryBudget
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.setSlotMaps
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.nativePixels
import com.isycat.ditto3d.viewport.nativeTexture2D
import kotlinx.coroutines.launch
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

internal fun Ditto3dPaintController.syncAfterUvChangeSync(scene: DittoScene, set: PaintSet): PbrTextureSet? {
    val stack = stacks[set] ?: return null
    val shape = paintTileShape(scene.detectUdimGrid(set.mesh).first)
    val cols = shape.columns
    val rows = 1
    val tileRes = shape.tileSize
    stack.reprojectStrokes(ReprojectStrokesParams(set.mesh, tileRes, tileRes, cols, rows))
    reusableTextures.remove(set)
    pushedBrushStamps.remove(set)
    pushedBrushAlphas.remove(set)
    openPbrInactiveSets.remove(set)
    return packStackTextures(set, stack)
}

internal fun Ditto3dPaintController.remeshSync(
    sets: List<PaintSet>,
    remesh: (List<DittoSceneMaterialStack>) -> RemeshReport,
): PaintedRemesh {
    val moved = sets.mapNotNull { set -> stacks[set]?.let { set to it } }.toMap()
    val report = remesh(moved.values.toList())
    if (report.outcome != RemeshOutcome.Done) return PaintedRemesh(report, emptyMap())
    pushedBrushStamps -= moved.keys
    pushedBrushAlphas -= moved.keys
    openPbrInactiveSets -= moved.keys
    return PaintedRemesh(report, moved.filterKeys(doc::shows).mapValues { (set, stack) -> packStackTextures(set, stack) })
}

internal fun Ditto3dPaintController.copyLayersSync(from: PaintSet, to: PaintSet): Boolean {
    val copy = stacks[from]?.copy(to.slot) ?: return false
    stacks.remove(to)?.close()
    reusableTextures.remove(to)
    packBuffers.remove(to)
    pushedBrushStamps.remove(to)
    pushedBrushAlphas.remove(to)
    openPbrInactiveSets.remove(to)
    registeredCustomChannels.keys.removeAll { it.first == to }
    registeredCustomChannels += registeredCustomChannels.filterKeys { it.first == from }.mapKeys { to to it.key.second }
    stacks[to] = copy
    copy.syncUvGutter(to.mesh)
    return true
}

/** Gives the layer that shows a model's own textures their normal map, on the material [slots] that the layers are for. */
internal fun setImportedNormals(set: PaintSet, stack: DittoSceneMaterialStack, layerId: Int, slots: IntRange, maps: FillMapPixels) {
    Arena.ofConfined().use { arena ->
        val native = { pixels: IntArray ->
            arena.allocate(ValueLayout.JAVA_INT, pixels.size.toLong()).copyFrom(MemorySegment.ofArray(pixels))
        }
        val buffers = NativePbrMapBuffers(maps.width, maps.height, native(maps.baseArgb), native(maps.aormArgb), native(maps.emissiveArgb))
        val normals = maps.normalArgb?.let(native)
        for (slot in slots) stack.setSlotMaps(layerId, slot, buffers, normals)
    }
    stack.joinSlotMaps(set.mesh)
}

/** Room for [count] pixels, freed when nothing uses it any more. A 4K image takes 64 MB, so it must not live as long as the controller. */
internal fun allocatePixels(count: Int): MemorySegment = Arena.ofAuto().allocate(ValueLayout.JAVA_INT, count.toLong())

/** The textures of a set that shows. One of another look gets none until it does. */
internal fun Ditto3dPaintController.packStackTextures(
    set: PaintSet,
    stack: DittoSceneMaterialStack,
    updateStrokeCount: Boolean = true,
): PbrTextureSet {
    if (!doc.shows(set)) return PbrTextureSet()
    memoryLimit.touch(set)
    val w = stack.width
    val h = stack.height
    val count = w * h
    if (updateStrokeCount) {
        val strokes = stack.strokeCount()
        if (doc.paintStrokeCount != strokes) doc.paintStrokeCount = strokes
    }
    val staging = resolveStagingBuffers(set, w, h, count)
    val (textures, needsRecreate) = resolveOrCreateTextureSet(set, stack, staging)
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
    if (packed.rectCount <= 0) return textures
    val isFullRect = markChangedTextures(textures, packed, w, h, all = needsRecreate)
    doc.customChannelSolo?.let { chName ->
        packCustomSoloSync(set, stack, chName)?.let { soloTex ->
            if (doc.customSoloTextures[set] !== soloTex) {
                doc.customSoloTextures = doc.customSoloTextures + (set to soloTex)
            }
        }
    }
    return packOpenPbrLobes(set, stack, textures, packed, isFullRect)
}

internal fun Ditto3dPaintController.packCustomSoloSync(set: PaintSet, stack: DittoSceneMaterialStack, channelName: String): Texture2D? {
    val w = stack.width
    val h = stack.height
    val count = w * h
    if (count <= 0) return null
    val existing = doc.customSoloTextures[set]?.takeIf { it.width == w && it.height == h && it.nativePixels != null }
    val seg = existing?.nativePixels ?: allocatePixels(count)
    if (!stack.packCustomChannel(channelName, seg, count)) return null
    val tex = existing ?: nativeTexture2D(w, h, seg)
    tex.bumpRevision()
    return tex
}

private fun Ditto3dPaintController.packOpenPbrLobes(
    set: PaintSet,
    stack: DittoSceneMaterialStack,
    textures: PbrTextureSet,
    packed: PackedDirtyTilesResult,
    isFullRect: Boolean,
): PbrTextureSet {
    val existing = textures.openPbr
    val hasCustom = doc.paint.customChannels.isNotEmpty() || doc.state.projectSettings.channels.any { !it.builtIn }
    val staging = packBuffers[set]
    val inactive = existing == null && (!hasCustom || set in openPbrInactiveSets)
    if (staging == null || inactive) return textures
    val count = stack.width * stack.height
    val lobeSeg = staging.openPbrArgbSeg ?: allocatePixels(count).also { staging.openPbrArgbSeg = it }
    if (!stack.packOpenPbrLobes(lobeSeg, staging.targets.baseArgbSeg, count, tileRectsSeg, packed.rectCount)) {
        if (existing == null) {
            openPbrInactiveSets.add(set)
            staging.openPbrArgbSeg = null
        }
        return textures
    }
    val lobeTex = existing ?: nativeTexture2D(stack.width, stack.height, lobeSeg)
    markChannelTilesDirty(true, lobeTex, packed, isFullRect || existing == null)
    return if (existing != null) textures else textures.copy(openPbr = lobeTex).also { reusableTextures[set] = it }
}

/** Returns whether the change covers the whole texture. */
private fun markChangedTextures(textures: PbrTextureSet, packed: PackedDirtyTilesResult, w: Int, h: Int, all: Boolean): Boolean {
    val isFullRect = all || (packed.rectCount == 1 && packed.rectsXywh[2] == w && packed.rectsXywh[3] == h)
    // The kernel names the textures whose pixels changed, also when the change covers the whole texture.
    val ch = if (all) -1 else packed.channelMask
    markChannelTilesDirty((ch and PACK_CH_BASE) != 0, textures.baseColor, packed, isFullRect)
    markChannelTilesDirty((ch and PACK_CH_AORM) != 0, textures.aorm, packed, isFullRect)
    markChannelTilesDirty((ch and PACK_CH_NORMAL) != 0, textures.normal, packed, isFullRect)
    markChannelTilesDirty((ch and PACK_CH_EMISSIVE) != 0, textures.emissive, packed, isFullRect)
    return isFullRect
}

private fun markChannelTilesDirty(dirty: Boolean, tex: Texture2D?, packed: PackedDirtyTilesResult, isFullRect: Boolean) {
    if (dirty && tex != null) {
        tex.markDirtyRectsNative(packed.rectsXywh, packed.rectCount, isFullRect)
    }
}

private fun Ditto3dPaintController.resolveOrCreateTextureSet(
    set: PaintSet,
    stack: DittoSceneMaterialStack,
    staging: Ditto3dPaintController.PackStagingBuffers,
): Pair<PbrTextureSet, Boolean> {
    val existing = reusableTextures[set]?.takeIf { staging.shownBy(it, stack) }
    if (existing != null) return existing to false
    return staging.textureSet(stack).also { reusableTextures[set] = it } to true
}

/** Whether [textures] shows these pixels, with the tiles that [stack] has now. */
private fun Ditto3dPaintController.PackStagingBuffers.shownBy(textures: PbrTextureSet, stack: DittoSceneMaterialStack): Boolean =
    textures.baseColor?.nativePixels === targets.baseArgbSeg && textures.udimCols == stack.udimCols && textures.udimRows == stack.udimRows

private fun Ditto3dPaintController.PackStagingBuffers.textureSet(stack: DittoSceneMaterialStack) = PbrTextureSet(
    baseColor = nativeTexture2D(width, height, targets.baseArgbSeg),
    aorm = nativeTexture2D(width, height, targets.aormArgbSeg),
    emissive = nativeTexture2D(width, height, targets.emissiveArgbSeg),
    normal = nativeTexture2D(width, height, targets.normalArgbSeg),
    udimCols = stack.udimCols,
    udimRows = stack.udimRows,
    hasGlowStrength = true,
)

private fun Ditto3dPaintController.resolveStagingBuffers(
    set: PaintSet,
    w: Int,
    h: Int,
    count: Int,
): Ditto3dPaintController.PackStagingBuffers = packBuffers[set]?.takeIf { it.width == w && it.height == h }
    ?: allocateStaging(w, h, count).also { packBuffers[set] = it }

private fun allocateStaging(w: Int, h: Int, count: Int) = Ditto3dPaintController.PackStagingBuffers(
    width = w,
    height = h,
    targets = DirtyPbrPackTargets(
        baseArgbSeg = allocatePixels(count),
        aormArgbSeg = allocatePixels(count),
        normalArgbSeg = allocatePixels(count),
        emissiveArgbSeg = allocatePixels(count),
        rectSeg = Arena.ofAuto().allocate(ValueLayout.JAVA_INT, Ditto3dPaintController.RECT_INT_COUNT),
    ),
)

internal class StackMemoryUse(private val previews: LivePreviewTextures) : PaintMemoryUse<DittoSceneMaterialStack> {
    override fun bytes(stack: DittoSceneMaterialStack): Long = stack.memoryBytes()

    override fun rest(set: PaintSet, stack: DittoSceneMaterialStack) {
        previews.forget(set)
        stack.rest()
    }

    override fun limitHistory(stack: DittoSceneMaterialStack, bytes: Long) = stack.setHistoryBudget(bytes)
}

/** Textures of the small live copies that stand in for large ones while a slider moves. */
internal class LivePreviewTextures {
    private class Shown(val staging: Ditto3dPaintController.PackStagingBuffers, val textures: PbrTextureSet)

    private val shown = HashMap<PaintSet, Shown>()

    /** Null when the textures of [stack] are small enough by themselves. */
    fun pack(paint: Ditto3dPaintController, set: PaintSet, stack: DittoSceneMaterialStack): PbrTextureSet? {
        val small = stack.livePreview(LiveEdits.EDGE) ?: return null
        val count = small.width * small.height
        val known = shown[set]?.takeIf {
            it.staging.width == small.width && it.staging.height == small.height && it.staging.shownBy(it.textures, small)
        }
        val now = known ?: allocateStaging(small.width, small.height, count).let { Shown(it, it.textureSet(small)) }
        shown[set] = now
        val packed = small.packDirtyPbrTiles(
            DirtyTilePackArgs(
                targets = now.staging.targets,
                rectsSeg = paint.tileRectsSeg,
                maxRects = Ditto3dPaintController.MAX_DIRTY_TILE_RECTS,
                channelMaskSeg = paint.channelMaskSeg,
                pixelCap = count,
                fullRepack = known == null,
            ),
        )
        if (packed.rectCount > 0) markChangedTextures(now.textures, packed, small.width, small.height, all = known == null)
        return now.textures
    }

    /** Frees the copy of one object, which the next slider makes again. */
    fun release(set: PaintSet, stack: DittoSceneMaterialStack) {
        if (shown.remove(set) != null) stack.livePreview(0)
    }

    fun forget(set: PaintSet) {
        shown.remove(set)
    }

    fun clear() = shown.clear()
}
