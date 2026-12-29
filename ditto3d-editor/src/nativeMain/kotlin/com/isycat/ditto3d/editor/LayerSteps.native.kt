@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_steps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_layer_steps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_stage_step_picture
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.size_tVar

/** How a layer or its mask was painted, in the kernel's bytes. Empty where that is not known. */
internal fun readLayerSteps(stack: NativeMaterialStackHandle, layerId: Int, ofMask: Boolean): ByteArray = memScoped {
    val length = alloc<size_tVar>()
    val bytes = dm_mat_stack_layer_steps(stack.ptr, layerId.toUInt(), if (ofMask) 1u else 0u, length.ptr)
    if (bytes == null) ByteArray(0) else NativeSceneActor.copyAndFreeBytes(bytes, length.value.toLong())
}

internal fun writeLayerSteps(scene: CPointer<DmScene>, set: PaintSet, stack: NativeMaterialStackHandle, edit: LayerEdit.Steps) {
    val steps = edit.encode(readLayerSteps(stack, edit.layerId, edit.ofMask))
    for (picture in steps.pictures) {
        with(edit.pixelsOf(picture)) {
            bytes.usePinned {
                val srgb = if (picture.srgb) 1u else 0u
                dm_mat_stack_stage_step_picture(
                    stack.ptr,
                    width.toUInt(),
                    height.toUInt(),
                    components.toUInt(),
                    depth.ordinal.toUInt(),
                    srgb,
                    it.addressOf(0),
                )
            }
        }
    }
    val done = steps.bytes.usePinned {
        dm_mat_stack_set_layer_steps(
            stack.ptr,
            scene,
            set.mesh.toULong(),
            edit.layerId.toUInt(),
            if (edit.ofMask) 1u else 0u,
            it.addressOf(0).reinterpret(),
            steps.bytes.size.convert(),
        )
    }
    check(done != 0) { "The strokes could not be set" }
}
