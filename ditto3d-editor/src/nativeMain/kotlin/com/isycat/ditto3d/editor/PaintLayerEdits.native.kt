@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.kernel.BakeAoOcclusion
import com.isycat.ditto3d.kernel.BakeMatchMode
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_group_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_anchor_ref
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_face_group
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_fill
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_paint_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_face_groups
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_from_highpoly
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_matched_with_cage
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_cancel_paint_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_clear_mask
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_duplicate_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_group_move_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_import_mtlx
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_invert_mask
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_move_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_2d_udim
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_place_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_remove_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_rename_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_reproject_strokes
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_seek_history
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_active_face_group
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_anchor
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_emissive
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_channel_override
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_color_format
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_pbr_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_values
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_height_strength
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_layer_pixels
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_layer_props
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_layer_uv_transform
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_seam_blend
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sync_uv_gutter
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.pin
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

private const val HALF_HEIGHT = 0.5f

internal fun Ditto3dPaintController.editNativeStack(
    sc: CPointer<DmScene>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit,
): Int? {
    val ptr = stack.ptr
    when (edit) {
        is LayerEdit.Create -> return createLayer(sc, set, stack, edit)
        is LayerEdit.ChannelOverride -> dm_mat_stack_set_channel_override(
            ptr,
            edit.layerId.toUInt(),
            edit.channelId.toUInt(),
            if (edit.enabled) 1u else 0u,
            edit.blendMode.toUInt(),
            edit.opacity,
        )
        is LayerEdit.MoveToGroup -> dm_mat_stack_group_move_layer(ptr, edit.layerId.toUInt(), edit.groupId.toUInt())
        is LayerEdit.Place ->
            dm_mat_stack_place_layer(ptr, edit.layerId.toUInt(), edit.targetId.toUInt(), if (edit.above) 1u else 0u)
        is LayerEdit.AnchorMaskRef -> applyAnchorMaskRef(stack, edit)
        is LayerEdit.ColorFormat -> dm_mat_stack_set_color_format(
            ptr,
            edit.colorDepth.toUInt(),
            edit.colorSpace.toUInt(),
            if (edit.hdrUnclamped) 1u else 0u,
        )
        is LayerEdit.ResizeUdim -> applyResizeUdim(sc, set, stack, edit)
        is LayerEdit.SeamBlend -> dm_mat_stack_set_seam_blend(ptr, edit.pixels.toUInt())
        is LayerEdit.HeightStrength -> dm_mat_stack_set_height_strength(ptr, edit.strength)
        is LayerEdit.RefreshFillMaps -> refreshFillMaps(sc, set, stack, edit)
        is LayerEdit.ConfigureFill -> configureFill(sc, set, stack, edit)
        is LayerEdit.ActiveFaceGroup -> dm_mat_stack_set_active_face_group(ptr, if (edit.id != null) 1u else 0u, edit.id ?: 0)
        is LayerEdit.FaceGroupMask -> {
            dm_mat_stack_bake_face_groups(ptr, sc, set.mesh.toULong())
            dm_mat_stack_add_mask_face_group(ptr, edit.layerId.toUInt(), edit.group, edit.featherPx)
        }
        is LayerEdit.Dabs2d -> paintDabs(set, stack, edit)
        is LayerEdit.MaskEffects -> writeMaskEffects(sc, set, stack, edit)
        is LayerEdit.Pixels -> check(setPixels(stack, edit)) { "The channel could not be set" }
        is LayerEdit.Steps -> writeLayerSteps(sc, set, stack, edit)
        is LayerEdit.FillPixels -> setFillPixels(ptr, edit.layerId, edit.maps)
        is LayerEdit.Bake -> applyBake(sc, set, stack, edit)
        is LayerEdit.Filters -> writeLayerFilters(stack, edit)
        is LayerEdit.Name -> setLayerNameOrAnchor(stack, edit)
        is LayerEdit.CustomChannel -> stack.registerCustomChannel(edit.name, storageOf(edit.name))
        is LayerEdit.Props -> with(edit.layer) {
            dm_mat_stack_set_layer_props(ptr, id.toUInt(), if (visible) 1u else 0u, opacity, blendMode.toUInt(), channelMask.toUInt())
        }
        is LayerEdit.Remove -> dm_mat_stack_remove_layer(ptr, edit.layerId.toUInt())
        is LayerEdit.Move -> dm_mat_stack_move_layer(ptr, edit.from.toUInt(), edit.to.toUInt())
        is LayerEdit.FillMask -> dm_mat_stack_add_mask_fill(ptr, edit.layerId.toUInt(), if (edit.white) 1 else 0)
        is LayerEdit.InvertMask -> dm_mat_stack_invert_mask(ptr, edit.layerId.toUInt())
        is LayerEdit.ClearMask -> dm_mat_stack_clear_mask(ptr, edit.layerId.toUInt())
        is LayerEdit.Seek -> seekHistory(sc, set, stack, edit.position)
        LayerEdit.CancelStroke -> cancelStroke(stack)
    }
    return null
}

private fun setPixels(stack: NativeMaterialStackHandle, edit: LayerEdit.Pixels): Boolean = with(edit) {
    pixels.bytes.usePinned { texels ->
        val covered = coverage?.bytes?.pin()
        try {
            dm_mat_stack_set_layer_pixels(
                stack.ptr,
                layerId.toUInt(),
                channel.code.toUInt(),
                channel.name,
                pixels.width.toUInt(),
                pixels.height.toUInt(),
                pixels.components.toUInt(),
                pixels.depth.ordinal.toUInt(),
                texels.addressOf(0),
                if (channel.isSrgb) 1u else 0u,
                (coverage?.depth?.ordinal ?: 0).toUInt(),
                covered?.addressOf(0),
            ) != 0
        } finally {
            covered?.unpin()
        }
    }
}

private fun Ditto3dPaintController.cancelStroke(stack: NativeMaterialStackHandle) {
    strokeOpen = false
    dm_mat_stack_cancel_paint_stroke(stack.ptr)
}

private fun Ditto3dPaintController.seekHistory(sc: CPointer<DmScene>, set: PaintSet, stack: NativeMaterialStackHandle, position: Long) {
    dm_mat_stack_seek_history(stack.ptr, position.toULong())
    stack.refreshDimensions()
    // Going back to other UVs moves the padding around their islands.
    dm_mat_stack_sync_uv_gutter(stack.ptr, sc, set.mesh.toULong())
}

private fun applyAnchorMaskRef(stack: NativeMaterialStackHandle, edit: LayerEdit.AnchorMaskRef) {
    val bytes = edit.anchorName.encodeToByteArray()
    if (bytes.isEmpty()) return
    bytes.usePinned { pin ->
        dm_mat_stack_add_mask_anchor_ref(
            stack.ptr, edit.layerId.toUInt(), pin.addressOf(0).reinterpret(), bytes.size.convert(),
            edit.channelCode.toUInt(), 0f, 1f, if (edit.invert) 1u else 0u, 0u, 1f,
        )
    }
}

private fun Ditto3dPaintController.applyResizeUdim(
    sc: CPointer<DmScene>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.ResizeUdim,
) {
    dm_mat_stack_reproject_strokes(
        stack.ptr,
        sc,
        set.mesh.toULong(),
        edit.tileResolution.toUInt(),
        edit.tileResolution.toUInt(),
        edit.cols.toUInt(),
        edit.rows.toUInt(),
    )
    stack.refreshDimensions()
}

private fun applyBake(sc: CPointer<DmScene>, set: PaintSet, stack: NativeMaterialStackHandle, edit: LayerEdit.Bake) {
    if (!edit.force) {
        stack.bakeMissingMaps(sc, set)
        return
    }
    val usesMatched = edit.highPolyMeshIds.isNotEmpty() ||
        edit.occluderMeshIds.isNotEmpty() ||
        edit.matchMode != BakeMatchMode.ALL ||
        edit.aoOcclusion != BakeAoOcclusion.ALWAYS ||
        edit.cageMeshId != 0L
    if (!usesMatched) {
        dm_mat_stack_bake_from_highpoly(
            stack.ptr,
            sc,
            set.mesh.toULong(),
            edit.highPolyMeshId.toULong(),
            edit.cageExtrusion,
            edit.aoRays.toUInt(),
            edit.seamDilationPx.toUInt(),
            edit.mapMask.toUInt(),
            0u,
        )
        return
    }
    val highIds = when {
        edit.highPolyMeshIds.isNotEmpty() -> edit.highPolyMeshIds.map { it.toULong() }.toULongArray()
        edit.highPolyMeshId != 0L -> ulongArrayOf(edit.highPolyMeshId.toULong())
        else -> ULongArray(0)
    }
    val occIds = edit.occluderMeshIds.map { it.toULong() }.toULongArray()
    highIds.usePinned { highPin ->
        occIds.usePinned { occPin ->
            dm_mat_stack_bake_matched_with_cage(
                stack.ptr,
                sc,
                set.mesh.toULong(),
                if (highIds.isEmpty()) null else highPin.addressOf(0),
                highIds.size.toUInt(),
                if (occIds.isEmpty()) null else occPin.addressOf(0),
                occIds.size.toUInt(),
                edit.cageMeshId.toULong(),
                edit.cageExtrusion,
                edit.aoRays.toUInt(),
                edit.seamDilationPx.toUInt(),
                edit.mapMask.toUInt(),
                0u,
                edit.matchMode.code.toUInt(),
                edit.aoOcclusion.code.toUInt(),
            )
        }
    }
}

private fun Ditto3dPaintController.createLayer(
    sc: CPointer<DmScene>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.Create,
): Int? = when (edit) {
    LayerEdit.Paint -> dm_mat_stack_add_paint_layer(stack.ptr).toInt()
    is LayerEdit.AddGroup -> {
        val bytes = edit.name.encodeToByteArray()
        val id = if (bytes.isEmpty()) {
            dm_mat_stack_add_group_layer(stack.ptr, null, 0u.convert(), if (edit.passThrough) 1u else 0u).toInt()
        } else {
            bytes.usePinned { pin ->
                dm_mat_stack_add_group_layer(
                    stack.ptr,
                    pin.addressOf(0).reinterpret(),
                    bytes.size.convert(),
                    if (edit.passThrough) 1u else 0u,
                ).toInt()
            }
        }
        id.takeIf { it > 0 }
    }
    is LayerEdit.ImportMaterialX -> {
        val bytes = edit.xml.encodeToByteArray()
        if (bytes.isEmpty()) {
            null
        } else {
            bytes.usePinned { pin ->
                dm_mat_stack_import_mtlx(stack.ptr, pin.addressOf(0).reinterpret(), bytes.size.convert()).toInt()
            }.takeIf { it > 0 }
        }
    }
    is LayerEdit.Fill -> with(edit.config) {
        val ht = (height * HALF_HEIGHT + HALF_HEIGHT).coerceIn(0f, 1f)
        val id = dm_mat_stack_add_fill_layer(stack.ptr, baseR, baseG, baseB, 1f, metallic, roughness, ht).toInt()
        materialLink?.let { fillMaterialMaps(sc, it, set, stack) }?.let { setFillMaps(stack, id, it) }
        customValues.forEach { (name, value) ->
            val v = value.coerceIn(0f, 1f)
            dm_mat_stack_set_fill_custom_channel(stack.ptr, id.toUInt(), name, v, v, v, 1f)
        }
        id
    }
    is LayerEdit.Smart -> applySmart(set, edit) { editNativeStack(sc, set, stack, it) }
    is LayerEdit.Duplicate -> dm_mat_stack_duplicate_layer(stack.ptr, edit.layerId.toUInt()).toInt().takeIf { it > 0 }
}

private fun Ditto3dPaintController.configureFill(
    sc: CPointer<DmScene>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.ConfigureFill,
) {
    with(edit.config) {
        if (projection != FillProjectionKind.Uv) stack.bakeMissingMaps(sc, set)
        dm_mat_stack_set_layer_uv_transform(
            stack.ptr,
            edit.layerId.toUInt(),
            projection.code.toUInt(),
            tiling,
            offsetU,
            offsetV,
            edit.angleRad,
            triplanarHardness,
            tileEdgeBlend,
        )
        if (edit.changeMaps) {
            val link = materialLink
            val maps = link?.let { fillMaterialMaps(sc, it, set, stack) }
            if (link == null || maps != null) setFillMaps(stack, edit.layerId, maps)
        }
        dm_mat_stack_set_fill_values(
            stack.ptr,
            edit.layerId.toUInt(),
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
        )
        customValues.forEach { (name, value) ->
            val v = value.coerceIn(0f, 1f)
            dm_mat_stack_set_fill_custom_channel(stack.ptr, edit.layerId.toUInt(), name, v, v, v, 1f)
        }
    }
}

private fun Ditto3dPaintController.refreshFillMaps(
    sc: CPointer<DmScene>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.RefreshFillMaps,
) {
    edit.links.forEach { (id, link) -> fillMaterialMaps(sc, link, set, stack)?.let { setFillMaps(stack, id, it) } }
    if (edit.maskMaterials.isEmpty()) return
    readMaterialLayers(stack).forEachMaskMaterial { layer, effect, link ->
        if (link.id in edit.maskMaterials) fillMaterialMaps(sc, link, set, stack)?.let { setMaskMaps(stack, layer, effect, it.pixels()) }
    }
}

private fun setFillMaps(stack: NativeMaterialStackHandle, layerId: Int, maps: NativeMaterialMaps?) {
    if (maps == null) {
        dm_mat_stack_set_fill_pbr_maps(stack.ptr, layerId.toUInt(), 0u, 0u, null, null, null)
    } else {
        maps.baseArgb.usePinned { bp ->
            maps.aormArgb.usePinned { ap ->
                maps.emissiveArgb.usePinned { ep ->
                    dm_mat_stack_set_fill_pbr_maps(
                        stack.ptr,
                        layerId.toUInt(),
                        maps.width.toUInt(),
                        maps.height.toUInt(),
                        bp.addressOf(0),
                        ap.addressOf(0),
                        ep.addressOf(0),
                    )
                }
            }
        }
    }
}

private fun setLayerNameOrAnchor(stack: NativeMaterialStackHandle, edit: LayerEdit.Name) {
    val bytes = edit.text.encodeToByteArray()
    if (bytes.isEmpty()) return
    bytes.usePinned { pin ->
        val p = pin.addressOf(0).reinterpret<kotlinx.cinterop.UByteVar>()
        val len = bytes.size.convert<platform.posix.size_t>()
        if (edit.anchor) {
            dm_mat_stack_set_anchor(stack.ptr, edit.layerId.toUInt(), p, len)
        } else {
            dm_mat_stack_rename_layer(stack.ptr, edit.layerId.toUInt(), p, len)
        }
    }
}

private fun Ditto3dPaintController.paintDabs(set: PaintSet, stack: NativeMaterialStackHandle, edit: LayerEdit.Dabs2d) {
    with(edit.brush) {
        val layerId = strokeLayer(set, stack, edit.mask, edit.selected)
        dm_mat_stack_set_brush_emissive(stack.ptr, emissiveR * edit.emissive, emissiveG * edit.emissive, emissiveB * edit.emissive)
        val maskVal = if (maskPaintWhite) 1f else 0f
        for ((u, v) in edit.points) {
            dm_mat_stack_paint_2d_udim(
                stack.ptr,
                layerId.toUInt(),
                u,
                v,
                channelMask.toUInt(),
                baseR,
                baseG,
                baseB,
                metallic,
                roughness,
                edit.height,
                edit.radius,
                edit.strength,
                edit.falloff.code.toUInt(),
                if (edit.eraser) 1u else 0u,
                if (edit.mask) 1u else 0u,
                maskVal,
            )
        }
    }
}
