@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import cnames.structs.DmScene
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.GpuFrameSpec
import com.isycat.ditto3d.kernel.GpuMeshDrawSpec
import com.isycat.ditto3d.kernel.GpuOverlayVerts
import com.isycat.ditto3d.kernel.NativeGpuContext
import com.isycat.ditto3d.kernel.NativePixelTarget
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import kotlinx.cinterop.CPointer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FailedGraphicsTest {
    private val opened = mutableListOf<FailingGpu>()
    private var told = 0

    @Test
    fun aGraphicsCardThatFailsStartsAnewAndDrawsTheSamePicture() = withCube(working = { true }) { draw ->
        val before = pixelsOf(assertNotNull(draw()))
        opened.last().fails = true
        assertEquals(before, pixelsOf(assertNotNull(draw(), "drawn again with a new start")))
        assertEquals(2, opened.size)
        assertEquals(0, told)
    }

    @Test
    fun oneThatStaysBrokenIsToldOnceAndNotTriedAtEachMovement() = withCube(working = { false }) { draw ->
        repeat(5) { assertNull(draw()) }
        assertEquals(1, told)
        assertEquals(2, opened.size)
    }

    private fun pixelsOf(picture: ImageBitmap): List<Int> =
        IntArray(picture.width * picture.height).also { picture.readPixels(it) }.toList()

    private fun withCube(working: () -> Boolean, test: (() -> ImageBitmap?) -> Unit) {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge(onNotDrawn = { told++ }) {
            NativeGpuContext.create()?.let { FailingGpu(it, fails = !working()).also(opened::add) }
        }
        val cube = NativeMeshDrawRequest(dm_mesh_create_cube(scene, 2f).toLong())
        val request = NativeViewportRenderRequest(width = 96, height = 64, camera = OrbitCamera(), meshes = listOf(cube))
        try {
            test { bridge.render(scene, request) }
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    private class FailingGpu(private val real: NativeGpuContext, var fails: Boolean) : NativeGpuContext by real {
        override fun renderFrameToTarget(
            scene: CPointer<DmScene>,
            spec: GpuFrameSpec,
            draws: List<GpuMeshDrawSpec>,
            overlays: GpuOverlayVerts,
            target: NativePixelTarget,
            pipelined: Boolean,
        ): Int = if (fails) -1 else real.renderFrameToTarget(scene, spec, draws, overlays, target, pipelined)
    }
}
