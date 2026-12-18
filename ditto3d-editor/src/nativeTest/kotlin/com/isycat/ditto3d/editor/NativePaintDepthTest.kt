@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_group_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_mask_anchor_ref
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_paint_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_create_udim
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_group_move_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_import_mtlx
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_count
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_hierarchy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_clone
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_stencil
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_anchor
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_channel_override
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_color_format
import com.isycat.ditto3d.kernel.cinterop.dm_uv_smart_project
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val NATIVE_RES = 64u
private const val SAMPLE_MTLX = """<?xml version="1.0"?>
<materialx version="1.39">
  <open_pbr_surface name="S" type="surfaceshader">
    <input name="base_color" type="color3" value="0.9, 0.7, 0.2" />
    <input name="base_metalness" type="float" value="1.0" />
    <input name="specular_roughness" type="float" value="0.2" />
  </open_pbr_surface>
  <surfacematerial name="BrassMat" type="material" />
</materialx>"""

class NativePaintDepthTest {
    @Test
    fun paintDepthCloneStencilGroupsAnchorsHdrAndMtlxWorkOnNative() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val meshId = actor.cube(size = 2.0f)
            actor.runOnKernel { sc ->
                dm_uv_smart_project(sc, meshId.toULong(), 0.95f, 0.02f)
                val stack = checkNotNull(dm_mat_stack_create_udim(NATIVE_RES, NATIVE_RES, 2u, 1u))
                try {
                    val baseId = dm_mat_stack_add_fill_layer(stack, 0.2f, 0.4f, 0.8f, 1f, 0f, 0.5f, 0.5f)
                    val paintId = dm_mat_stack_add_paint_layer(stack)
                    verifyCloneAndStencil(stack, sc, meshId.toULong(), paintId)
                    verifyGroupsAnchorsHdrMtlx(stack, baseId, paintId)
                } finally {
                    dm_mat_stack_destroy(stack)
                }
            }
        } finally {
            actor.close()
        }
    }

    private fun verifyCloneAndStencil(
        stack: kotlinx.cinterop.CPointer<cnames.structs.DmMaterialStack>,
        sc: kotlinx.cinterop.CPointer<cnames.structs.DmScene>,
        meshId: ULong,
        paintId: UInt,
    ) {
        val stencilHits = dm_mat_stack_paint_3d_stencil(
            stack, sc, meshId, paintId,
            0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f,
            0.5f, 0f, 0u, 0u, 0u, null,
            0x1Fu, 0.9f, 0.2f, 0.1f, 0.8f, 0.2f, 0.8f,
            0.6f, 1f, 0u, 0u,
        )
        assertTrue(stencilHits > 0u)
        val cloneHits = dm_mat_stack_paint_3d_clone(
            stack, sc, meshId, paintId,
            0f, 1f, 0f, 0.3f, 1f, 0.3f, 0.6f, 1f, 0u, 0u,
        )
        assertTrue(cloneHits > 0u)
    }

    private fun verifyGroupsAnchorsHdrMtlx(stack: kotlinx.cinterop.CPointer<cnames.structs.DmMaterialStack>, baseId: UInt, paintId: UInt) {
        val groupBytes = "Folder".encodeToByteArray()
        val groupId = groupBytes.usePinned { p ->
            dm_mat_stack_add_group_layer(stack, p.addressOf(0).reinterpret(), groupBytes.size.convert(), 1u)
        }
        assertTrue(groupId > 0u)
        assertEquals(1, dm_mat_stack_group_move_layer(stack, paintId, groupId))
        assertEquals(3u, dm_mat_stack_layer_count(stack))
        memScoped {
            val depth = alloc<UIntVar>()
            val parent = alloc<UIntVar>()
            dm_mat_stack_layer_hierarchy(stack, 2u, depth.ptr, parent.ptr, null, 0u)
            assertEquals(1u, depth.value)
            assertEquals(groupId, parent.value)
        }
        val anchorBytes = "BaseA".encodeToByteArray()
        anchorBytes.usePinned { p ->
            assertEquals(1, dm_mat_stack_set_anchor(stack, baseId, p.addressOf(0).reinterpret(), anchorBytes.size.convert()))
            assertEquals(
                1,
                dm_mat_stack_add_mask_anchor_ref(
                    stack, paintId, p.addressOf(0).reinterpret(), anchorBytes.size.convert(),
                    1u, 0f, 1f, 0u, 0u, 1f,
                ),
            )
        }
        assertEquals(1, dm_mat_stack_set_channel_override(stack, paintId, 0u, 1u, 2u, 0.8f))
        assertEquals(1, dm_mat_stack_set_color_format(stack, 1u, 2u, 1u))
        val xmlBytes = SAMPLE_MTLX.encodeToByteArray()
        val importedId = xmlBytes.usePinned { p ->
            dm_mat_stack_import_mtlx(stack, p.addressOf(0).reinterpret(), xmlBytes.size.convert())
        }
        assertTrue(importedId > 0u)
        dm_mat_stack_evaluate_dirty(stack)
    }
}
