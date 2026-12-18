package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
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
import com.isycat.ditto3d.kernel.hasBakedMap
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.test.Test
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
private const val MAP_IDX_AO = 1
private const val MAP_IDX_CURVATURE = 2

class Ditto3dBakeHighPolyTest {
    @Test
    fun highPolyToLowPolyBakePopulatesAllMapsAndFlipsDirectXGreen() {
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
                        flipGreen = false,
                    ),
                )
                assertEquals(BAKE_MAP_COUNT, bakedCount, "Full high-to-low bake must populate all 8 mesh maps")
                for (i in 0 until BAKE_MAP_COUNT) {
                    assertTrue(stack.hasBakedMap(i), "Baked map index $i must be present after full bake")
                }

                val openGlNormals = readPackedNormals(stack)
                assertNonFlatNormals(openGlNormals)
                verifyDirectXGreenFlip(stack, lowId, highId, openGlNormals)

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
                        flipGreen = false,
                    ),
                )
                assertEquals(2, count)
                assertTrue(stack.hasBakedMap(MAP_IDX_TANGENT_NORMAL), "Tangent normal map should be baked")
                assertTrue(stack.hasBakedMap(MAP_IDX_AO), "AO map should be baked")
                assertFalse(stack.hasBakedMap(MAP_IDX_CURVATURE), "Curvature map should not be baked when omitted from mask")
            }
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

    private fun verifyDirectXGreenFlip(stack: DittoSceneMaterialStack, lowId: Long, highId: Long, openGlNormals: IntArray) {
        val dxCount = stack.bakeFromHighPoly(
            BakeHighPolyParams(
                lowMeshId = lowId,
                highMeshId = highId,
                cageExtrusion = CAGE_DIST,
                aoRays = AO_RAY_COUNT,
                seamDilationPx = DILATION_PX,
                mapMask = BakeMapFlags.TANGENT_NORMAL,
                flipGreen = true,
            ),
        )
        assertEquals(1, dxCount)
        val directXNormals = readPackedNormals(stack)
        var flippedChecked = 0
        for (i in openGlNormals.indices) {
            val gGl = (openGlNormals[i] ushr GREEN_SHIFT) and BYTE_MASK
            if (abs(gGl - NORMAL_NEUTRAL) <= NORMAL_DEVIATION_THRESHOLD) continue
            val gDx = (directXNormals[i] ushr GREEN_SHIFT) and BYTE_MASK
            val expected = BYTE_MASK - gGl
            assertTrue(
                abs(gDx - expected) <= GREEN_FLIP_TOLERANCE,
                "DirectX green channel must flip OpenGL $gGl -> ~$expected (got $gDx)",
            )
            flippedChecked++
        }
        assertTrue(flippedChecked > 0, "Must verify at least one tilted green normal texel flipped")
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
