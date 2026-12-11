package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BrushGesturePreferences
import com.isycat.ditto3d.core.BrushGestureTrigger
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.viewport.FloatingPanelSide
import com.isycat.ditto3d.viewport.GpuViewportRenderer
import com.isycat.ditto3d.viewport.PanelDockState
import com.isycat.ditto3d.viewport.PanelPlacement
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ditto3dRound4BugfixTest {
    @Test
    fun closeUpPerspectiveSphereHasNoNormalFlipSeamInStudioAndMatCap() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(id, levels = 3)
            scene.uv.smartProject(id, angleLimitRad = 0.95f, margin = 0.02f)
            val srv = scene.surface.syncSurfaceRenderView(id)
            val roughTex = Texture2D(16, 16, IntArray(256) { 0xFFFF_FF00.toInt() })
            val baseTex = Texture2D(16, 16, IntArray(256) { 0xFFB8_B8BF.toInt() })
            val pbr = PbrTextureSet(baseColor = baseTex, aorm = roughTex)
            val closeCam = OrbitCamera(distance = 2.0f, yawRad = 0.45f, pitchRad = 0.35f)
            GpuViewportRenderer().use { gpu ->
                for (mode in listOf(ShadingMode.StudioPbr, ShadingMode.MatCap)) {
                    val bmp = gpu.renderToImageBitmap(
                        ViewportRenderRequest(
                            width = 256,
                            height = 256,
                            camera = closeCam,
                            meshes = listOf(RenderMeshInput(id, srv, selected = false, materialTextures = listOf(pbr))),
                            shading = mode,
                            showGrid = false,
                        ),
                    )
                    val px = bmp.toPixelMap()
                    val maxJump = maxInteriorLuminanceJump(px, w = 256, h = 256)
                    assertTrue(
                        maxJump < 0.09f,
                        "Close-up perspective sphere in $mode must have zero normal-flip seam (max interior jump=$maxJump)",
                    )
                }
            }
        }
    }

    @Test
    fun changingFillLayerUpdatesRenderedSphereToBlue() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(id, levels = 2)
            scene.uv.smartProject(id, angleLimitRad = 0.95f, margin = 0.02f)
            val srv = scene.surface.syncSurfaceRenderView(id)
            val texSize = 256
            val count = texSize * texSize
            scene.studio.createMaterialStack(texSize, texSize).use { stack ->
                val fillId = stack.addFillLayer(0.72f, 0.72f, 0.75f, metallic = 0f, roughness = 0.48f)
                val paintId = stack.addPaintLayer()
                stack.evaluateDirty()
                stack.setLayerProps(paintId, visible = false, opacity = 1f, blendMode = 0)
                assertTrue(
                    stack.setFillValues(FillValuesParams(fillId, r = 0f, g = 0f, b = 1f, metallic = 1f, roughness = 0.25f, height = 0.04f)),
                    "setFillValues must succeed for Fill 0",
                )
                stack.evaluateDirty()
                val (bcPixels, aormPixels) = Arena.ofConfined().use { arena ->
                    val targets = DirtyPbrPackTargets(
                        baseArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                        aormArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                        normalArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                        emissiveArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                        rectSeg = arena.allocate(ValueLayout.JAVA_INT, 4L),
                    )
                    val dirty = stack.packDirtyPbr(targets, pixelCap = count, fullRepack = false)
                    assertNotNull(dirty, "Fill update must report a non-null dirty pack rect")
                    targets.baseArgbSeg.toArray(ValueLayout.JAVA_INT) to targets.aormArgbSeg.toArray(ValueLayout.JAVA_INT)
                }
                val pbr = PbrTextureSet(
                    baseColor = Texture2D(texSize, texSize, bcPixels),
                    aorm = Texture2D(texSize, texSize, aormPixels),
                )
                GpuViewportRenderer().use { gpu ->
                    val bmp = gpu.renderToImageBitmap(
                        ViewportRenderRequest(
                            width = 160,
                            height = 160,
                            camera = OrbitCamera(distance = 3.2f),
                            meshes = listOf(RenderMeshInput(id, srv, selected = false, materialTextures = listOf(pbr))),
                            shading = ShadingMode.StudioPbr,
                            showGrid = false,
                        ),
                    )
                    val c = bmp.toPixelMap()[80, 80]
                    assertTrue(c.blue > c.red + 0.35f && c.blue > c.green + 0.35f, "Fill #0000FF must render blue, got $c")
                }
            }
        }
    }

    @Test
    fun brushGesturePreferencesAndPanelDockBehavePredictably() {
        val defGesture = BrushGesturePreferences()
        assertTrue(defGesture.matches(primary = false, secondary = true, ctrl = true, alt = false, shift = false))
        assertFalse(defGesture.matches(primary = true, secondary = false, ctrl = false, alt = true, shift = false))
        val psGesture = defGesture.copy(trigger = BrushGestureTrigger.CtrlAltLeftDrag)
        assertTrue(psGesture.matches(primary = true, secondary = false, ctrl = true, alt = true, shift = false))

        val dock = PanelDockState(
            mapOf(
                "brush" to PanelPlacement(FloatingPanelSide.Left, 260.dp, bottom = true),
                "layers" to PanelPlacement(FloatingPanelSide.Right, 300.dp, bottom = false),
            ),
        )
        dock.endDrag("brush", Offset(950f, 120f), containerW = 1000f, containerH = 700f, grabOffset = Offset(20f, 10f))
        assertEquals(FloatingPanelSide.Right, dock.placement("brush").side)
        assertFalse(dock.placement("brush").bottom)
        assertNull(dock.placement("brush").floatingAt)

        dock.endDrag("brush", Offset(500f, 300f), containerW = 1000f, containerH = 700f, grabOffset = Offset(20f, 10f))
        assertNotNull(dock.placement("brush").floatingAt)

        dock.resetAll()
        assertEquals(FloatingPanelSide.Left, dock.placement("brush").side)
        assertTrue(dock.placement("brush").bottom)
        assertNull(dock.placement("brush").floatingAt)
    }

    private fun isSphereInterior(
        px: androidx.compose.ui.graphics.PixelMap,
        bg: androidx.compose.ui.graphics.Color,
        x: Int,
        y: Int,
    ): Boolean {
        fun hit(ix: Int, iy: Int): Boolean {
            val c = px[ix, iy]
            return abs(c.red - bg.red) + abs(c.green - bg.green) + abs(c.blue - bg.blue) > 0.15f
        }
        return listOf(x - 6 to y, x + 6 to y, x to y - 6, x to y + 6).all { (ix, iy) -> hit(ix, iy) }
    }

    private fun maxInteriorLuminanceJump(px: androidx.compose.ui.graphics.PixelMap, w: Int, h: Int): Float {
        val bg = px[2, 2]
        fun luma(x: Int, y: Int): Float = px[x, y].let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue }
        var worst = 0f
        for (y in 40 until h - 40 step 4) {
            val rowMax = (40 until w - 40)
                .filter { x -> isSphereInterior(px, bg, x, y) }
                .maxOfOrNull { x -> abs(luma(x, y) - luma(x - 1, y)) } ?: 0f
            if (rowMax > worst) worst = rowMax
        }
        return worst
    }
}
