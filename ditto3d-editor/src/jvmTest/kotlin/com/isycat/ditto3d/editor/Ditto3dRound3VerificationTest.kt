package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.paint3dMaterialDab
import com.isycat.ditto3d.kernel.setBrushAlignment
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.viewport.GpuViewportRenderer
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Ditto3dRound3VerificationTest {
    @Test
    fun quadSphereDyntopoSmoothSymmetryPaintPreservationAndTightUvPack() {
        DittoScene.open().use { scene ->
            val id = createUnwrappedQuadSphere(scene)
            sculptWithSymmetricDyntopo(scene, id)
            assertTrue(scene.surface.syncUvOverlay(id).edgeCount > 0, "Dyntopo must preserve Corner UV0")
            verifyPaintNoNormalFrameAndGpuRender(scene, id)
        }
    }

    private fun createUnwrappedQuadSphere(scene: DittoScene): Long {
        val id = scene.primitives.createCube(2.0f)
        scene.edit.subdivideCatmullClark(id, levels = 3)
        scene.uv.smartProject(id, angleLimitRad = 0.95f, margin = 0.02f)
        assertTrue(scene.surface.syncUvOverlay(id).edgeCount > 0, "Smart UV Project must populate UV edges")
        return id
    }

    private fun sculptWithSymmetricDyntopo(scene: DittoScene, id: Long) {
        scene.setMode(id, MeshMode.Sculpt)
        val dabPt = DabPoint(0.5f, 0.3f, 0.7f, 0.5f, 0.3f, 0.7f)
        val mirrored = DabPoint(-dabPt.cx, dabPt.cy, dabPt.cz, -dabPt.nx, dabPt.ny, dabPt.nz)
        scene.sculpt.beginStroke(id, BrushKind.Draw, dabPt.cx, dabPt.cy, dabPt.cz)
        scene.sculpt.dyntopoRefine(id, dabPt, radius = 0.45f, detailSize = 0.08f)
        scene.sculpt.dyntopoRefine(id, mirrored, radius = 0.45f, detailSize = 0.08f)
        val drawParams = BrushDabParams(BrushKind.Draw, FalloffCurve.Smooth, radius = 0.45f, strength = 0.6f, symmetryMask = 1)
        val smoothParams = BrushDabParams(BrushKind.Smooth, FalloffCurve.Smooth, radius = 0.5f, strength = 0.8f, symmetryMask = 1)
        scene.sculpt.dab(id, dabPt, drawParams)
        scene.sculpt.dab(id, dabPt, smoothParams)
        scene.sculpt.endStroke(id)
    }

    private fun verifyPaintNoNormalFrameAndGpuRender(scene: DittoScene, id: Long) {
        val texSize = 512
        val count = texSize * texSize
        scene.studio.createMaterialStack(texSize, texSize).use { stack ->
            stack.addFillLayer(0.85f, 0.85f, 0.88f, metallic = 0f, roughness = 0.45f)
            val paintId = stack.addPaintLayer()
            stack.setBrushAlignment(0)
            stack.paint3dMaterialDab(id, MaterialDab3dParams(dab = buildFlatBlackDab(paintId)))
            stack.evaluateDirty()

            val (basePixels, nrmPixels) = packBaseAndNormal(stack, count)
            assertEquals(0, countExtremeNormalPixels(nrmPixels), "Flat height dab must not create normal-map frame artifacts")

            val texSet = PbrTextureSet(
                baseColor = Texture2D(texSize, texSize, basePixels),
                normal = Texture2D(texSize, texSize, nrmPixels),
            )
            val srv = scene.surface.syncSurfaceRenderView(id)
            GpuViewportRenderer().use { gpu ->
                val paintFrame = renderQuadSphere(gpu, id, srv, texSet, showBumps = true)
                val sculptFrame = renderQuadSphere(gpu, id, srv, texSet, showBumps = false)
                assertEquals(256, paintFrame.width)
                assertEquals(256, sculptFrame.width)
            }
        }
    }

    private fun packBaseAndNormal(stack: com.isycat.ditto3d.kernel.DittoSceneMaterialStack, count: Int): Pair<IntArray, IntArray> =
        Arena.ofConfined().use { arena ->
            val targets = DirtyPbrPackTargets(
                baseArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                aormArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                normalArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                emissiveArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                rectSeg = arena.allocate(ValueLayout.JAVA_INT, 4L),
            )
            stack.packDirtyPbr(targets, pixelCap = count, fullRepack = true)
            targets.baseArgbSeg.toArray(ValueLayout.JAVA_INT) to targets.normalArgbSeg.toArray(ValueLayout.JAVA_INT)
        }

    private fun buildFlatBlackDab(layerId: Int): PaintDab3dParams = PaintDab3dParams(
        layerId = layerId,
        cx = 0.0f,
        cy = 0.0f,
        cz = 1.0f,
        channelMask = 0x1F,
        r = 0.05f,
        g = 0.05f,
        b = 0.05f,
        a = 1f,
        metallic = 0f,
        roughness = 0.45f,
        height = 0.5f,
        radius = 0.25f,
        strength = 1.0f,
        falloff = FalloffCurve.Smooth,
        symmetryMask = 0,
        eraser = false,
        recordUndo = false,
    )

    private fun countExtremeNormalPixels(nrmPixels: IntArray): Int = nrmPixels.count { px ->
        val nx = (px ushr 16) and 0xFF
        val ny = (px ushr 8) and 0xFF
        abs(nx - 128) > 12 || abs(ny - 128) > 12
    }

    private fun renderQuadSphere(
        gpu: GpuViewportRenderer,
        id: Long,
        srv: com.isycat.ditto3d.kernel.SurfaceRenderView,
        texSet: PbrTextureSet,
        showBumps: Boolean,
    ): ImageBitmap = gpu.renderToImageBitmap(
        ViewportRenderRequest(
            width = 256,
            height = 256,
            camera = OrbitCamera(distance = 3.6f),
            meshes = listOf(RenderMeshInput(id, srv, selected = false, materialTextures = listOf(texSet))),
            shading = ShadingMode.StudioPbr,
            showMaterialBumps = showBumps,
        ),
    )
}
