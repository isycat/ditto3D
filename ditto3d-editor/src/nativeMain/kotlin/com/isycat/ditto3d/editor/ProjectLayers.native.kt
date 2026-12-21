@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_deserialize
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_serialize
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_name
import com.isycat.ditto3d.kernel.cinterop.dm_scene_export_d3d
import com.isycat.ditto3d.kernel.cinterop.dm_scene_mesh_count
import com.isycat.ditto3d.kernel.cinterop.dm_scene_mesh_ids
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.size_tVar

internal suspend fun Ditto3dPaintController.exportPaintedScene(): ByteArray = doc.actor.runOnKernel { sc ->
    for ((id, name) in projectNames()) {
        val utf8 = name.encodeToByteArray()
        if (utf8.isNotEmpty()) {
            val ok = utf8.usePinned { pin ->
                dm_mesh_set_name(sc, id.toULong(), pin.addressOf(0).reinterpret(), utf8.size.convert()) != 0
            }
            check(ok)
        }
    }
    val sceneBytes = memScoped {
        val len = alloc<size_tVar>()
        val ptr = dm_scene_export_d3d(sc, doc.rig, len.ptr)
        NativeSceneActor.copyAndFreeBytes(ptr, len.value.toLong())
    }
    if (stacks.isEmpty() && !hasProjectExtras()) return@runOnKernel sceneBytes
    val meshIds = memScoped {
        val count = dm_scene_mesh_count(sc).toInt().coerceAtLeast(0)
        if (count == 0) {
            emptyList()
        } else {
            val out = allocArray<ULongVar>(count)
            val actual = dm_scene_mesh_ids(sc, out, count.toUInt()).toInt().coerceIn(0, count)
            List(actual) { i -> out[i].toLong() }
        }
    }
    val serialized = stacks.mapValues { (_, handle) ->
        memScoped {
            val len = alloc<size_tVar>()
            val ptr = dm_mat_stack_serialize(handle.ptr, len.ptr)
            NativeSceneActor.copyAndFreeBytes(ptr, len.value.toLong())
        }
    }
    appendProjectPaint(sceneBytes, serialized, meshIds)
}

internal actual suspend fun Ditto3dPaintController.restoreStack(mesh: Long, bytes: ByteArray) {
    doc.actor.runOnKernel { sc ->
        check(mesh !in stacks)
        val ptr = bytes.usePinned { pin ->
            requireNotNull(dm_mat_stack_deserialize(sc, mesh.toULong(), pin.addressOf(0).reinterpret(), bytes.size.convert()))
        }
        val (cols, rows) = Ditto3dPaintController.detectUdimGridSync(sc, mesh)
        val handle = NativeMaterialStackHandle(ptr, 0, 0, cols, rows)
        handle.refreshDimensions()
        stacks[mesh] = handle
        pushedBrushStamps.remove(mesh)
    }
}
