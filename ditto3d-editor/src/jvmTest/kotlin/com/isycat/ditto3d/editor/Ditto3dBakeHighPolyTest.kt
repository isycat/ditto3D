package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.BakeAoOcclusion
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.kernel.BakeMatchMode
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.bakeFromHighPoly
import com.isycat.ditto3d.kernel.bakedHeightRange
import com.isycat.ditto3d.kernel.exportChannelPng
import com.isycat.ditto3d.kernel.hasBakedMap
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.setExportNormalsFlipGreen
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val BAKE_TEST_RES = 64
private const val BAKE_MAP_COUNT = 8
private const val CAGE_DIST = 0.25f
private const val AO_RAY_COUNT = 8
private const val DILATION_PX = 4
private const val NORMAL_NEUTRAL = 128
private const val NORMAL_DEVIATION_THRESHOLD = 10
private const val GREEN_FLIP_TOLERANCE = 3
private const val BYTE_MASK = 0xFF
private const val GREEN_SHIFT = 8
private const val RED_SHIFT = 16
private const val RECT_INTS = 4L
private const val MAP_IDX_TANGENT_NORMAL = 0
private const val ALPHA_SHIFT = 24
private const val SIXTEEN_BITS = 16
private const val NORMAL_CHANNEL = 4
private const val AO_CHANNEL = 6
private const val MAP_IDX_AO = 1
private const val MAP_IDX_CURVATURE = 2

class Ditto3dBakeHighPolyTest {
    @Test
    fun highPolyToLowPolyBakePopulatesAllMapsAndDirectXFlipsOnlyExports() {
        DittoScene.open().use { scene ->
            val lowId = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(lowId, levels = 1)
            scene.uv.smartProject(lowId, angleLimitRad = 0.95f, margin = 0.02f)
            val highId = createSculptedHighPoly(scene)

            scene.studio.createMaterialStack(BAKE_TEST_RES, BAKE_TEST_RES).use { stack ->
                val fillId = stack.addFillLayer(0.6f, 0.55f, 0.5f, metallic = 0.2f, roughness = 0.45f)
                val bakedCount = stack.bakeFromHighPoly(
                    BakeHighPolyParams(
                        lowMeshId = lowId,
                        highMeshId = highId,
                        cageExtrusion = CAGE_DIST,
                        aoRays = AO_RAY_COUNT,
                        seamDilationPx = DILATION_PX,
                        mapMask = BakeMapFlags.ALL,
                    ),
                )
                assertEquals(BAKE_MAP_COUNT, bakedCount, "Full high-to-low bake must populate all 8 mesh maps")
                for (i in 0 until BAKE_MAP_COUNT) {
                    assertTrue(stack.hasBakedMap(i), "Baked map index $i must be present after full bake")
                }

                val openGlNormals = readPackedNormals(stack)
                assertNonFlatNormals(openGlNormals)
                verifyDirectXChangesOnlyExportedGreen(stack, openGlNormals)

                assertEquals(0f, stack.bakedHeightRange(), "Height is baked only on request")
                val height = BakeHighPolyParams(lowMeshId = lowId, highMeshId = highId, mapMask = BakeMapFlags.HEIGHT)
                assertEquals(1, stack.bakeFromHighPoly(height))
                assertTrue(stack.bakedHeightRange() > 0f)
                assertTrue(stack.hasBakedMap(MAP_IDX_AO), "The other maps must stay")
                val exports = PbrExportPreset.StandardPbr.paintMaps(1, 1, stack.bakedHeightRange())
                val file = exports.single { it.suffix.startsWith("BakedHeight_0.") }
                val image = ImageIO.read(ByteArrayInputStream(stack.exportChannelPng(file.code)))
                assertEquals(SIXTEEN_BITS, image.colorModel.getComponentSize(0))
                assertEquals(BYTE_MASK, image.getRGB(0, 0) ushr ALPHA_SHIFT)

                assertTrue(stack.addCurvatureMask(fillId, balance = 0.5f, contrast = 0.6f))
                assertTrue(stack.addAoMask(fillId, balance = 0.5f, contrast = 0.6f))
                assertTrue(stack.evaluateDirty())
            }
        }
    }

    @Test
    fun selectiveMapMaskBakesOnlyRequestedMaps() {
        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(2.0f)
            scene.uv.smartProject(meshId, angleLimitRad = 0.95f, margin = 0.02f)

            scene.studio.createMaterialStack(BAKE_TEST_RES, BAKE_TEST_RES).use { stack ->
                stack.addFillLayer(0.5f, 0.5f, 0.5f)
                val count = stack.bakeFromHighPoly(
                    BakeHighPolyParams(
                        lowMeshId = meshId,
                        highMeshId = 0L,
                        cageExtrusion = CAGE_DIST,
                        aoRays = AO_RAY_COUNT,
                        seamDilationPx = 2,
                        mapMask = BakeMapFlags.TANGENT_NORMAL or BakeMapFlags.AO,
                    ),
                )
                assertEquals(2, count)
                assertTrue(stack.hasBakedMap(MAP_IDX_TANGENT_NORMAL), "Tangent normal map should be baked")
                assertTrue(stack.hasBakedMap(MAP_IDX_AO), "AO map should be baked")
                assertFalse(stack.hasBakedMap(MAP_IDX_CURVATURE), "Curvature map should not be baked when omitted from mask")
            }
        }
    }

    @Test
    fun matchedBakeRespectsAoSelfOcclusionWithoutContaminatingNormals() {
        DittoScene.open().use { scene ->
            val floorLow = scene.primitives.createSculptGrid(width = 2.0f, depth = 2.0f, cols = 2, rows = 2)
            scene.uv.smartProject(floorLow, angleLimitRad = 0.95f, margin = 0.02f)
            val floorHigh = scene.primitives.createSculptGrid(width = 2.2f, depth = 2.2f, cols = 4, rows = 4)
            val lidHigh = scene.primitives.createSculptGrid(width = 2.2f, depth = 2.2f, cols = 4, rows = 4)
            scene.setTransform(
                lidHigh,
                floatArrayOf(
                    1f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0.15f, 0f, 1f,
                ),
            )

            fun bakeAoCenter(occlusion: BakeAoOcclusion): Pair<Int, IntArray> =
                scene.studio.createMaterialStack(BAKE_TEST_RES, BAKE_TEST_RES).use { stack ->
                    stack.addFillLayer(0.5f, 0.5f, 0.5f)
                    val count = stack.bakeFromHighPoly(
                        BakeHighPolyParams(
                            lowMeshId = floorLow,
                            cageExtrusion = CAGE_DIST,
                            aoRays = AO_RAY_COUNT,
                            seamDilationPx = 0,
                            mapMask = BakeMapFlags.AO or BakeMapFlags.TANGENT_NORMAL,
                            highMeshIds = listOf(floorHigh),
                            occluderMeshIds = listOf(lidHigh),
                            matchMode = BakeMatchMode.BY_NAME,
                            aoOcclusion = occlusion,
                        ),
                    )
                    assertEquals(2, count)
                    assertTrue(stack.evaluateDirty())
                    val aoPng = ImageIO.read(ByteArrayInputStream(stack.exportChannelPng(AO_CHANNEL)))
                    val centerAo = (aoPng.getRGB(BAKE_TEST_RES / 2, BAKE_TEST_RES / 2) ushr RED_SHIFT) and BYTE_MASK
                    centerAo to readPackedNormals(stack)
                }

            val (alwaysAo, alwaysNormals) = bakeAoCenter(BakeAoOcclusion.ALWAYS)
            val (sameOnlyAo, sameOnlyNormals) = bakeAoCenter(BakeAoOcclusion.ONLY_SAME_NAME)
            assertTrue(alwaysAo < 90, "Sibling occluder must darken AO when Always (got $alwaysAo)")
            assertTrue(sameOnlyAo > 235, "Sibling occluder must be ignored when OnlySameName (got $sameOnlyAo)")
            assertContentEquals(alwaysNormals, sameOnlyNormals, "Sibling AO occluder must not alter tangent normals")
        }
    }

    @Test
    fun customCageMeshBoundsTransferReachAcrossFfm() {
        DittoScene.open().use { scene ->
            val lowId = scene.primitives.createSculptGrid(width = 2.0f, depth = 2.0f, cols = 2, rows = 2)
            scene.uv.smartProject(lowId, angleLimitRad = 0.95f, margin = 0.02f)
            val floorHigh = scene.primitives.createSculptGrid(width = 2.2f, depth = 2.2f, cols = 4, rows = 4)
            // Cube of size 0.9 overlaps lowId at y = 0 while placing its top face at y = +0.45.
            val roofHigh = scene.primitives.createCube(0.9f)
            val cageId = scene.primitives.createSculptGrid(width = 2.0f, depth = 2.0f, cols = 2, rows = 2)
            scene.setTransform(
                cageId,
                floatArrayOf(
                    1f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0.20f, 0f, 1f,
                ),
            )

            fun bakeHeightRange(cageMeshId: Long): Float = scene.studio.createMaterialStack(BAKE_TEST_RES, BAKE_TEST_RES).use { stack ->
                stack.addFillLayer(0.5f, 0.5f, 0.5f)
                val count = stack.bakeFromHighPoly(
                    BakeHighPolyParams(
                        lowMeshId = lowId,
                        cageExtrusion = 0.6f,
                        aoRays = AO_RAY_COUNT,
                        seamDilationPx = 0,
                        mapMask = BakeMapFlags.HEIGHT,
                        highMeshIds = listOf(floorHigh, roofHigh),
                        cageMeshId = cageMeshId,
                    ),
                )
                assertEquals(1, count)
                stack.bakedHeightRange()
            }

            val withCage = bakeHeightRange(cageId)
            val withoutCage = bakeHeightRange(0L)
            assertTrue(withoutCage > 0.35f, "Without custom cage, 0.6 extrusion must hit roof at y=0.45 (got $withoutCage)")
            assertTrue(withCage < 0.05f, "Custom cage at y=0.20 must stop below roof and hit floor at y=0 (got $withCage)")
        }
    }

    private fun createSculptedHighPoly(scene: DittoScene): Long {
        val highId = scene.primitives.createCube(2.0f)
        scene.edit.subdivideCatmullClark(highId, levels = 3)
        scene.setMode(highId, MeshMode.Sculpt)
        scene.sculpt.beginStroke(highId, BrushKind.Draw, 0f, 1f, 0f)
        scene.sculpt.dab(
            highId,
            DabPoint(0f, 1f, 0f, 0f, 1f, 0f),
            BrushDabParams(BrushKind.Draw, radius = 0.65f, strength = 0.7f),
        )
        scene.sculpt.endStroke(highId)
        return highId
    }

    private fun assertNonFlatNormals(openGlNormals: IntArray) {
        val nonFlatCount = openGlNormals.count { argb ->
            val r = (argb ushr RED_SHIFT) and BYTE_MASK
            val g = (argb ushr GREEN_SHIFT) and BYTE_MASK
            abs(r - NORMAL_NEUTRAL) > NORMAL_DEVIATION_THRESHOLD ||
                abs(g - NORMAL_NEUTRAL) > NORMAL_DEVIATION_THRESHOLD
        }
        assertTrue(
            nonFlatCount > BAKE_TEST_RES,
            "High-poly sculpted relief must produce non-flat tangent normals (got $nonFlatCount)",
        )
    }

    private fun verifyDirectXChangesOnlyExportedGreen(stack: DittoSceneMaterialStack, shownNormals: IntArray) {
        fun exported(directX: Boolean): BufferedImage {
            stack.setExportNormalsFlipGreen(directX)
            return ImageIO.read(ByteArrayInputStream(stack.exportChannelPng(NORMAL_CHANNEL)))
        }
        val openGl = exported(directX = false)
        val directX = exported(directX = true)
        var tilted = 0
        for (y in 0 until openGl.height) {
            for (x in 0 until openGl.width) {
                val gl = (openGl.getRGB(x, y) ushr GREEN_SHIFT) and BYTE_MASK
                val dx = (directX.getRGB(x, y) ushr GREEN_SHIFT) and BYTE_MASK
                assertTrue(abs(gl + dx - BYTE_MASK) <= GREEN_FLIP_TOLERANCE, "OpenGL $gl and DirectX $dx must be opposite")
                if (abs(gl - NORMAL_NEUTRAL) > NORMAL_DEVIATION_THRESHOLD) tilted++
            }
        }
        assertTrue(tilted > 0, "Must verify at least one tilted normal")
        assertContentEquals(shownNormals, readPackedNormals(stack), "The viewport must not change")
    }

    private fun readPackedNormals(stack: DittoSceneMaterialStack): IntArray {
        val pixels = stack.width * stack.height
        return Arena.ofConfined().use { arena ->
            val baseSeg = arena.allocate(ValueLayout.JAVA_INT, pixels.toLong())
            val aormSeg = arena.allocate(ValueLayout.JAVA_INT, pixels.toLong())
            val normalSeg = arena.allocate(ValueLayout.JAVA_INT, pixels.toLong())
            val emissiveSeg = arena.allocate(ValueLayout.JAVA_INT, pixels.toLong())
            val rectSeg = arena.allocate(ValueLayout.JAVA_INT, RECT_INTS)
            val dirty = stack.packDirtyPbr(
                DirtyPbrPackTargets(baseSeg, aormSeg, normalSeg, emissiveSeg, rectSeg),
                pixelCap = pixels,
                fullRepack = true,
            )
            assertNotNull(dirty, "packDirtyPbr must produce packed output after bake")
            normalSeg.toArray(ValueLayout.JAVA_INT)
        }
    }
}
