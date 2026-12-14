@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import com.isycat.ditto3d.kernel.cinterop.dm_abi_version
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_quad_sphere
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_scene_mesh_count
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NativeKernelCinteropTest {
    @Test
    fun callsStaticDittomeshKernelDirectlyFromKotlinNative() {
        assertEquals(1u, dm_abi_version())
        val scene = assertNotNull(dm_scene_create())
        try {
            val cubeId = dm_mesh_create_cube(scene, 2.0f)
            val sphereId = dm_mesh_create_quad_sphere(scene, 1.15f, 16u)
            assertTrue(cubeId > 0uL)
            assertTrue(sphereId > 0uL)
            assertEquals(2u, dm_scene_mesh_count(scene))
        } finally {
            dm_scene_destroy(scene)
        }
    }
}
