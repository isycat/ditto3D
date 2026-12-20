@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_group_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_layer_filter
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_anchor_ref
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_ao
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_curvature
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_face_group
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_fill
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_noise
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_position
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_world_normal
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_paint_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_from_highpoly
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_mesh_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_clear_layer_filters
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_clear_mask
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_duplicate_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_group_move_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_import_mtlx
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_invert_mask
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_move_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_2d_udim
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_redo
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_register_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_remove_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_rename_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_reproject_strokes
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_active_face_group
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_anchor
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_emissive
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_channel_override
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_color_format
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_pbr_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_values
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_layer_props
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_layer_uv_transform
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_seam_blend
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_undo
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

private const val DEFAULT_GRUNGE_AMOUNT = 0.25f
private const val DEFAULT_GRUNGE_SCALE = 8.0f
private const val DEFAULT_MASK_SEED = 42u
private const val HALF_HEIGHT = 0.5f

internal fun Ditto3dPaintController.editNativeStack(
    sc: CPointer<DmScene>,
    meshId: Long,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit,
): Int? {
    val ptr = stack.ptr
    when (edit) {
        is LayerEdit.Create -> return createLayer(sc, meshId, stack, edit)
        is LayerEdit.ChannelOverride -> dm_mat_stack_set_channel_override(
            ptr,
            edit.layerId.toUInt(),
            edit.channelId.toUInt(),
            if (edit.enabled) 1u else 0u,
            edit.blendMode.toUInt(),
            edit.opacity,
        )
        is LayerEdit.MoveToGroup -> dm_mat_stack_group_move_layer(ptr, edit.layerId.toUInt(), edit.groupId.toUInt())
        is LayerEdit.AnchorMaskRef -> applyAnchorMaskRef(stack, edit)
        is LayerEdit.ColorFormat -> dm_mat_stack_set_color_format(
            ptr,
            edit.colorDepth.toUInt(),
            edit.colorSpace.toUInt(),
            if (edit.hdrUnclamped) 1u else 0u,
        )
        is LayerEdit.ResizeUdim -> applyResizeUdim(sc, meshId, stack, edit)
        is LayerEdit.SeamBlend -> dm_mat_stack_set_seam_blend(ptr, edit.pixels.toUInt())
        is LayerEdit.ConfigureFill -> configureFill(sc, meshId, stack, edit)
        is LayerEdit.ActiveFaceGroup -> dm_mat_stack_set_active_face_group(ptr, if (edit.id != null) 1u else 0u, edit.id ?: 0)
        is LayerEdit.FaceGroupMask -> {
            dm_mat_stack_bake_mesh_maps(
                ptr,
                sc,
                meshId.toULong(),
                Ditto3dPaintController.BAKE_AO_RAYS,
                Ditto3dPaintController.BAKE_SEAM_DILATION,
            )
            dm_mat_stack_add_mask_face_group(ptr, edit.layerId.toUInt(), edit.group, edit.featherPx)
        }
        is LayerEdit.Dabs2d -> paintDabs(stack, edit)
        is LayerEdit.Effect -> applyMask(sc, meshId, stack, edit)
        is LayerEdit.Bake -> applyBake(sc, meshId, stack, edit)
        is LayerEdit.Filter -> if (edit.kind < 0) {
            dm_mat_stack_clear_layer_filters(ptr, edit.layerId.toUInt())
        } else {
            dm_mat_stack_add_layer_filter(ptr, edit.layerId.toUInt(), edit.kind.toUInt(), edit.a, edit.b, edit.c)
        }
        is LayerEdit.Name -> setLayerNameOrAnchor(stack, edit)
        is LayerEdit.CustomChannel -> dm_mat_stack_register_custom_channel(ptr, edit.name, 0f, 0f, 0f, 1f, 0u, 0u, 0u)
        is LayerEdit.Props -> with(edit.layer) {
            dm_mat_stack_set_layer_props(ptr, id.toUInt(), if (visible) 1u else 0u, opacity, blendMode.toUInt(), channelMask.toUInt())
        }
        is LayerEdit.Remove -> dm_mat_stack_remove_layer(ptr, edit.layerId.toUInt())
        is LayerEdit.Move -> dm_mat_stack_move_layer(ptr, edit.from.toUInt(), edit.to.toUInt())
        is LayerEdit.FillMask -> dm_mat_stack_add_mask_fill(ptr, edit.layerId.toUInt(), if (edit.white) 1 else 0)
        is LayerEdit.InvertMask -> dm_mat_stack_invert_mask(ptr, edit.layerId.toUInt())
        is LayerEdit.ClearMask -> dm_mat_stack_clear_mask(ptr, edit.layerId.toUInt())
        LayerEdit.Undo -> applyUndoRedo(sc, meshId, stack, undo = true)
        LayerEdit.Redo -> applyUndoRedo(sc, meshId, stack, undo = false)
    }
    return null
}

private fun Ditto3dPaintController.applyUndoRedo(sc: CPointer<DmScene>, meshId: Long, stack: NativeMaterialStackHandle, undo: Boolean) {
    if (undo) dm_mat_stack_undo(stack.ptr) else dm_mat_stack_redo(stack.ptr)
    val prevW = stack.width
    val prevH = stack.height
    stack.refreshDimensions()
    if (stack.width != prevW || stack.height != prevH) {
        val (cols, rows) = Ditto3dPaintController.detectUdimGridSync(sc, meshId)
        stack.udimCols = if (cols > 0 && stack.width % cols == 0) {
            cols
        } else {
            (stack.width / stack.height.coerceAtLeast(1)).coerceAtLeast(1)
        }
        stack.udimRows = if (rows > 0 && stack.height % rows == 0) rows else 1
        bakedMeshes.remove(meshId)
        reusableTextures.remove(meshId)
    }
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
    meshId: Long,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.ResizeUdim,
) {
    dm_mat_stack_reproject_strokes(
        stack.ptr,
        sc,
        meshId.toULong(),
        edit.tileResolution.toUInt(),
        edit.tileResolution.toUInt(),
        edit.cols.toUInt(),
        edit.rows.toUInt(),
    )
    stack.udimCols = edit.cols
    stack.udimRows = edit.rows
    stack.refreshDimensions()
    bakedMeshes.remove(meshId)
    reusableTextures.remove(meshId)
}

private fun Ditto3dPaintController.applyBake(sc: CPointer<DmScene>, meshId: Long, stack: NativeMaterialStackHandle, edit: LayerEdit.Bake) {
    if (edit.force) bakedMeshes.remove(meshId)
    if (edit.force || meshId !in bakedMeshes) {
        dm_mat_stack_bake_from_highpoly(
            stack.ptr,
            sc,
            meshId.toULong(),
            edit.highPolyMeshId.toULong(),
            edit.cageExtrusion,
            edit.aoRays.toUInt(),
            edit.seamDilationPx.toUInt(),
            edit.mapMask.toUInt(),
            if (edit.flipGreen) 1u else 0u,
        )
        bakedMeshes.add(meshId)
    }
}

private fun Ditto3dPaintController.createLayer(
    sc: CPointer<DmScene>,
    meshId: Long,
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
        materialPresetName?.let { setFillMaps(stack, id, resolveMaterialMaps(it)) }
        customValues.forEach { (name, value) ->
            val v = value.coerceIn(0f, 1f)
            dm_mat_stack_set_fill_custom_channel(stack.ptr, id.toUInt(), name, v, v, v, 1f)
        }
        id
    }
    is LayerEdit.Smart -> applySmart(meshId, edit.preset) { editNativeStack(sc, meshId, stack, it) }
    is LayerEdit.Duplicate -> dm_mat_stack_duplicate_layer(stack.ptr, edit.layerId.toUInt()).toInt().takeIf { it > 0 }
}

private fun Ditto3dPaintController.configureFill(
    sc: CPointer<DmScene>,
    meshId: Long,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.ConfigureFill,
) {
    with(edit.config) {
        if (projection != FillProjectionKind.Uv) ensureBakedSync(sc, stack, meshId)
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
            setFillMaps(stack, edit.layerId, materialPresetName?.let(::resolveMaterialMaps))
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

private fun Ditto3dPaintController.applyMask(
    sc: CPointer<DmScene>,
    meshId: Long,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.Effect,
) {
    if (edit.mask !is PaintMask.Noise) ensureBakedSync(sc, stack, meshId)
    val ptr = stack.ptr
    val lid = edit.layerId.toUInt()
    when (val mask = edit.mask) {
        is PaintMask.Curvature -> dm_mat_stack_add_mask_curvature(
            ptr,
            lid,
            mask.balance,
            mask.contrast,
            0u,
            DEFAULT_GRUNGE_AMOUNT,
            DEFAULT_GRUNGE_SCALE,
            DEFAULT_MASK_SEED,
            0u,
            1f,
        )
        is PaintMask.Occlusion -> dm_mat_stack_add_mask_ao(
            ptr,
            lid,
            mask.balance,
            mask.contrast,
            0u,
            DEFAULT_GRUNGE_AMOUNT,
            DEFAULT_GRUNGE_SCALE,
            DEFAULT_MASK_SEED,
            0u,
            1f,
        )
        is PaintMask.Noise -> dm_mat_stack_add_mask_noise(ptr, lid, mask.scale, mask.balance, mask.contrast, mask.seed.toUInt())
        is PaintMask.Position -> dm_mat_stack_add_mask_position(
            ptr,
            lid,
            mask.axis.toUInt(),
            mask.minVal,
            mask.maxVal,
            if (mask.invert) 1u else 0u,
        )
        is PaintMask.Normal -> dm_mat_stack_add_mask_world_normal(ptr, lid, mask.dx, mask.dy, mask.dz, mask.balance, mask.contrast)
    }
}

private fun Ditto3dPaintController.paintDabs(stack: NativeMaterialStackHandle, edit: LayerEdit.Dabs2d) {
    with(edit.brush) {
        val layerId = edit.selected.takeIf { edit.mask } ?: resolvePaintableLayerId(stack)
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
