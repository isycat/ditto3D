package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.SmudgeDabParams
import com.isycat.ditto3d.kernel.TopologyRakeParams
import com.isycat.ditto3d.kernel.addMaskFill
import com.isycat.ditto3d.kernel.addPositionMask
import com.isycat.ditto3d.kernel.addSculptLayer
import com.isycat.ditto3d.kernel.addWorldNormalMask
import com.isycat.ditto3d.kernel.bakeAllSculptLayers
import com.isycat.ditto3d.kernel.evaluateSculptLayers
import com.isycat.ditto3d.kernel.exportPackedPresetPng
import com.isycat.ditto3d.kernel.faceSetFromMasked
import com.isycat.ditto3d.kernel.hasMask
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.maskByCavity
import com.isycat.ditto3d.kernel.maskByFaceSet
import com.isycat.ditto3d.kernel.maskByNormal
import com.isycat.ditto3d.kernel.mergeSculptLayerDown
import com.isycat.ditto3d.kernel.meshFilter
import com.isycat.ditto3d.kernel.paint3dDab
import com.isycat.ditto3d.kernel.paint3dSmudge
import com.isycat.ditto3d.kernel.recordActiveSculptLayer
import com.isycat.ditto3d.kernel.renameLayer
import com.isycat.ditto3d.kernel.setAnchorName
import com.isycat.ditto3d.kernel.setBrushAlpha
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.setSculptLayerMuted
import com.isycat.ditto3d.kernel.setSculptLayerStrength
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.kernel.topologyRake
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Ditto3dSubstanceZbrushParityTest {
    @Test
    fun substancePainterAll24BlendModesMasksAlphasSmudgeAndEngineExportsWork() {
        assertEquals(24, PaintBlendMode.entries.size, "Must expose all 24 Substance/Photoshop blend modes")
        assertEquals(2, PaintBlendMode.Multiply.code)
        assertEquals(6, PaintBlendMode.Screen.code)
        assertEquals(7, PaintBlendMode.Overlay.code)
        assertEquals(23, PaintBlendMode.NormalCombine.code)

        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(meshId, levels = 2)
            scene.uv.smartProject(meshId, angleLimitRad = 0.95f, margin = 0.02f)

            scene.studio.createMaterialStack(128, 128).use { stack ->
                val fillId = stack.addFillLayer(0.6f, 0.3f, 0.2f, metallic = 0.8f, roughness = 0.35f)
                val paintId = stack.addPaintLayer()
                assertTrue(stack.renameLayer(fillId, "Steel Base"))
                assertTrue(stack.renameLayer(paintId, "Paint Coat"))
                assertTrue(stack.setLayerProps(paintId, visible = true, opacity = 0.9f, blendMode = PaintBlendMode.Overlay.code))
                assertFalse(stack.hasMask(paintId))

                assertTrue(stack.bakeMeshMaps(meshId, aoRays = 8))
                assertTrue(stack.addMaskFill(paintId, white = true))
                assertTrue(stack.hasMask(paintId))
                assertTrue(stack.addWorldNormalMask(paintId, dx = 0f, dy = 1f, dz = 0f, balance = 0.5f, contrast = 0.65f))
                assertTrue(stack.addPositionMask(paintId, axis = 1, minVal = 0f, maxVal = 0.5f, invert = true))
                assertTrue(stack.setAnchorName(fillId, "Steel Base"))

                val listed = stack.listLayers()
                val paintInfo = listed.first { it.id == paintId }
                assertEquals("Paint Coat", paintInfo.name)
                assertEquals(PaintBlendMode.Overlay.code, paintInfo.blendMode)
                assertTrue(paintInfo.hasMask, "listLayers must report active mask status for thumbnail rendering")

                val alpha = assertNotNull(generatePaintAlpha(PaintAlphaPreset.Bolts))
                assertTrue(stack.setBrushAlpha(64, 64, alpha, angleRad = 0.5f))
                val hits = stack.paint3dDab(meshId, PaintDab3dParams(paintId, cx = 0f, cy = 1f, cz = 0f, radius = 0.5f, strength = 0.9f))
                assertTrue(hits > 0, "Alpha-stamped 3D paint dab must touch texels")

                val smudgeHits = stack.paint3dSmudge(
                    meshId,
                    SmudgeDabParams(
                        layerId = paintId,
                        px = 0f,
                        py = 1f,
                        pz = 0f,
                        cx = 0.2f,
                        cy = 0.98f,
                        cz = 0f,
                        radius = 0.4f,
                        strength = 0.8f,
                        falloff = FalloffCurve.Smooth,
                    ),
                )
                assertTrue(smudgeHits > 0, "3D smudge dab must touch texels")
                stack.evaluateDirty()

                for (preset in listOf(PbrExportPreset.UnrealOrm, PbrExportPreset.UnityMaskMap, PbrExportPreset.GltfMetallicRoughness)) {
                    val png = stack.exportPackedPresetPng(preset.packCode)
                    assertTrue(png.size > 64, "${preset.label} packed PNG must be non-empty")
                    assertEquals(0x89.toByte(), png[0], "${preset.label} must start with valid PNG header")
                }
            }
        }
    }

    @Test
    fun zbrushSculptLayersMaskingPolyGroupsTopologyRakeAndAlphasWork() {
        for (preset in SculptAlphaPreset.entries.filter { it != SculptAlphaPreset.None }) {
            val stamp = assertNotNull(generateAlphaStamp(preset), "Alpha $preset must generate a 64x64 height stamp")
            assertEquals(64 * 64, stamp.size)
            assertTrue(stamp.any { it > 0.1f }, "Alpha $preset must contain non-zero relief")
        }

        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(meshId, levels = 2)
            scene.setMode(meshId, MeshMode.Sculpt)

            val layer0 = scene.sculpt.addSculptLayer(meshId, "Primary Forms")
            assertTrue(layer0 >= 0)
            scene.sculpt.beginStroke(meshId, BrushKind.Draw, 0f, 1f, 0f)
            scene.sculpt.dab(meshId, DabPoint(0f, 1f, 0f, 0f, 1f, 0f), BrushDabParams(BrushKind.Draw, radius = 0.6f, strength = 0.4f))
            scene.sculpt.endStroke(meshId)
            assertTrue(scene.sculpt.recordActiveSculptLayer(meshId))

            val layer1 = scene.sculpt.addSculptLayer(meshId, "Fine Detail")
            assertTrue(layer1 > layer0)
            assertTrue(scene.sculpt.setSculptLayerMuted(meshId, layer1, true))
            assertTrue(scene.sculpt.setSculptLayerStrength(meshId, layer0, 1.5f))
            assertTrue(scene.sculpt.evaluateSculptLayers(meshId))
            assertTrue(scene.sculpt.mergeSculptLayerDown(meshId, layer1))
            assertTrue(scene.sculpt.bakeAllSculptLayers(meshId))

            assertTrue(scene.sculpt.maskByNormal(meshId, 0f, 1f, 0f, 2f) > 0)
            assertTrue(scene.sculpt.faceSetFromMasked(meshId, newId = 2) > 0)
            scene.sculpt.maskByCavity(meshId, factor = 3f)
            scene.sculpt.maskByFaceSet(meshId, faceSetId = 2, value = 1f)
            assertTrue(scene.sculpt.meshFilter(meshId, filterKind = 2, strength = 0.25f, iterations = 2) > 0)
            assertTrue(
                scene.sculpt.topologyRake(
                    meshId,
                    TopologyRakeParams(cx = 0f, cy = 1f, cz = 0f, dx = 0.2f, dy = 0f, dz = 0f, radius = 0.6f, strength = 0.5f),
                ) > 0,
            )
        }
    }
}
