@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.LayerFilter
import com.isycat.ditto3d.core.LayerFilterBytes
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectBytes
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_filters
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_mask_effects
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_mask_map_detail
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_layer_filters
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_mask_effects
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_mask_maps
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

internal fun readMaskEffects(stack: NativeMaterialStackHandle, layerId: UInt): List<MaskEffect> {
    val count = dm_mat_stack_mask_effects(stack.ptr, layerId, null, 0u)
    if (count <= 0) return emptyList()
    val bytes = ByteArray(count * MaskEffectBytes.SIZE)
    bytes.usePinned { dm_mat_stack_mask_effects(stack.ptr, layerId, it.addressOf(0).reinterpret(), count.toUInt()) }
    return MaskEffectBytes.decode(bytes)
}

internal fun Ditto3dPaintController.writeMaskEffects(
    sc: CPointer<DmScene>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    edit: LayerEdit.MaskEffects,
) {
    if (edit.usesBakedMaps) stack.bakeMissingMaps(sc, set)
    val layerId = edit.layerId.toUInt()
    if (edit.effects.isEmpty()) {
        dm_mat_stack_set_mask_effects(stack.ptr, layerId, null, 0u)
        return
    }
    MaskEffectBytes.encode(edit.effects).usePinned {
        dm_mat_stack_set_mask_effects(stack.ptr, layerId, it.addressOf(0).reinterpret(), edit.effects.size.toUInt())
    }
    edit.giveMissingMaps(
        edge = { dm_mat_stack_mask_map_detail(stack.ptr, layerId, it.toUInt()).toInt() },
        setMaterial = { effect, link ->
            fillMaterialMaps(sc, link, set, stack)?.let { setMaskMaps(stack, edit.layerId, effect, it.pixels()) }
        },
        setPicture = { effect, pixels -> setMaskMaps(stack, edit.layerId, effect, pixels) },
    )
}

internal fun NativeMaterialMaps.pixels() = FillMapPixels(width, height, baseArgb, aormArgb, emissiveArgb)

/** Gives the picture or material at place [effect] among a layer's mask effects its texels. */
internal fun setMaskMaps(stack: NativeMaterialStackHandle, layerId: Int, effect: Int, maps: FillMapPixels) {
    maps.baseArgb.usePinned { base ->
        maps.aormArgb.usePinned { aorm ->
            maps.emissiveArgb.usePinned { emissive ->
                dm_mat_stack_set_mask_maps(
                    stack.ptr,
                    layerId.toUInt(),
                    effect.toUInt(),
                    maps.width.toUInt(),
                    maps.height.toUInt(),
                    base.addressOf(0),
                    aorm.addressOf(0),
                    emissive.addressOf(0),
                )
            }
        }
    }
}

internal fun readLayerFilters(stack: NativeMaterialStackHandle, layerId: UInt): List<LayerFilter> {
    val count = dm_mat_stack_layer_filters(stack.ptr, layerId, null, 0u)
    if (count <= 0) return emptyList()
    val bytes = ByteArray(count * LayerFilterBytes.SIZE)
    bytes.usePinned { dm_mat_stack_layer_filters(stack.ptr, layerId, it.addressOf(0).reinterpret(), count.toUInt()) }
    return LayerFilterBytes.decode(bytes)
}

internal fun writeLayerFilters(stack: NativeMaterialStackHandle, edit: LayerEdit.Filters) {
    val layerId = edit.layerId.toUInt()
    if (edit.filters.isEmpty()) {
        dm_mat_stack_set_layer_filters(stack.ptr, layerId, null, 0u)
        return
    }
    LayerFilterBytes.encode(edit.filters).usePinned {
        dm_mat_stack_set_layer_filters(stack.ptr, layerId, it.addressOf(0).reinterpret(), edit.filters.size.toUInt())
    }
}
