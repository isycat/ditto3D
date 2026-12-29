@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmMaterialStack
import cnames.structs.DmScene
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.kernel.RemeshOutcome
import com.isycat.ditto3d.kernel.RemeshReport
import com.isycat.ditto3d.kernel.cinterop.DmDynaMeshReport
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_clone
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_join_slot_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_material_slot
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_slot_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sync_uv_gutter
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pin
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set

internal fun Ditto3dPaintController.remeshSync(
    sets: List<PaintSet>,
    remesh: (CPointer<CPointerVar<DmMaterialStack>>?, UInt, CPointer<DmDynaMeshReport>) -> Unit,
): PaintedRemesh {
    val moved = sets.mapNotNull { set -> stacks[set]?.let { set to it } }.toMap()
    val result = memScoped {
        val report = alloc<DmDynaMeshReport>()
        remesh(pointers(moved.values), moved.size.toUInt(), report.ptr)
        RemeshReport(report.status.toInt(), report.edge_length_that_fits)
    }
    if (result.outcome != RemeshOutcome.Done) return PaintedRemesh(result, emptyMap())
    pushedBrushStamps -= moved.keys
    pushedBrushAlphas -= moved.keys
    openPbrInactiveSets -= moved.keys
    return PaintedRemesh(result, moved.filterKeys(doc::shows).mapValues { (set, stack) -> packStackTextures(set, stack) })
}

/** The stacks of [sets] with all of their changes in their textures. */
internal fun Ditto3dPaintController.evaluatedStacks(sets: List<PaintSet>): List<NativeMaterialStackHandle> =
    sets.mapNotNull { stacks[it] }.onEach { dm_mat_stack_evaluate_dirty(it.ptr) }

/** The stacks as the kernel takes several of them. */
internal fun MemScope.pointers(stacks: Collection<NativeMaterialStackHandle>): CPointer<CPointerVar<DmMaterialStack>>? {
    if (stacks.isEmpty()) return null
    val pointers = allocArray<CPointerVar<DmMaterialStack>>(stacks.size)
    stacks.forEachIndexed { index, stack -> pointers[index] = stack.ptr }
    return pointers
}

/**
 * Makes the layers belong to the faces of the material [slot], or to the whole mesh. All that is done with them on a mesh then
 * leaves the other faces alone, also where materials share UVs.
 */
internal fun NativeMaterialStackHandle.belongTo(slot: Int?) {
    check(dm_mat_stack_set_material_slot(ptr, slot ?: WHOLE_MESH) != 0)
}

private const val WHOLE_MESH = -1

internal fun Ditto3dPaintController.copyLayersSync(scene: CPointer<DmScene>, from: PaintSet, to: PaintSet): Boolean {
    val source = stacks[from] ?: return false
    val copy = dm_mat_stack_clone(source.ptr) ?: return false
    stacks.remove(to)?.close()
    doc.platform.viewport.evictPaintTextures(reusableTextures.remove(to))
    livePreviews.remove(to)
    pushedBrushStamps.remove(to)
    pushedBrushAlphas.remove(to)
    openPbrInactiveSets.remove(to)
    registeredCustomChannels.keys.removeAll { it.first == to }
    registeredCustomChannels += registeredCustomChannels.filterKeys { it.first == from }.mapKeys { to to it.key.second }
    val stack = NativeMaterialStackHandle(copy, source.width, source.height, source.udimCols, source.udimRows)
    stack.belongTo(to.slot)
    stacks[to] = stack
    dm_mat_stack_sync_uv_gutter(copy, scene, to.mesh.toULong())
    return true
}

/** Gives the layer that shows a model's own textures their normal map, on the materials that the layers are for. */
internal fun setImportedNormals(
    scene: CPointer<DmScene>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    layerId: Int,
    maps: FillMapPixels,
) {
    val slots = set.slot?.let { it..it } ?: 0..NativeSceneActor.readMaterialNames(scene, set.mesh).lastIndex.coerceAtLeast(0)
    memScoped {
        val base = maps.baseArgb.pin().also { pinned -> defer { pinned.unpin() } }.addressOf(0)
        val aorm = maps.aormArgb.pin().also { pinned -> defer { pinned.unpin() } }.addressOf(0)
        val emissive = maps.emissiveArgb.pin().also { pinned -> defer { pinned.unpin() } }.addressOf(0)
        val normals = maps.normalArgb?.pin()?.also { pinned -> defer { pinned.unpin() } }?.addressOf(0)
        for (slot in slots) {
            dm_mat_stack_set_slot_maps(
                stack.ptr,
                layerId.toUInt(),
                slot.toUInt(),
                maps.width.toUInt(),
                maps.height.toUInt(),
                base,
                aorm,
                emissive,
                normals,
            )
        }
    }
    dm_mat_stack_join_slot_maps(stack.ptr, scene, set.mesh.toULong())
}
