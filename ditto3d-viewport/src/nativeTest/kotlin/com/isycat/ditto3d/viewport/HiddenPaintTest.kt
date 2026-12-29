@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_vertex_colors
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_invert
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val SIZE = 96
private const val VERTICES = 642

class HiddenPaintTest {
    @Test
    fun everyShadingShowsAPaintedMeshLikeAPlainOneWhilePaintIsHidden() {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        try {
            val plain = dm_mesh_create_icosphere(scene, 1f, 3u).toLong()
            val colored = dm_mesh_create_icosphere(scene, 1f, 3u).toLong()
            val red = FloatArray(VERTICES * 4) { if (it % 4 == 0 || it % 4 == 3) 1f else 0f }
            val set = red.usePinned { dm_mesh_set_vertex_colors(scene, colored.toULong(), it.addressOf(0), VERTICES.toUInt()) }
            assertTrue(set != 0, "the mesh takes the colors")
            val texture = PbrTextureSet(baseColor = Texture2D(8, 8, IntArray(64) { 0xFFFF0000.toInt() }))

            fun middle(id: Long, shading: ShadingMode, showPaint: Boolean, textures: List<PbrTextureSet> = emptyList()): Color {
                val request = NativeViewportRenderRequest(
                    width = SIZE,
                    height = SIZE,
                    camera = OrbitCamera(distance = 3.2f),
                    meshes = listOf(NativeMeshDrawRequest(id, materialTextures = textures)),
                    style = NativeViewportShading(shading = shading, showPaint = showPaint, showGrid = false),
                )
                return assertNotNull(bridge.render(scene, request)).toPixelMap()[SIZE / 2, SIZE / 2]
            }

            for (shading in ShadingMode.entries - ShadingMode.Wireframe) {
                val clay = middle(plain, shading, showPaint = true)
                assertTrue(middle(plain, shading, showPaint = true, listOf(texture)).isRed, "$shading shows textures")
                assertTrue(middle(colored, shading, showPaint = true).isRed, "$shading shows the colors of vertices")
                assertEquals(clay, middle(plain, shading, showPaint = false, listOf(texture)), "$shading hides textures")
                assertEquals(clay, middle(colored, shading, showPaint = false), "$shading hides the colors of vertices")
                assertTrue(middle(plain, shading, showPaint = true, listOf(texture)).isRed, "$shading shows textures again")
                assertTrue(middle(colored, shading, showPaint = true).isRed, "$shading shows the colors of vertices again")
            }

            val clay = middle(plain, ShadingMode.SculptClay, showPaint = false, listOf(texture))
            dm_sculpt_mask_invert(scene, plain.toULong())
            val masked = middle(plain, ShadingMode.SculptClay, showPaint = false, listOf(texture))
            assertTrue(masked.green < clay.green * 0.7f, "the mask still darkens the mesh: $clay, $masked")
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    private val Color.isRed get() = red > green + 0.15f && red > blue + 0.15f
}
