package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

/**
 * Makes the layers belong to the faces of the material [slot], or to the whole mesh. All that is done with them on a mesh then
 * leaves the other faces alone, also where materials share UVs.
 */
fun DittoSceneMaterialStack.belongTo(slot: Int?) {
    check(scene.native.ops.dmMatStackSetMaterialSlot.invokeExact(stackPtr, slot ?: WHOLE_MESH) as Int != 0)
}

private const val WHOLE_MESH = -1

/** The stacks as the kernel takes several of them. */
internal fun List<DittoSceneMaterialStack>.pointers(arena: Arena): MemorySegment {
    if (isEmpty()) return MemorySegment.NULL
    val pointers = arena.allocate(ValueLayout.ADDRESS, size.toLong())
    forEachIndexed { index, stack -> pointers.setAtIndex(ValueLayout.ADDRESS, index.toLong(), stack.stackPtr) }
    return pointers
}

/** Notes what a fill layer shows on the faces of a material slot, until [joinSlotMaps] or a remesh makes one set of maps of them. */
fun DittoSceneMaterialStack.setSlotMaps(layerId: Int, slot: Int, maps: NativePbrMapBuffers, normalArgb: MemorySegment?): Boolean = (
    scene.native.ops.dmMatStackSetSlotMaps.invokeExact(
        stackPtr,
        layerId,
        slot,
        maps.width,
        maps.height,
        maps.baseArgb,
        maps.aormArgb,
        maps.emissiveArgb,
        normalArgb ?: MemorySegment.NULL,
    ) as Int
    ) != 0

/** Whether every material now shows its own maps. Not when several lie on the same texels, which only a remesh can part. */
fun DittoSceneMaterialStack.joinSlotMaps(meshId: Long): Boolean =
    (scene.native.ops.dmMatStackJoinSlotMaps.invokeExact(stackPtr, scene.scenePtr, meshId) as Int) != 0
