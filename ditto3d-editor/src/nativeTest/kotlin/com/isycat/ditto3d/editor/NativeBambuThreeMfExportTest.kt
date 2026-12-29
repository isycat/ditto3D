@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmMaterialStack
import cnames.structs.DmScene
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_paint_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_create
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_dab
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_uv_sphere
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_export_3mf
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.runBlocking
import platform.posix.size_tVar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NativeBambuThreeMfExportTest {
    @Test
    fun nativeBambu3mfExportRoundTripsWithNativeZipReader() {
        val bytes = exportNativeTwoToneSphere()
        assertTrue(bytes.size > 1024, "Native exported Bambu 3MF must be non-empty")
        assertNativeRoundTripColors(bytes)
    }

    private fun exportNativeTwoToneSphere(): ByteArray {
        val sc = checkNotNull(dm_scene_create())
        val stack = checkNotNull(dm_mat_stack_create(256u, 256u))
        try {
            val meshId = dm_mesh_create_uv_sphere(sc, 0.05f, 16u, 12u)
            dm_mat_stack_add_fill_layer(stack, 0.85f, 0.85f, 0.85f, 1f, 0f, 0.5f, 0f)
            val paintId = dm_mat_stack_add_paint_layer(stack)
            paintNativePole(stack, sc, meshId, paintId, cy = 0.05f, rgb = floatArrayOf(0.85f, 0.02f, 0.02f))
            paintNativePole(stack, sc, meshId, paintId, cy = -0.05f, rgb = floatArrayOf(0.02f, 0.06f, 0.85f))
            dm_mat_stack_evaluate_dirty(stack)
            return memScoped {
                val lenVar = alloc<size_tVar>()
                val ptr = dm_mesh_export_3mf(sc, meshId, stack, "NativeFigurine", 4u, 1000f, 1u, lenVar.ptr)
                NativeSceneActor.copyAndFreeBytes(ptr, lenVar.value.toLong())
            }
        } finally {
            dm_mat_stack_destroy(stack)
            dm_scene_destroy(sc)
        }
    }

    private fun paintNativePole(
        stack: CPointer<DmMaterialStack>,
        sc: CPointer<DmScene>,
        meshId: ULong,
        paintId: UInt,
        cy: Float,
        rgb: FloatArray,
    ) {
        dm_mat_stack_paint_3d_dab(
            stack,
            sc,
            meshId,
            paintId,
            0f,
            cy,
            0f,
            1u,
            rgb[0],
            rgb[1],
            rgb[2],
            1f,
            0f,
            0.4f,
            0.5f,
            0.028f,
            1f,
            5u,
            0u,
        )
    }

    private fun assertNativeRoundTripColors(bytes: ByteArray) {
        val parsed = runBlocking { parseThreeMf("Fallback", bytes, null) }
        assertEquals(1, parsed.size)
        assertEquals("NativeFigurine", parsed[0].name)
        val colors = assertNotNull(parsed[0].triangleColors)
        val rgb = colors.map { color -> List(3) { (color shr (16 - 8 * it) and 0xFF) / 255f } }
        val reds = rgb.count { (r, g, b) -> r > 0.65f && g < 0.35f && b < 0.35f }
        val blues = rgb.count { (r, _, b) -> b > 0.65f && r < 0.35f }
        assertTrue(reds > 0, "Native 3MF round-trip must preserve painted red vertices")
        assertTrue(blues > 0, "Native 3MF round-trip must preserve painted blue vertices")
    }
}
