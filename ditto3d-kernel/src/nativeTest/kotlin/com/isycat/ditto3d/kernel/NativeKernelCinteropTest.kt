@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import com.isycat.ditto3d.kernel.cinterop.dm_abi_version
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_quad_sphere
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_scene_mesh_count
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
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

    @Test
    fun vulkanOrMetalGpuRendersLitCubeFromKotlinNative() {
        val gpu = assertNotNull(NativeGpuContext.create(), "Expected Vulkan or Metal GPU context")
        val scene = assertNotNull(dm_scene_create())
        try {
            assertTrue(
                gpu.backendName.startsWith("Vulkan") || gpu.backendName.startsWith("Metal"),
                "Expected Vulkan or Metal backend, got ${gpu.backendName}",
            )
            val cubeId = dm_mesh_create_cube(scene, 1.5f).toLong()
            assertTrue(cubeId > 0L)
            val w = 64
            val h = 64
            val out = ByteArray(w * h * 4)
            // Orthographic identity projection looking down -Z at the centered 1.5 cube.
            val vp = floatArrayOf(
                0.5f, 0f, 0f, 0f,
                0f, 0.5f, 0f, 0f,
                0f, 0f, -0.25f, 0f,
                0f, 0f, 0f, 1f,
            )
            val spec = GpuFrameSpec(
                width = w,
                height = h,
                camera = GpuCameraFrame(
                    viewProj = vp,
                    pos = floatArrayOf(0f, 0f, 3f),
                    basis = GpuCameraBasis(
                        viewDir = floatArrayOf(0f, 0f, 1f),
                        right = floatArrayOf(1f, 0f, 0f),
                        up = floatArrayOf(0f, 1f, 0f),
                    ),
                    distance = 3f,
                    ortho = true,
                ),
                grid = GpuGridFrame(
                    minorStep = 1f,
                    fadeRadius = 10f,
                    halfSize = floatArrayOf(1f, 1f),
                    centerXz = floatArrayOf(0f, 0f),
                ),
                palette = GpuPaletteFrame(
                    topColor = floatArrayOf(0.07f, 0.07f, 0.09f, 1f),
                    bottomColor = floatArrayOf(0.07f, 0.07f, 0.09f, 1f),
                    outlineColor = floatArrayOf(0.74f, 0.69f, 0.95f, 1f),
                    gridLineColor = floatArrayOf(0.5f, 0.5f, 0.55f, 1f),
                    gridAxisXColor = floatArrayOf(0.9f, 0.33f, 0.3f, 1f),
                    gridAxisZColor = floatArrayOf(0.42f, 0.61f, 0.96f, 1f),
                ),
                flags = GpuRenderFlags(shadingMode = 0, showGrid = false, bloom = false),
            )
            val written = gpu.renderFrame(
                scene = scene,
                spec = spec,
                draws = listOf(GpuMeshDrawSpec(meshId = cubeId, selected = true)),
                overlays = GpuOverlayVerts(),
                outBgra = out,
            )
            assertEquals(out.size, written)
            val centerOff = ((h / 2) * w + (w / 2)) * 4
            val b = out[centerOff].toInt() and 0xFF
            val g = out[centerOff + 1].toInt() and 0xFF
            val r = out[centerOff + 2].toInt() and 0xFF
            val luma = (r + g + b) / 3
            assertTrue(luma > 60, "Center cube pixel must be shaded above dark backdrop (luma=$luma)")

            memScoped {
                val directBuf = allocArray<UByteVar>(out.size)
                val directWritten = gpu.renderFrameToTarget(
                    scene = scene,
                    spec = spec,
                    draws = listOf(GpuMeshDrawSpec(meshId = cubeId, selected = true)),
                    overlays = GpuOverlayVerts(),
                    target = NativePixelTarget(directBuf, out.size),
                )
                assertEquals(out.size, directWritten)
                for (i in out.indices) {
                    assertEquals(out[i], directBuf[i].toByte(), "Zero-copy target byte $i must match ByteArray readback")
                }
            }
        } finally {
            dm_scene_destroy(scene)
            gpu.close()
        }
    }
}
