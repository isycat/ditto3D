@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.cinterop.dm_multires_active_level
import com.isycat.ditto3d.kernel.cinterop.dm_multires_add_level
import com.isycat.ditto3d.kernel.cinterop.dm_multires_apply_base
import com.isycat.ditto3d.kernel.cinterop.dm_multires_conform_base
import com.isycat.ditto3d.kernel.cinterop.dm_multires_level_count
import com.isycat.ditto3d.kernel.cinterop.dm_multires_rebuild_subdivisions
import com.isycat.ditto3d.kernel.cinterop.dm_multires_switch_level
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mesh_filter
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_add_from_current
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_bake_mix
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_capture_basis
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_count
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_evaluate
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_get_info
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_remove
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_reset_to_basis
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_set_muted
import com.isycat.ditto3d.kernel.cinterop.dm_shapekey_set_weight
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value

private const val NATIVE_SHAPEKEY_NAME_CAP = 256

internal class NativeMultiresOperations(private val actor: NativeSceneActor) : SceneMultiresOperations {
    override suspend fun info(meshId: Long): MultiresInfo = actor.runOnKernel { sc ->
        val id = meshId.toULong()
        MultiresInfo(
            levelCount = dm_multires_level_count(sc, id).toInt(),
            activeLevel = dm_multires_active_level(sc, id).toInt(),
        )
    }

    override suspend fun addLevel(meshId: Long): Int = actor.runOnKernel { dm_multires_add_level(it, meshId.toULong()).toInt() }

    override suspend fun switchLevel(meshId: Long, targetLevel: Int): Boolean =
        actor.runOnKernel { dm_multires_switch_level(it, meshId.toULong(), targetLevel.toUInt()) != 0 }

    override suspend fun conformBase(meshId: Long): Boolean = actor.runOnKernel { dm_multires_conform_base(it, meshId.toULong()) != 0 }

    override suspend fun applyBase(meshId: Long): Boolean = actor.runOnKernel { dm_multires_apply_base(it, meshId.toULong()) != 0 }

    override suspend fun rebuildSubdivisions(meshId: Long, maxLevels: Int): Int =
        actor.runOnKernel { dm_multires_rebuild_subdivisions(it, meshId.toULong(), maxLevels.toUInt()).toInt() }

    override suspend fun applyMeshFilter(meshId: Long, filterKind: Int, strength: Float, iterations: Int): Int = actor.runOnKernel {
        dm_sculpt_mesh_filter(it, meshId.toULong(), filterKind.toUInt(), strength, iterations.toUInt()).toInt()
    }
}

internal class NativeShapeKeyOperations(private val actor: NativeSceneActor) : SceneShapeKeyOperations {
    override suspend fun list(meshId: Long): List<ShapeKeyInfo> = actor.runOnKernel { sc ->
        val id = meshId.toULong()
        val count = dm_shapekey_count(sc, id).toInt()
        if (count <= 0) return@runOnKernel emptyList()
        memScoped {
            val outW = alloc<FloatVar>()
            val outM = alloc<UIntVar>()
            val nameBuf = allocArray<UByteVar>(NATIVE_SHAPEKEY_NAME_CAP)
            buildList(count) {
                for (idx in 0 until count) {
                    val len = dm_shapekey_get_info(
                        sc,
                        id,
                        idx.toUInt(),
                        outW.ptr,
                        outM.ptr,
                        nameBuf,
                        NATIVE_SHAPEKEY_NAME_CAP.convert(),
                    )
                    if (len < 0) continue
                    val bytes = ByteArray(len) { i -> nameBuf[i].toByte() }
                    add(ShapeKeyInfo(idx, bytes.decodeToString(), outW.value, outM.value != 0u))
                }
            }
        }
    }

    override suspend fun captureBasis(meshId: Long): Boolean = actor.runOnKernel { dm_shapekey_capture_basis(it, meshId.toULong()) != 0 }

    override suspend fun resetToBasis(meshId: Long): Boolean = actor.runOnKernel { dm_shapekey_reset_to_basis(it, meshId.toULong()) != 0 }

    override suspend fun addFromCurrent(meshId: Long, name: String): Int = actor.runOnKernel { sc ->
        dm_shapekey_add_from_current(sc, meshId.toULong(), name, name.encodeToByteArray().size.convert()).toInt()
    }

    override suspend fun setWeight(meshId: Long, keyIndex: Int, weight: Float): Boolean = actor.runOnKernel { sc ->
        val id = meshId.toULong()
        dm_shapekey_set_weight(sc, id, keyIndex.toUInt(), weight) != 0 && dm_shapekey_evaluate(sc, id) != 0
    }

    override suspend fun setMuted(meshId: Long, keyIndex: Int, muted: Boolean): Boolean = actor.runOnKernel {
        dm_shapekey_set_muted(it, meshId.toULong(), keyIndex.toUInt(), if (muted) 1u else 0u) != 0
    }

    override suspend fun remove(meshId: Long, keyIndex: Int): Boolean =
        actor.runOnKernel { dm_shapekey_remove(it, meshId.toULong(), keyIndex.toUInt()) != 0 }

    override suspend fun bakeMix(meshId: Long, name: String): Int = actor.runOnKernel { sc ->
        dm_shapekey_bake_mix(sc, meshId.toULong(), name, name.encodeToByteArray().size.convert()).toInt()
    }
}
