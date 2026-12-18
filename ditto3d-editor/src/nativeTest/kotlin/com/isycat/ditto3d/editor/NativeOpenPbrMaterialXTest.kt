@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_create
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_mtlx
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_register_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_custom_channel
import kotlinx.cinterop.alloc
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
        val stack = checkNotNull(dm_mat_stack_create(32u, 32u))
        try {
            val fillId = dm_mat_stack_add_fill_layer(stack, 0.5f, 0.3f, 0.2f, 1f, 0f, 0.5f, 0f)
            for (name in listOf("Coat", "Coat Roughness", "Sheen", "Subsurface")) {
                assertTrue(dm_mat_stack_register_custom_channel(stack, name, 0f, 0f, 0f, 1f, 0u, 0u, 0u) != 0)
            }
            assertTrue(dm_mat_stack_set_fill_custom_channel(stack, fillId, "Coat", 0.8f, 0.8f, 0.8f, 1f) != 0)
            assertTrue(dm_mat_stack_set_fill_custom_channel(stack, fillId, "Sheen", 0.6f, 0.6f, 0.6f, 1f) != 0)
            dm_mat_stack_evaluate_dirty(stack)

            val firstXml = exportMtlx(stack, "NativeLacquer")
            assertTrue(firstXml.contains("<materialx version=\"1.39\">"), firstXml)
            assertTrue(firstXml.contains("name=\"coat_weight\" type=\"float\" value=\"0.800000\""), firstXml)
            assertTrue(firstXml.contains("name=\"fuzz_weight\" type=\"float\" value=\"0.600000\""), firstXml)

            assertTrue(dm_mat_stack_set_fill_custom_channel(stack, fillId, "Coat", 0.25f, 0.25f, 0.25f, 1f) != 0)
            dm_mat_stack_evaluate_dirty(stack)
            val updatedXml = exportMtlx(stack, "NativeLacquer")
            assertTrue(updatedXml.contains("name=\"coat_weight\" type=\"float\" value=\"0.250000\""), updatedXml)
            assertEquals(8, PbrExportPreset.OpenPbrMaterialX.paintMaps(1, 1).size)
        } finally {
            dm_mat_stack_destroy(stack)
        }
    }

    private fun exportMtlx(stack: kotlinx.cinterop.CPointer<cnames.structs.DmMaterialStack>, name: String): String = memScoped {
        val len = alloc<size_tVar>()
        val ptr = dm_mat_stack_export_mtlx(stack, name, len.ptr)
        NativeSceneActor.copyAndFreeBytes(ptr, len.value.toLong()).decodeToString()
    }
}
