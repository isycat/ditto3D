package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.core.PolygonFillModeKind
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.core.brushes.drawTip
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DirtyTilePackArgs
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.LayerUvTransformParams
import com.isycat.ditto3d.kernel.MaskDab3dParams
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.PACK_CH_BASE
import com.isycat.ditto3d.kernel.Paint2dUdimDabParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.SmudgeDabParams
import com.isycat.ditto3d.kernel.TopologyRakeParams
import com.isycat.ditto3d.kernel.addFaceGroupMask
import com.isycat.ditto3d.kernel.addMaskFill
import com.isycat.ditto3d.kernel.addPositionMask
import com.isycat.ditto3d.kernel.addSculptLayer
import com.isycat.ditto3d.kernel.addWorldNormalMask
import com.isycat.ditto3d.kernel.assignFaceGroupFromSelection
import com.isycat.ditto3d.kernel.bakeAllSculptLayers
import com.isycat.ditto3d.kernel.beginPaintStroke
import com.isycat.ditto3d.kernel.detectUdimGrid
import com.isycat.ditto3d.kernel.displaceMesh
import com.isycat.ditto3d.kernel.endPaintStroke
import com.isycat.ditto3d.kernel.evaluateSculptLayers
import com.isycat.ditto3d.kernel.exportPackedPresetPng
import com.isycat.ditto3d.kernel.exportUdimTilePng
import com.isycat.ditto3d.kernel.faceSetFromMasked
import com.isycat.ditto3d.kernel.hasMask
import com.isycat.ditto3d.kernel.listFaceGroups
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.maskByCavity
import com.isycat.ditto3d.kernel.maskByFaceSet
import com.isycat.ditto3d.kernel.maskByNormal
import com.isycat.ditto3d.kernel.mergeSculptLayerDown
import com.isycat.ditto3d.kernel.meshFilter
import com.isycat.ditto3d.kernel.moveSculptLayer
import com.isycat.ditto3d.kernel.packDirtyPbrTiles
import com.isycat.ditto3d.kernel.paint2dUdimDab
import com.isycat.ditto3d.kernel.paint3dDab
import com.isycat.ditto3d.kernel.paint3dMaterialDab
import com.isycat.ditto3d.kernel.paint3dMaterialRibbon
import com.isycat.ditto3d.kernel.paint3dSmudge
import com.isycat.ditto3d.kernel.paintMask3dDab
import com.isycat.ditto3d.kernel.polygonFill3d
import com.isycat.ditto3d.kernel.recordActiveSculptLayer
import com.isycat.ditto3d.kernel.removeSculptLayer
import com.isycat.ditto3d.kernel.renameLayer
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.selectCircleNdc
import com.isycat.ditto3d.kernel.selectFaceGroup
import com.isycat.ditto3d.kernel.selectLassoNdc
import com.isycat.ditto3d.kernel.setActiveFaceGroup
import com.isycat.ditto3d.kernel.setActiveSculptLayer
import com.isycat.ditto3d.kernel.setAnchorName
import com.isycat.ditto3d.kernel.setBrushAlpha
import com.isycat.ditto3d.kernel.setBrushEmissive
import com.isycat.ditto3d.kernel.setBrushFrontFace
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.setLayerUvTransform
import com.isycat.ditto3d.kernel.setSculptLayerMuted
import com.isycat.ditto3d.kernel.setSculptLayerStrength
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.kernel.topologyRake
import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import kotlin.math.abs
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

                val alpha = assertNotNull(drawTip(PaintAlphaPreset.Bolts, size = 64))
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
            val layer2 = scene.sculpt.addSculptLayer(meshId, "Temp Layer")
            assertTrue(layer2 > layer1)
            assertTrue(scene.sculpt.moveSculptLayer(meshId, layer2, layer0))
            assertTrue(scene.sculpt.setActiveSculptLayer(meshId, layer1))
            assertTrue(scene.sculpt.removeSculptLayer(meshId, layer0))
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
            val rake = TopologyRakeParams(cx = 0f, cy = 1f, cz = 0f, dx = 0.2f, dy = 0f, dz = 0f, radius = 0.6f, strength = 0.5f)
            assertEquals(0, scene.sculpt.topologyRake(meshId, rake), "a full mask holds everything under the rake")
            scene.sculpt.maskByFaceSet(meshId, faceSetId = 2, value = 0f)
            assertTrue(scene.sculpt.topologyRake(meshId, rake) > 0)
        }
    }

    @Test
    fun exactSelectThroughAndFaceGroupsWork() {
        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(meshId, levels = 2)
            val idMat = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f,
            )
            scene.setMode(meshId, MeshMode.Edit)
            val boxXray = scene.edit.selectBoxNdc(
                meshId,
                BoxSelectQuery(idMat, SelectionDomain.Face, -1.5f, -1.5f, 1.5f, 1.5f, SelectionOp.Replace, xray = true),
            )
            val boxFront = scene.edit.selectBoxNdc(
                meshId,
                BoxSelectQuery(idMat, SelectionDomain.Face, -1.5f, -1.5f, 1.5f, 1.5f, SelectionOp.Replace, xray = false),
            )
            assertTrue(boxXray > boxFront && boxFront > 0, "Select-through must include occluded back faces ($boxXray > $boxFront)")
            val circleXray = scene.edit.selectCircleNdc(
                meshId,
                CircleSelectQuery(idMat, SelectionDomain.Face, 0f, 0f, 2f, 1f, SelectionOp.Replace, xray = true),
            )
            assertEquals(boxXray, circleXray)
            val lassoXray = scene.edit.selectLassoNdc(
                meshId,
                LassoSelectQuery(
                    idMat,
                    SelectionDomain.Face,
                    floatArrayOf(-1.5f, -1.5f, 1.5f, -1.5f, 1.5f, 1.5f, -1.5f, 1.5f),
                    SelectionOp.Replace,
                    xray = true,
                ),
            )
            assertEquals(boxXray, lassoXray)

            val topFaces = scene.edit.selectBoxNdc(
                meshId,
                BoxSelectQuery(idMat, SelectionDomain.Face, -1.5f, 0.1f, 1.5f, 1.5f, SelectionOp.Replace, xray = true),
            )
            val (gid, assigned) = scene.assignFaceGroupFromSelection(meshId, groupId = 0)
            assertTrue(gid >= 1 && assigned == topFaces)
            val groups = scene.listFaceGroups(meshId)
            assertEquals(2, groups.size)
            assertEquals(assigned, scene.selectFaceGroup(meshId, gid))
        }
    }

    @Test
    fun udimSeamlessBlendingDisplacement2dPaintAndStrokeReprojectWork() {
        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(meshId, levels = 2)
            scene.uv.smartProject(meshId, angleLimitRad = 0.95f, margin = 0.02f)
            assertTrue(scene.uv.packUdim(meshId, tileCount = 2, margin = 0.02f) >= 2)
            val (cols, rows) = scene.detectUdimGrid(meshId)
            assertEquals(2, cols)
            assertEquals(1, rows)

            scene.setMode(meshId, MeshMode.Edit)
            val idMat = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
            scene.edit.selectBoxNdc(
                meshId,
                BoxSelectQuery(idMat, SelectionDomain.Face, -1.5f, 0.1f, 1.5f, 1.5f, SelectionOp.Replace, xray = true),
            )
            val (gid, _) = scene.assignFaceGroupFromSelection(meshId, groupId = 0)

            scene.studio.createMaterialStackUdim(128, 128, cols, rows).use { stack ->
                assertTrue(stack.bakeMeshMaps(meshId, aoRays = 8))
                val f0 = stack.addFillLayer(0.6f, 0.6f, 0.6f, metallic = 0f, roughness = 0.5f)
                val f1 = stack.addFillLayer(0.9f, 0.2f, 0.1f, metallic = 0.3f, roughness = 0.3f)
                assertTrue(f0 > 0 && f1 > f0)
                val uvCfg = LayerUvTransformParams(f1, FillProjectionKind.Triplanar.code, 3f, 0.1f, -0.1f, 0.4f, 4f, 0.2f)
                assertTrue(stack.setLayerUvTransform(uvCfg))
                assertTrue(stack.addFaceGroupMask(f1, gid, featherPx = 2f))
                assertTrue(stack.setSeamBlendPx(3))
                val pl = stack.addPaintLayer()
                assertTrue(stack.setActiveFaceGroup(gid))
                val polyDab = PaintDab3dParams(pl, cx = 0f, cy = 1f, cz = 0f, r = 0.1f, g = 0.8f, b = 0.2f)
                assertTrue(stack.polygonFill3d(meshId, seedTri = 0, p = polyDab, fillMode = PolygonFillModeKind.FaceGroup.code) > 0)
                val dab2d = Paint2dUdimDabParams(pl, 1.5f, 0.5f, 0x1F, 0.2f, 0.4f, 0.9f, 0f, 0.4f, 0.7f, 0.08f, 0.9f)
                assertTrue(stack.paint2dUdimDab(dab2d) > 0)
                assertTrue(stack.beginPaintStroke(pl))
                val dab3d = MaterialDab3dParams(
                    PaintDab3dParams(pl, cx = 0f, cy = 1f, cz = 0f, height = 0.9f, radius = 0.6f, strength = 0.9f),
                )
                assertTrue(stack.paint3dMaterialDab(meshId, dab3d) > 0)
                assertTrue(stack.endPaintStroke())
                assertEquals(1, stack.strokeCount())
                assertTrue(stack.reprojectStrokes(ReprojectStrokesParams(meshId, 256, 256, cols, rows)) >= 1)
                assertEquals(512, stack.width)
                assertEquals(256, stack.height)
                assertTrue(stack.exportUdimTilePng(0, tileU = 0, tileV = 0).size > 64)
                assertTrue(stack.exportUdimTilePng(0, tileU = 1, tileV = 0).size > 64)
                assertTrue(scene.displaceMesh(meshId, listOf(stack), strength = 0.1f, midlevel = 0.5f) > 0)
            }
        }
    }

    @Test
    fun emissiveFillAndBrushPaintingCompositeWork() {
        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(2.0f)
            scene.uv.smartProject(meshId, angleLimitRad = 0.95f, margin = 0.02f)
            scene.studio.createMaterialStackUdim(128, 128, 1, 1).use { stack ->
                val f0 = stack.addFillLayer(0.6f, 0.6f, 0.6f, metallic = 0f, roughness = 0.5f)
                val emFill = FillValuesParams(
                    f0,
                    r = 0.6f,
                    g = 0.6f,
                    b = 0.6f,
                    metallic = 0f,
                    roughness = 0.5f,
                    emissiveR = 0.2f,
                    emissiveG = 0.9f,
                    emissiveB = 1.0f,
                )
                assertTrue(stack.setFillValues(emFill))
                stack.evaluateDirty()
                val fillEm = stack.packChannelRgba8(channelId = 5, srgb = true)
                assertTrue(
                    fillEm.indices.step(4).any { i -> (fillEm[i + 2].toInt() and 0xFF) > 180 },
                    "Fill layer emissive must composite immediately without toggling channel mask",
                )
                assertTrue(stack.setFillValues(FillValuesParams(f0, r = 0.6f, g = 0.6f, b = 0.6f, metallic = 0f, roughness = 0.5f)))
                val pl = stack.addPaintLayer()
                assertTrue(stack.setBrushEmissive(1f, 0.5f, 0.1f))
                val dab = MaterialDab3dParams(
                    PaintDab3dParams(pl, cx = 0f, cy = 1f, cz = 0f, radius = 0.6f, strength = 0.9f, channelMask = 0x4F),
                )
                assertTrue(stack.paint3dMaterialDab(meshId, dab) > 0)
                stack.evaluateDirty()
                val brushEm = stack.packChannelRgba8(channelId = 5, srgb = true)
                assertTrue(
                    brushEm.indices.step(4).any { i -> (brushEm[i].toInt() and 0xFF) > 10 },
                    "Emissive brush dab must paint non-black emissive pixels",
                )
            }
        }
    }

    @Test
    fun uvSphereHasUnwrappedSeamUvsAndMaskPaintHonorsFrontFaceAndFullInit() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createUvSphere(radius = 1.0f, segments = 24, rings = 16)
            val uvOverlay = scene.surface.syncUvOverlay(sphereId)
            assertTrue(uvOverlay.edgeCount > 0, "UV sphere must have corner UVs")
            for (e in 0 until uvOverlay.edgeCount) {
                val u0 = uvOverlay.uvEdgePairs.getAtIndex(ValueLayout.JAVA_FLOAT, e.toLong() * 4L)
                val u1 = uvOverlay.uvEdgePairs.getAtIndex(ValueLayout.JAVA_FLOAT, e.toLong() * 4L + 2L)
                val du = abs(u0 - u1)
                assertTrue(du <= 0.5f, "UV sphere seam edge must not wrap backward across [0..1] (du=$du)")
            }
            scene.studio.createMaterialStackUdim(128, 128, 1, 1).use { stack ->
                stack.addFillLayer(1f, 1f, 1f, metallic = 0f, roughness = 0.5f)
                val purple = stack.addFillLayer(0.5f, 0.1f, 0.9f, metallic = 0f, roughness = 0.5f)
                stack.evaluateDirty()
                assertTrue(stack.setBrushFrontFace(enabled = true, nx = 0f, ny = 0f, nz = 1f))
                val hits = stack.paintMask3dDab(
                    sphereId,
                    MaskDab3dParams(
                        purple,
                        cx = 0f,
                        cy = 0f,
                        cz = 1f,
                        targetValue = 1f,
                        radius = 0.45f,
                        strength = 1f,
                        falloff = FalloffCurve.Smooth,
                        symmetryMask = 0,
                    ),
                )
                assertTrue(hits > 0)
                stack.evaluateDirty()
                val basePixels = stack.packChannelRgba8(channelId = 0, srgb = true)
                val whiteCount = basePixels.indices.step(4).count { i ->
                    (basePixels[i].toInt() and 0xFF) > 230 &&
                        (basePixels[i + 1].toInt() and 0xFF) > 230 &&
                        (basePixels[i + 2].toInt() and 0xFF) > 230
                }
                val purpleCount = basePixels.indices.step(4).count { i ->
                    (basePixels[i + 2].toInt() and 0xFF) > 170 && (basePixels[i + 1].toInt() and 0xFF) < 150
                }
                assertTrue(
                    whiteCount > 2000 && purpleCount > 50,
                    "Mask init must clear untouched area to white ($whiteCount) and reveal dab ($purpleCount)",
                )
            }
        }
    }

    @Test
    fun tiledRibbonPaintingEmitsSparseRectsAndSelectiveChannelMask() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createUvSphere(radius = 1.0f, segments = 32, rings = 20)
            scene.studio.createMaterialStackUdim(1024, 1024, 1, 1).use { stack ->
                stack.addFillLayer(0.8f, 0.8f, 0.8f, metallic = 0f, roughness = 0.5f)
                val pl = stack.addPaintLayer()
                stack.evaluateDirty()
                verifySparseRibbonPacking(sphereId, stack, pl)
            }
        }
    }

    private fun verifySparseRibbonPacking(sphereId: Long, stack: DittoSceneMaterialStack, pl: Int) {
        Arena.ofConfined().use { arena ->
            val px = 1024 * 1024
            val targets = DirtyPbrPackTargets(
                baseArgbSeg = arena.allocate(ValueLayout.JAVA_INT, px.toLong()),
                aormArgbSeg = arena.allocate(ValueLayout.JAVA_INT, px.toLong()),
                normalArgbSeg = arena.allocate(ValueLayout.JAVA_INT, px.toLong()),
                emissiveArgbSeg = arena.allocate(ValueLayout.JAVA_INT, px.toLong()),
                rectSeg = arena.allocate(ValueLayout.JAVA_INT, 4L),
            )
            val rectsSeg = arena.allocate(ValueLayout.JAVA_INT, 64L * 4L)
            val chSeg = arena.allocate(ValueLayout.JAVA_INT, 1L)
            val initPack = stack.packDirtyPbrTiles(DirtyTilePackArgs(targets, rectsSeg, 64, chSeg, px, fullRepack = true))
            assertEquals(1, initPack.rectCount)
            val ptsSeg = arena.allocate(ValueLayout.JAVA_FLOAT, 12L * 3L)
            for (i in 0 until 12) {
                val y = -0.28f + 0.05f * i
                val x = 0.90f
                val z = kotlin.math.sqrt((1f - x * x - y * y).coerceAtLeast(0.01f))
                ptsSeg.setAtIndex(ValueLayout.JAVA_FLOAT, i.toLong() * 3L, x)
                ptsSeg.setAtIndex(ValueLayout.JAVA_FLOAT, i.toLong() * 3L + 1L, y)
                ptsSeg.setAtIndex(ValueLayout.JAVA_FLOAT, i.toLong() * 3L + 2L, z)
            }
            val dab = PaintDab3dParams(
                pl,
                cx = 0f,
                cy = 0f,
                cz = 0f,
                channelMask = 1,
                r = 0.9f,
                g = 0.1f,
                b = 0.2f,
                radius = 0.18f,
                strength = 0.8f,
                symmetryMask = 1,
            )
            assertTrue(stack.paint3dMaterialRibbon(sphereId, ptsSeg, 12, MaterialDab3dParams(dab)) > 0)
            val packed = stack.packDirtyPbrTiles(DirtyTilePackArgs(targets, rectsSeg, 64, chSeg, px, fullRepack = false))
            assertTrue(packed.rectCount >= 2, "Symmetry ribbon must emit disjoint tile strips (${packed.rectCount})")
            assertEquals(PACK_CH_BASE, packed.channelMask, "Color-only stroke must pack ONLY BaseColor")
            val packedPx = (0 until packed.rectCount).sumOf { i ->
                packed.rectsXywh[i * 4 + 2] * packed.rectsXywh[i * 4 + 3]
            }
            assertTrue(packedPx < px / 4, "Sparse tile packing must touch <25% of 1024x1024 (got $packedPx / $px)")
        }
    }
}
