@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmPaintSnapshot
import cnames.structs.DmScene
import cnames.structs.DmSkeleton
import com.isycat.ditto3d.core.NativeCopy
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.kernel.cinterop.dm_bytes_free
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_deserialize
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_snapshot
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sync_uv_gutter
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_name
import com.isycat.ditto3d.kernel.cinterop.dm_paint_snapshot_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_paint_snapshot_serialize
import com.isycat.ditto3d.kernel.cinterop.dm_scene_export_project
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import platform.posix.size_tVar

/** Bytes that the kernel wrote and that stay in its memory until they are in the file. */
private class KernelPiece(private val ptr: CPointer<UByteVar>, override val size: Long) : ProjectPiece {
    override fun copyInto(target: ByteArray, targetOffset: Int, from: Long, count: Int) {
        if (count > 0) target.usePinned { memcpy(it.addressOf(targetOffset), ptr + from, count.convert()) }
    }

    override fun free() = dm_bytes_free(ptr, size.convert())
}

private fun kernelPiece(write: (CPointer<size_tVar>) -> CPointer<UByteVar>?): KernelPiece = memScoped {
    val length = alloc<size_tVar>()
    val ptr = write(length.ptr) ?: error(NativeSceneActor.readLastError().ifEmpty { "Not enough memory to save the project" })
    KernelPiece(ptr, length.value.toLong())
}

/** Shares its texels with the layers, and is packed on the thread that asks, beside the brush. */
private class PaintSnapshot(private val ptr: CPointer<DmPaintSnapshot>) : TakenPaint {
    override fun pack(): ProjectPiece = kernelPiece { dm_paint_snapshot_serialize(ptr, it) }
    override fun free() = dm_paint_snapshot_destroy(ptr)
}

internal suspend fun Ditto3dPaintController.exportKernelProject(contents: ProjectContents): KernelProject = doc.actor.runOnKernel { sc ->
    for ((id, name) in contents.names) nameMesh(sc, id, name)
    val scene = exportScene(sc, contents.meshes, contents.skeletons.map { doc.platform.rigsByObjectId.getValue(it) })
    val paint = LinkedHashMap<PaintSet, TakenPaint>()
    try {
        for (set in contents.painted) {
            val stack = stacks.getValue(set)
            paint[set] = PaintSnapshot(checkNotNull(dm_mat_stack_snapshot(stack.ptr)) { NativeSceneActor.readLastError() })
        }
    } catch (failure: IllegalStateException) {
        paint.values.forEach { it.free() }
        scene.free()
        throw failure
    }
    KernelProject(scene, paint)
}

private fun nameMesh(sc: CPointer<DmScene>, id: Long, name: String) {
    val utf8 = name.encodeToByteArray()
    if (utf8.isEmpty()) return
    check(utf8.usePinned { dm_mesh_set_name(sc, id.toULong(), it.addressOf(0).reinterpret(), utf8.size.convert()) } != 0)
}

private fun exportScene(sc: CPointer<DmScene>, meshes: List<Long>, rigs: List<CPointer<DmSkeleton>>): ProjectPiece = memScoped {
    val ids = allocArray<ULongVar>(meshes.size.coerceAtLeast(1))
    meshes.forEachIndexed { index, id -> ids[index] = id.toULong() }
    val skeletons = allocArray<CPointerVar<DmSkeleton>>(rigs.size.coerceAtLeast(1))
    rigs.forEachIndexed { index, rig -> skeletons[index] = rig }
    kernelPiece { dm_scene_export_project(sc, ids, meshes.size.toUInt(), skeletons, rigs.size.toUInt(), it) }
}

/** Where the archive of a stack has its tile grid. */
private const val ARCHIVE_GRID_INTS = 4

internal actual suspend fun Ditto3dPaintController.restoreStack(set: PaintSet, source: ProjectSource, offset: Long, length: Long) {
    val copy = NativeCopy.read(source, offset, length)
    try {
        doc.actor.runOnKernel { sc ->
            check(set !in stacks)
            val ptr = checkNotNull(dm_mat_stack_deserialize(sc, set.mesh.toULong(), copy.ptr, length.convert())) {
                NativeSceneActor.readLastError().ifEmpty { "The paint of the project cannot be read" }
            }
            val header = copy.ptr.reinterpret<UIntVar>()
            val handle = NativeMaterialStackHandle(ptr, 0, 0, header[ARCHIVE_GRID_INTS].toInt(), header[ARCHIVE_GRID_INTS + 1].toInt())
            handle.refreshDimensions()
            handle.belongTo(set.slot)
            // The seams of the whole mesh are known so far, and other materials can share its edges.
            dm_mat_stack_sync_uv_gutter(ptr, sc, set.mesh.toULong())
            stacks[set] = handle
            pushedBrushStamps.remove(set)
        }
    } finally {
        copy.free()
    }
}
