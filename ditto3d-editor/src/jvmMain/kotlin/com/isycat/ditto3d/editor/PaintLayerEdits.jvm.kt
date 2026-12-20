package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.kernel.AnchorMaskRefParams
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.LayerUvTransformParams
import com.isycat.ditto3d.kernel.Paint2dUdimDabParams
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.addAnchorMaskRef
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.addFaceGroupMask
import com.isycat.ditto3d.kernel.addGroupLayer
import com.isycat.ditto3d.kernel.addLayerFilter
import com.isycat.ditto3d.kernel.addMaskFill
import com.isycat.ditto3d.kernel.addNoiseMask
import com.isycat.ditto3d.kernel.addPositionMask
import com.isycat.ditto3d.kernel.addWorldNormalMask
import com.isycat.ditto3d.kernel.bakeFromHighPoly
import com.isycat.ditto3d.kernel.clearLayerFilters
import com.isycat.ditto3d.kernel.clearMask
import com.isycat.ditto3d.kernel.duplicateLayer
import com.isycat.ditto3d.kernel.importMaterialX
import com.isycat.ditto3d.kernel.invertMask
import com.isycat.ditto3d.kernel.moveLayer
import com.isycat.ditto3d.kernel.moveLayerIntoGroup
import com.isycat.ditto3d.kernel.paint2dUdimDab
import com.isycat.ditto3d.kernel.redoPaint
import com.isycat.ditto3d.kernel.refreshDimensionsFromNative
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.ditto3d.kernel.removeLayer
import com.isycat.ditto3d.kernel.renameLayer
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.setActiveFaceGroup
import com.isycat.ditto3d.kernel.setAnchorName
import com.isycat.ditto3d.kernel.setBrushEmissive
import com.isycat.ditto3d.kernel.setChannelOverride
import com.isycat.ditto3d.kernel.setColorFormat
import com.isycat.ditto3d.kernel.setFillCustomChannel
import com.isycat.ditto3d.kernel.setFillPbrMaps
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.setLayerUvTransform
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.undoPaint

internal fun Ditto3dPaintController.editNativeStack(meshId: Long, stack: DittoSceneMaterialStack, edit: LayerEdit): Int? {
    when (edit) {
        is LayerEdit.Create -> return createLayer(meshId, stack, edit)
        is LayerEdit.ChannelOverride -> stack.setChannelOverride(edit.layerId, edit.channelId, edit.enabled, edit.blendMode, edit.opacity)
        is LayerEdit.MoveToGroup -> stack.moveLayerIntoGroup(edit.layerId, edit.groupId)
        is LayerEdit.AnchorMaskRef ->
            stack.addAnchorMaskRef(AnchorMaskRefParams(edit.layerId, edit.anchorName, edit.channelCode, invert = edit.invert))
        is LayerEdit.ColorFormat -> stack.setColorFormat(edit.colorDepth, edit.colorSpace, edit.hdrUnclamped)
        is LayerEdit.ResizeUdim -> applyResizeUdim(meshId, stack, edit)
        is LayerEdit.SeamBlend -> stack.setSeamBlendPx(edit.pixels)
        is LayerEdit.ConfigureFill -> configureFill(meshId, stack, edit)
        is LayerEdit.ActiveFaceGroup -> stack.setActiveFaceGroup(edit.id)
        is LayerEdit.FaceGroupMask -> {
            stack.bakeMeshMaps(meshId)
            stack.addFaceGroupMask(edit.layerId, edit.group, edit.featherPx)
        }
        is LayerEdit.Dabs2d -> paintDabs(stack, edit)
        is LayerEdit.Effect -> applyMask(meshId, stack, edit)
        is LayerEdit.Bake -> applyBake(meshId, stack, edit)
        is LayerEdit.Filter -> if (edit.kind < 0) {
            stack.clearLayerFilters(edit.layerId)
        } else {
            stack.addLayerFilter(edit.layerId, edit.kind, edit.a, edit.b, edit.c)
        }
        is LayerEdit.Name -> if (edit.anchor) stack.setAnchorName(edit.layerId, edit.text) else stack.renameLayer(edit.layerId, edit.text)
        is LayerEdit.CustomChannel -> stack.registerCustomChannel(edit.name)
        is LayerEdit.Props -> with(edit.layer) { stack.setLayerProps(id, visible, opacity, blendMode, channelMask) }
        is LayerEdit.Remove -> stack.removeLayer(edit.layerId)
        is LayerEdit.Move -> stack.moveLayer(edit.from, edit.to)
        is LayerEdit.FillMask -> stack.addMaskFill(edit.layerId, edit.white)
        is LayerEdit.InvertMask -> stack.invertMask(edit.layerId)
        is LayerEdit.ClearMask -> stack.clearMask(edit.layerId)
        LayerEdit.Undo -> {
            stack.undoPaint()
            syncStackDimensionsAfterUndoRedo(meshId, stack)
        }
        LayerEdit.Redo -> {
            stack.redoPaint()
            syncStackDimensionsAfterUndoRedo(meshId, stack)
        }
    }
    return null
}

private fun Ditto3dPaintController.syncStackDimensionsAfterUndoRedo(meshId: Long, stack: DittoSceneMaterialStack) {
    if (stack.refreshDimensionsFromNative(meshId)) {
        bakedMeshes.remove(meshId)
        reusableTextures.remove(meshId)
        packBuffers.remove(meshId)
    }
}

private fun Ditto3dPaintController.applyBake(meshId: Long, stack: DittoSceneMaterialStack, edit: LayerEdit.Bake) {
    if (edit.force) bakedMeshes.remove(meshId)
    if (edit.force || meshId !in bakedMeshes) {
        stack.bakeFromHighPoly(
            BakeHighPolyParams(
                lowMeshId = meshId,
                highMeshId = edit.highPolyMeshId,
                cageExtrusion = edit.cageExtrusion,
                aoRays = edit.aoRays,
                seamDilationPx = edit.seamDilationPx,
                mapMask = edit.mapMask,
                flipGreen = edit.flipGreen,
            ),
        )
        bakedMeshes += meshId
    }
}

private fun Ditto3dPaintController.applyResizeUdim(meshId: Long, stack: DittoSceneMaterialStack, edit: LayerEdit.ResizeUdim) {
    stack.reprojectStrokes(ReprojectStrokesParams(meshId, edit.tileResolution, edit.tileResolution, edit.cols, edit.rows))
    bakedMeshes.remove(meshId)
    reusableTextures.remove(meshId)
    packBuffers.remove(meshId)
}

private fun Ditto3dPaintController.createLayer(meshId: Long, stack: DittoSceneMaterialStack, edit: LayerEdit.Create): Int? = when (edit) {
    LayerEdit.Paint -> stack.addPaintLayer()
    is LayerEdit.AddGroup -> stack.addGroupLayer(edit.name, edit.passThrough).takeIf { it > 0 }
    is LayerEdit.ImportMaterialX -> stack.importMaterialX(edit.xml).takeIf { it > 0 }
    is LayerEdit.Fill -> with(edit.config) {
        val ht = (height * 0.5f + 0.5f).coerceIn(0f, 1f)
        val id = stack.addFillLayer(baseR, baseG, baseB, metallic, roughness, ht)
        materialPresetName?.let { stack.setFillPbrMaps(id, resolveNativeMaterialMaps(it)) }
        customValues.forEach { (name, value) -> stack.setFillCustomChannel(id, name, value) }
        id
    }
    is LayerEdit.Smart -> applySmart(meshId, edit.preset) { editNativeStack(meshId, stack, it) }
    is LayerEdit.Duplicate -> stack.duplicateLayer(edit.layerId).takeIf { it > 0 }
}

private fun Ditto3dPaintController.configureFill(meshId: Long, stack: DittoSceneMaterialStack, edit: LayerEdit.ConfigureFill) {
    with(edit.config) {
        if (projection != FillProjectionKind.Uv) ensureBakedSync(stack, meshId)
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
        if (edit.changeMaps) stack.setFillPbrMaps(edit.layerId, materialPresetName?.let(::resolveNativeMaterialMaps))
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

private fun Ditto3dPaintController.applyMask(meshId: Long, stack: DittoSceneMaterialStack, edit: LayerEdit.Effect) {
    if (edit.mask !is PaintMask.Noise) ensureBakedSync(stack, meshId)
    when (val mask = edit.mask) {
        is PaintMask.Curvature -> stack.addCurvatureMask(edit.layerId, mask.balance, mask.contrast)
        is PaintMask.Occlusion -> stack.addAoMask(edit.layerId, mask.balance, mask.contrast)
        is PaintMask.Noise -> stack.addNoiseMask(edit.layerId, mask.scale, mask.balance, mask.contrast, mask.seed)
        is PaintMask.Position -> stack.addPositionMask(edit.layerId, mask.axis, mask.minVal, mask.maxVal, mask.invert)
        is PaintMask.Normal -> stack.addWorldNormalMask(edit.layerId, mask.dx, mask.dy, mask.dz, mask.balance, mask.contrast)
    }
}

private fun Ditto3dPaintController.paintDabs(stack: DittoSceneMaterialStack, edit: LayerEdit.Dabs2d) {
    with(edit.brush) {
        val layerId = edit.selected.takeIf { edit.mask } ?: resolvePaintableLayerId(stack)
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
