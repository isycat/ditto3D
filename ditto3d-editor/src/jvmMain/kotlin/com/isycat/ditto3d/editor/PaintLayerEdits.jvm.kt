package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.LayerFilterBytes
import com.isycat.ditto3d.core.MaskEffectBytes
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.kernel.AnchorMaskRefParams
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.LayerPixelBuffer
import com.isycat.ditto3d.kernel.LayerUvTransformParams
import com.isycat.ditto3d.kernel.Paint2dUdimDabParams
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.addAnchorMaskRef
import com.isycat.ditto3d.kernel.addFaceGroupMask
import com.isycat.ditto3d.kernel.addGroupLayer
import com.isycat.ditto3d.kernel.addMaskFill
import com.isycat.ditto3d.kernel.bakeFaceGroups
import com.isycat.ditto3d.kernel.bakeFromHighPoly
import com.isycat.ditto3d.kernel.bakeMissingMeshMaps
import com.isycat.ditto3d.kernel.cancelPaintStroke
import com.isycat.ditto3d.kernel.clearMask
import com.isycat.ditto3d.kernel.duplicateLayer
import com.isycat.ditto3d.kernel.heightStrength
import com.isycat.ditto3d.kernel.importMaterialX
import com.isycat.ditto3d.kernel.invertMask
import com.isycat.ditto3d.kernel.layerSteps
import com.isycat.ditto3d.kernel.maskMapDetail
import com.isycat.ditto3d.kernel.moveLayer
import com.isycat.ditto3d.kernel.moveLayerIntoGroup
import com.isycat.ditto3d.kernel.paint2dUdimDab
import com.isycat.ditto3d.kernel.placeLayer
import com.isycat.ditto3d.kernel.refreshDimensionsFromNative
import com.isycat.ditto3d.kernel.removeLayer
import com.isycat.ditto3d.kernel.renameLayer
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.seekPaint
import com.isycat.ditto3d.kernel.setActiveFaceGroup
import com.isycat.ditto3d.kernel.setAnchorName
import com.isycat.ditto3d.kernel.setBrushEmissive
import com.isycat.ditto3d.kernel.setChannelOverride
import com.isycat.ditto3d.kernel.setColorFormat
import com.isycat.ditto3d.kernel.setFillCustomChannel
import com.isycat.ditto3d.kernel.setFillPbrMaps
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerFilters
import com.isycat.ditto3d.kernel.setLayerPixels
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.setLayerSteps
import com.isycat.ditto3d.kernel.setLayerUvTransform
import com.isycat.ditto3d.kernel.setMaskEffects
import com.isycat.ditto3d.kernel.setMaskMaps
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.stageStepPicture
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

internal fun Ditto3dPaintController.editNativeStack(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit): Int? {
    when (edit) {
        is LayerEdit.Create -> return createLayer(set, stack, edit)
        is LayerEdit.ChannelOverride -> stack.setChannelOverride(edit.layerId, edit.channelId, edit.enabled, edit.blendMode, edit.opacity)
        is LayerEdit.MoveToGroup -> stack.moveLayerIntoGroup(edit.layerId, edit.groupId)
        is LayerEdit.Place -> stack.placeLayer(edit.layerId, edit.targetId, edit.above)
        is LayerEdit.AnchorMaskRef ->
            stack.addAnchorMaskRef(AnchorMaskRefParams(edit.layerId, edit.anchorName, edit.channelCode, invert = edit.invert))
        is LayerEdit.ColorFormat -> stack.setColorFormat(edit.colorDepth, edit.colorSpace, edit.hdrUnclamped)
        is LayerEdit.ResizeUdim -> applyResizeUdim(set, stack, edit)
        is LayerEdit.SeamBlend -> stack.setSeamBlendPx(edit.pixels)
        is LayerEdit.HeightStrength -> stack.heightStrength = edit.strength
        is LayerEdit.RefreshFillMaps -> refreshMaps(set, stack, edit)
        is LayerEdit.ConfigureFill -> configureFill(set, stack, edit)
        is LayerEdit.ActiveFaceGroup -> stack.setActiveFaceGroup(edit.id)
        is LayerEdit.FaceGroupMask -> {
            stack.bakeFaceGroups(set.mesh)
            stack.addFaceGroupMask(edit.layerId, edit.group, edit.featherPx)
        }
        is LayerEdit.Dabs2d -> paintDabs(set, stack, edit)
        is LayerEdit.MaskEffects -> setMask(set, stack, edit)
        is LayerEdit.Pixels -> check(setPixels(stack, edit)) { "The channel could not be set" }
        is LayerEdit.Steps -> check(setSteps(set, stack, edit)) { "The strokes could not be set" }
        is LayerEdit.FillPixels -> setFillPixels(stack, edit.layerId, edit.maps)
        is LayerEdit.Bake -> applyBake(set, stack, edit)
        is LayerEdit.Filters -> stack.setLayerFilters(edit.layerId, LayerFilterBytes.encode(edit.filters))
        is LayerEdit.Name -> if (edit.anchor) stack.setAnchorName(edit.layerId, edit.text) else stack.renameLayer(edit.layerId, edit.text)
        is LayerEdit.CustomChannel -> stack.registerCustomChannel(edit.name, storageOf(edit.name))
        is LayerEdit.Props -> with(edit.layer) { stack.setLayerProps(id, visible, opacity, blendMode, channelMask) }
        is LayerEdit.Remove -> stack.removeLayer(edit.layerId)
        is LayerEdit.Move -> stack.moveLayer(edit.from, edit.to)
        is LayerEdit.FillMask -> stack.addMaskFill(edit.layerId, edit.white)
        is LayerEdit.InvertMask -> stack.invertMask(edit.layerId)
        is LayerEdit.ClearMask -> stack.clearMask(edit.layerId)
        is LayerEdit.Seek -> {
            stack.seekPaint(edit.position)
            syncStackDimensionsAfterUndoRedo(set, stack)
        }
        LayerEdit.CancelStroke -> {
            strokeOpen = false
            stack.cancelPaintStroke()
        }
    }
    return null
}

private fun Ditto3dPaintController.syncStackDimensionsAfterUndoRedo(set: PaintSet, stack: DittoSceneMaterialStack) {
    if (stack.refreshDimensionsFromNative()) reusableTextures.remove(set)
    // Going back to other UVs moves the padding around their islands.
    stack.syncUvGutter(set.mesh)
}

private fun setSteps(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.Steps): Boolean {
    val steps = edit.encode(stack.layerSteps(edit.layerId, edit.ofMask))
    for (picture in steps.pictures) {
        Arena.ofConfined().use { stack.stageStepPicture(edit.pixelsOf(picture).toNative(it, picture.srgb)) }
    }
    return stack.setLayerSteps(set.mesh, edit.layerId, edit.ofMask, steps.bytes)
}

private fun PaintingPixels.toNative(arena: Arena, srgb: Boolean = false): LayerPixelBuffer {
    val texels = arena.allocate(bytes.size.toLong(), Int.SIZE_BYTES.toLong())
    MemorySegment.copy(bytes, 0, texels, ValueLayout.JAVA_BYTE, 0L, bytes.size)
    return LayerPixelBuffer(width, height, components, depth.ordinal, texels, srgb)
}

private fun setPixels(stack: DittoSceneMaterialStack, edit: LayerEdit.Pixels): Boolean = Arena.ofConfined().use { arena ->
    stack.setLayerPixels(
        edit.layerId,
        edit.channel.code,
        edit.channel.name,
        edit.pixels.toNative(arena, edit.channel.isSrgb),
        edit.coverage?.toNative(arena),
    )
}

private fun Ditto3dPaintController.refreshMaps(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.RefreshFillMaps) {
    edit.links.forEach { (id, link) -> fillMaterialMaps(link, set, stack)?.let { stack.setFillPbrMaps(id, it) } }
    if (edit.maskMaterials.isEmpty()) return
    mapMaterialLayers(stack).forEachMaskMaterial { layer, effect, link ->
        if (link.id in edit.maskMaterials) fillMaterialMaps(link, set, stack)?.let { stack.setMaskMaps(layer, effect, it) }
    }
}

private fun Ditto3dPaintController.setMask(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.MaskEffects) {
    if (edit.usesBakedMaps) stack.bakeMissingMeshMaps(set.mesh)
    val layer = edit.layerId
    if (!stack.setMaskEffects(layer, MaskEffectBytes.encode(edit.effects))) return
    edit.giveMissingMaps(
        edge = { stack.maskMapDetail(layer, it)?.first ?: 0 },
        setMaterial = { effect, link -> fillMaterialMaps(link, set, stack)?.let { stack.setMaskMaps(layer, effect, it) } },
        setPicture = { effect, pixels -> withNativeMaps(pixels) { stack.setMaskMaps(layer, effect, it) } },
    )
}

private fun applyBake(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.Bake) {
    if (!edit.force) {
        stack.bakeMissingMeshMaps(set.mesh)
    } else {
        stack.bakeFromHighPoly(
            BakeHighPolyParams(
                lowMeshId = set.mesh,
                highMeshId = edit.highPolyMeshId,
                cageExtrusion = edit.cageExtrusion,
                aoRays = edit.aoRays,
                seamDilationPx = edit.seamDilationPx,
                mapMask = edit.mapMask,
                highMeshIds = edit.highPolyMeshIds,
                occluderMeshIds = edit.occluderMeshIds,
                matchMode = edit.matchMode,
                aoOcclusion = edit.aoOcclusion,
                cageMeshId = edit.cageMeshId,
            ),
        )
    }
}

private fun Ditto3dPaintController.applyResizeUdim(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.ResizeUdim) {
    stack.reprojectStrokes(ReprojectStrokesParams(set.mesh, edit.tileResolution, edit.tileResolution, edit.cols, edit.rows))
    reusableTextures.remove(set)
}

private fun Ditto3dPaintController.createLayer(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.Create): Int? = when (edit) {
    LayerEdit.Paint -> stack.addPaintLayer()
    is LayerEdit.AddGroup -> stack.addGroupLayer(edit.name, edit.passThrough).takeIf { it > 0 }
    is LayerEdit.ImportMaterialX -> stack.importMaterialX(edit.xml).takeIf { it > 0 }
    is LayerEdit.Fill -> with(edit.config) {
        val ht = (height * 0.5f + 0.5f).coerceIn(0f, 1f)
        val id = stack.addFillLayer(baseR, baseG, baseB, metallic, roughness, ht)
        materialLink?.let { fillMaterialMaps(it, set, stack) }?.let { stack.setFillPbrMaps(id, it) }
        customValues.forEach { (name, value) -> stack.setFillCustomChannel(id, name, value) }
        id
    }
    is LayerEdit.Smart -> applySmart(set, edit) { editNativeStack(set, stack, it) }
    is LayerEdit.Duplicate -> stack.duplicateLayer(edit.layerId).takeIf { it > 0 }
}

private fun Ditto3dPaintController.configureFill(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.ConfigureFill) {
    with(edit.config) {
        if (projection != FillProjectionKind.Uv) stack.bakeMissingMeshMaps(set.mesh)
        stack.setLayerUvTransform(
            LayerUvTransformParams(
                edit.layerId,
                projection.code,
                tiling,
                offsetU,
                offsetV,
                edit.angleRad,
                triplanarHardness,
                tileEdgeBlend,
            ),
        )
        val link = materialLink
        val maps = if (edit.changeMaps) link?.let { fillMaterialMaps(it, set, stack) } else null
        if (edit.changeMaps && (link == null || maps != null)) stack.setFillPbrMaps(edit.layerId, maps)
        stack.setFillValues(
            FillValuesParams(
                edit.layerId,
                baseR,
                baseG,
                baseB,
                opacity,
                metallic,
                roughness,
                edit.normalizedHeight,
                edit.emissiveR,
                edit.emissiveG,
                edit.emissiveB,
            ),
        )
        customValues.forEach { (name, value) -> stack.setFillCustomChannel(edit.layerId, name, value) }
    }
}

private fun Ditto3dPaintController.paintDabs(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.Dabs2d) {
    with(edit.brush) {
        val layerId = strokeLayer(set, stack, edit.mask, edit.selected)
        stack.setBrushEmissive(emissiveR * edit.emissive, emissiveG * edit.emissive, emissiveB * edit.emissive)
        for ((u, v) in edit.points) {
            stack.paint2dUdimDab(
                Paint2dUdimDabParams(
                    layerId, u, v, channelMask, baseR, baseG, baseB, metallic, roughness,
                    edit.height, edit.radius, edit.strength, edit.falloff, edit.eraser, edit.mask, if (maskPaintWhite) 1f else 0f,
                ),
            )
        }
    }
}
