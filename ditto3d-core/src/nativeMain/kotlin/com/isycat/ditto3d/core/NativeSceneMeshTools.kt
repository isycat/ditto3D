@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.cinterop.DmEditOverlayView
import com.isycat.ditto3d.kernel.cinterop.DmRenderView
import com.isycat.ditto3d.kernel.cinterop.dm_clean_delete_loose
import com.isycat.ditto3d.kernel.cinterop.dm_edit_fill_holes
import com.isycat.ditto3d.kernel.cinterop.dm_edit_limited_dissolve
import com.isycat.ditto3d.kernel.cinterop.dm_edit_merge_vertices_by_distance
import com.isycat.ditto3d.kernel.cinterop.dm_edit_recalculate_normals_outside
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_assign_face_group_from_selection
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_face_group_at_tri
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_select_face_group
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_mode
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_edit_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_tri_to_face
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_face_set_from_masked
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_face_set_init_loose
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_active
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_add
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_bake_all
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_count
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_evaluate
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_get
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_merge_down
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_move
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_name
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_record_active
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_remove
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_set_active
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_set_muted
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_layer_set_strength
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_by_face_set
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_set_alpha_stencil
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value

private const val LAYER_NAME_BYTES = 256

internal class NativeSceneMeshTools(private val actor: NativeSceneActor) : SceneMeshTools {
    override suspend fun fitConstruction(meshId: Long, context: EditContext, kind: SceneObjectKind): ConstructionData? =
        actor.runOnKernel { sc ->
            memScoped {
                val rv = alloc<DmRenderView>()
                val ov = alloc<DmEditOverlayView>()
                val t2fCount = alloc<UIntVar>()
                dm_mesh_sync_render_view(sc, meshId.toULong(), rv.ptr)
                dm_mesh_sync_edit_overlay(sc, meshId.toULong(), ov.ptr)
                val t2fPtr = dm_mesh_tri_to_face(sc, meshId.toULong(), t2fCount.ptr)
                val mesh = ConstructionMesh(
                    NativeBinaryBufferView(rv.moonshine_vertices?.reinterpret<ByteVar>(), rv.vertex_count.toLong() * VERTEX_BYTES),
                    NativeBinaryBufferView(rv.tri_indices?.reinterpret<ByteVar>(), rv.tri_count.toLong() * TRI_BYTES),
                    NativeBinaryBufferView(t2fPtr?.reinterpret<ByteVar>(), t2fCount.value.toLong() * INT_BYTES),
                )
                ConstructionSelection(
                    NativeBinaryBufferView(ov.edge_pairs?.reinterpret<ByteVar>(), ov.edge_count.toLong() * EDGE_BYTES),
                    NativeBinaryBufferView(ov.edge_flags?.reinterpret<ByteVar>(), ov.edge_count.toLong()),
                    NativeBinaryBufferView(ov.vert_select_words?.reinterpret<ByteVar>(), ov.vert_select_word_count.toLong() * WORD_BYTES),
                    NativeBinaryBufferView(ov.face_select_words?.reinterpret<ByteVar>(), ov.face_select_word_count.toLong() * WORD_BYTES),
                ).fit(mesh, context, kind)
            }
        }

    override suspend fun cleanMesh(meshId: Long, options: MeshCleanup) {
        actor.runOnKernel { sc ->
            val id = meshId.toULong()
            dm_mesh_set_mode(sc, id, MeshMode.Edit.code.toUInt())
            options.mergeDistance?.let { dm_edit_merge_vertices_by_distance(sc, id, it) }
            if (options.deleteLoose) dm_clean_delete_loose(sc, id)
            if (options.fillHoles) dm_edit_fill_holes(sc, id, DEFAULT_FILL_MAX_SIDES)
            options.dissolveAngle?.let { dm_edit_limited_dissolve(sc, id, it) }
            if (options.recalculateNormals) dm_edit_recalculate_normals_outside(sc, id)
        }
    }

    override suspend fun assignFaceGroup(meshId: Long, groupId: Int): Pair<Int, Int> = actor.runOnKernel { sc ->
        memScoped {
            val assigned = alloc<IntVar>()
            val count = dm_mesh_assign_face_group_from_selection(sc, meshId.toULong(), groupId, assigned.ptr).toInt()
            assigned.value to count
        }
    }

    override suspend fun faceSetFromMask(meshId: Long, groupId: Int): Int = actor.runOnKernel { sc ->
        dm_sculpt_face_set_from_masked(sc, meshId.toULong(), MASK_THRESHOLD, groupId).toInt()
    }

    override suspend fun initFaceSets(meshId: Long) {
        actor.runOnKernel { dm_sculpt_face_set_init_loose(it, meshId.toULong()) }
    }

    override suspend fun selectFaceGroup(meshId: Long, groupId: Int, additive: Boolean): Int = actor.runOnKernel { sc ->
        val id = meshId.toULong()
        dm_mesh_set_mode(sc, id, MeshMode.Edit.code.toUInt())
        dm_mesh_select_face_group(sc, id, groupId, if (additive) 1u else 0u).toInt()
    }

    override suspend fun faceGroupAt(meshId: Long, triangle: Int): Int = actor.runOnKernel { sc ->
        dm_mesh_face_group_at_tri(sc, meshId.toULong(), triangle.toUInt())
    }

    override suspend fun maskFaceGroup(meshId: Long, groupId: Int) {
        actor.runOnKernel { sc ->
            val id = meshId.toULong()
            dm_mesh_set_mode(sc, id, MeshMode.Sculpt.code.toUInt())
            dm_sculpt_mask_by_face_set(sc, id, groupId, 1f)
        }
    }

    override suspend fun setAlphaStencil(meshId: Long, width: Int, height: Int, alpha: FloatArray?) {
        actor.runOnKernel { sc ->
            val id = meshId.toULong()
            dm_mesh_set_mode(sc, id, MeshMode.Sculpt.code.toUInt())
            val hasStencil = alpha != null && alpha.isNotEmpty()
            val hasSize = width > 0 && height > 0
            if (!hasStencil || !hasSize) {
                dm_sculpt_set_alpha_stencil(sc, id, null, 0u, 0u)
            } else {
                alpha.usePinned { pin ->
                    dm_sculpt_set_alpha_stencil(sc, id, pin.addressOf(0), width.toUInt(), height.toUInt())
                }
            }
        }
    }

    override suspend fun listSculptLayers(meshId: Long): SculptLayerStack = actor.runOnKernel { sc ->
        val id = meshId.toULong()
        memScoped {
            val strength = alloc<FloatVar>()
            val muted = alloc<UIntVar>()
            val name = allocArray<ByteVar>(LAYER_NAME_BYTES)
            val layers = List(dm_sculpt_layer_count(sc, id).toInt()) { index ->
                check(dm_sculpt_layer_get(sc, id, index.toUInt(), strength.ptr, muted.ptr) != 0)
                val length = dm_sculpt_layer_name(sc, id, index.toUInt(), name, LAYER_NAME_BYTES.toUInt()).toInt()
                val text = name.readBytes(length.coerceIn(0, LAYER_NAME_BYTES)).decodeToString().trimEnd('\u0000')
                SculptLayerInfo(text, strength.value, muted.value != 0u)
            }
            SculptLayerStack(layers, dm_sculpt_layer_active(sc, id))
        }
    }

    override suspend fun addSculptLayer(meshId: Long, name: String): Int = actor.runOnKernel { sc ->
        val id = meshId.toULong()
        dm_mesh_set_mode(sc, id, MeshMode.Sculpt.code.toUInt())
        dm_sculpt_layer_record_active(sc, id)
        val bytes = name.encodeToByteArray()
        if (bytes.isEmpty()) {
            dm_sculpt_layer_add(sc, id, null, 0uL.convert()).toInt()
        } else {
            dm_sculpt_layer_add(sc, id, name, bytes.size.convert()).toInt()
        }
    }

    override suspend fun setSculptLayerStrength(meshId: Long, index: Int, strength: Float) {
        actor.runOnKernel { sc ->
            val id = meshId.toULong()
            dm_sculpt_layer_record_active(sc, id)
            dm_sculpt_layer_set_strength(sc, id, index.toUInt(), strength)
            dm_sculpt_layer_evaluate(sc, id)
        }
    }

    override suspend fun setSculptLayerMuted(meshId: Long, index: Int, muted: Boolean) {
        actor.runOnKernel { sc ->
            val id = meshId.toULong()
            dm_sculpt_layer_set_muted(sc, id, index.toUInt(), if (muted) 1u else 0u)
            dm_sculpt_layer_evaluate(sc, id)
        }
    }

    override suspend fun mergeSculptLayer(meshId: Long, index: Int): Boolean =
        actor.runOnKernel { dm_sculpt_layer_merge_down(it, meshId.toULong(), index.toUInt()) != 0 }

    override suspend fun bakeSculptLayers(meshId: Long): Boolean = actor.runOnKernel { dm_sculpt_layer_bake_all(it, meshId.toULong()) != 0 }

    override suspend fun removeSculptLayer(meshId: Long, index: Int): Boolean =
        actor.runOnKernel { dm_sculpt_layer_remove(it, meshId.toULong(), index.toUInt()) != 0 }

    override suspend fun moveSculptLayer(meshId: Long, fromIndex: Int, toIndex: Int): Boolean =
        actor.runOnKernel { dm_sculpt_layer_move(it, meshId.toULong(), fromIndex.toUInt(), toIndex.toUInt()) != 0 }

    override suspend fun setActiveSculptLayer(meshId: Long, index: Int): Boolean =
        actor.runOnKernel { dm_sculpt_layer_set_active(it, meshId.toULong(), index.toUInt()) != 0 }

    private companion object {
        const val VERTEX_BYTES = 48L
        const val TRI_BYTES = 12L
        const val INT_BYTES = 4L
        const val EDGE_BYTES = 8L
        const val WORD_BYTES = 8L
        const val DEFAULT_FILL_MAX_SIDES = 64u
        const val MASK_THRESHOLD = 0.5f
    }
}
