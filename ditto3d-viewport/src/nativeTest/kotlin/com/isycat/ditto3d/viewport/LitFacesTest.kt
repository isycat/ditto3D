@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val SIZE = 96

class LitFacesTest {
    @Test
    fun aLitGroupIsInItsColorAndTheOthersStayAsTheyAre() {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        try {
            val ball = dm_mesh_create_icosphere(scene, 1f, 3u).toLong()

            fun middle(lit: LitFaceGroup?): Color {
                val request = NativeViewportRenderRequest(
                    width = SIZE,
                    height = SIZE,
                    camera = OrbitCamera(distance = 3.2f),
                    meshes = listOf(NativeMeshDrawRequest(ball)),
                    style = NativeViewportShading(showGrid = false),
                    sceneOverlays = NativeViewportOverlays(litFaceGroup = lit),
                )
                return assertNotNull(bridge.render(scene, request)).toPixelMap()[SIZE / 2, SIZE / 2]
            }

            val plain = middle(null)
            val lit = middle(LitFaceGroup(ball, 0, Color.Red))
            assertTrue(lit.red > lit.green + 0.2f && lit.red > lit.blue + 0.2f, "lit: $lit")
            assertEquals(plain, middle(LitFaceGroup(ball, 1, Color.Red)), "no face is in group 1")
            assertEquals(plain, middle(LitFaceGroup(ball + 100, 0, Color.Red)), "a mesh that is not there")
            assertEquals(plain, middle(null), "the light goes at once")
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    @Test
    fun theFacesAreMadeAgainOnlyForAnotherGroup() {
        val scene = assertNotNull(dm_scene_create())
        try {
            val ball = dm_mesh_create_icosphere(scene, 1f, 3u).toLong()
            val faces = LitFaces()

            fun sync(lit: LitFaceGroup?, distance: Float): FloatArray {
                val overlays = NativeViewportOverlays(litFaceGroup = lit)
                val camera = OrbitCamera(distance = distance)
                val request = NativeViewportRenderRequest(SIZE, SIZE, camera, listOf(NativeMeshDrawRequest(ball)), sceneOverlays = overlays)
                faces.sync(scene, request)
                return faces.vertices
            }

            val first = sync(LitFaceGroup(ball, 0, Color.Red), 3f)
            assertTrue(first.isNotEmpty())
            assertSame(first, sync(LitFaceGroup(ball, 0, Color.Red), 4f), "only the camera moved")
            assertEquals(1L, faces.generation)
            assertEquals(0, sync(LitFaceGroup(ball, 7, Color.Red), 4f).size)
            assertEquals(0, sync(null, 4f).size)
        } finally {
            dm_scene_destroy(scene)
        }
    }
}
