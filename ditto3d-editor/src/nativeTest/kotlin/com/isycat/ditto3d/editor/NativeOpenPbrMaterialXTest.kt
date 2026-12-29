@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.kernel.cinterop.dm_io_export_material_file
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_create
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_register_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.posix.size_tVar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativeOpenPbrMaterialXTest {
    @Test
    fun nativeMaterialXExportReflectsFillCustomChannelEdits() {
        val scene = checkNotNull(dm_scene_create())
        val cube = dm_mesh_create_cube(scene, 2f)
        val stack = checkNotNull(dm_mat_stack_create(32u, 32u))

        fun document(): String = memScoped {
            val length = alloc<size_tVar>()
            val bytes = dm_io_export_material_file(scene, cube, allocArrayOf(stack), 1u, "NativeLacquer", "", 0u, length.ptr)
            checkNotNull(materialXFile(NativeSceneActor.copyAndFreeBytes(bytes, length.value.toLong()))).bytes.decodeToString()
        }

        fun average(document: String, input: String) =
            Regex("name=\"$input\" type=\"float\" [^/]*ditto3d_average=\"([^\"]*)\"").find(document)?.groupValues?.get(1)?.toFloat()
                ?: Float.NaN
        try {
            val fillId = dm_mat_stack_add_fill_layer(stack, 0.5f, 0.3f, 0.2f, 1f, 0f, 0.5f, 0f)
            for (name in listOf("Coat", "Coat Roughness", "Sheen", "Subsurface")) {
                assertTrue(dm_mat_stack_register_custom_channel(stack, name, 0f, 0f, 0f, 1f, 0u, 0u, 0u) != 0)
            }
            assertTrue(dm_mat_stack_set_fill_custom_channel(stack, fillId, "Coat", 0.8f, 0.8f, 0.8f, 1f) != 0)
            assertTrue(dm_mat_stack_set_fill_custom_channel(stack, fillId, "Sheen", 0.6f, 0.6f, 0.6f, 1f) != 0)
            dm_mat_stack_evaluate_dirty(stack)

            val firstXml = document()
            assertTrue(firstXml.contains("<materialx version=\"1.39\""), firstXml)
            assertEquals(0.8f, average(firstXml, "coat_weight"), 0.003f, firstXml)
            assertEquals(0.6f, average(firstXml, "fuzz_weight"), 0.003f, firstXml)

            assertTrue(dm_mat_stack_set_fill_custom_channel(stack, fillId, "Coat", 0.25f, 0.25f, 0.25f, 1f) != 0)
            dm_mat_stack_evaluate_dirty(stack)
            val updatedXml = document()
            assertEquals(0.25f, average(updatedXml, "coat_weight"), 0.003f, updatedXml)
        } finally {
            dm_mat_stack_destroy(stack)
            dm_scene_destroy(scene)
        }
    }
}
