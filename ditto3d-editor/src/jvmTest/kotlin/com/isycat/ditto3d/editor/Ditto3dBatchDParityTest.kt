package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.CameraMatrices
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PolygonFillModeKind
import com.isycat.ditto3d.core.ProjectSettingsState
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.SymmetryKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Ditto3dBatchDParityTest {
    @Test
    fun orthographicProjectionUsesSymmetricNearFarSoCloseMeshesNeverClip() {
        val cam = OrbitCamera(distance = 0.6f, projection = ProjectionMode.Orthographic, nearPlane = 0.01f, farPlane = 100f)
        val proj = CameraMatrices.projectionMatrix(cam, aspect = 1.5f)
        // For symmetric ortho [-f, +f], m[14] == -(f + (-f)) / (f - (-f)) == 0.0.
        assertTrue(abs(proj[14]) < 1e-4f, "Ortho Z translation must be centered (0), got ${proj[14]}")
    }

    @Test
    fun perspectiveProjectionAdaptsNearPlaneDownWhenZoomedClose() {
        val cam = OrbitCamera(distance = 0.25f, projection = ProjectionMode.Perspective, nearPlane = 0.5f, farPlane = 100f)
        val proj = CameraMatrices.projectionMatrix(cam, aspect = 1.0f)
        // Reconstruct near from OpenGL projection matrix: near = m[14] / (m[10] - 1).
        val near = proj[14] / (proj[10] - 1f)
        assertTrue(near in 0.0005f..0.005f, "Close perspective near plane must shrink smoothly, got $near")
    }

    @Test
    fun symmetryDefaultsToPlanarWithZeroRadialCount() {
        val sym = SymmetrySettings()
        assertEquals(SymmetryKind.Planar, sym.kind)
        assertEquals(0, sym.radialCount)
        assertEquals(1, sym.effectiveRadialCount)

        val radial = sym.copy(kind = SymmetryKind.Radial, radialCount = 6)
        assertEquals(6, radial.effectiveRadialCount)
    }

    @Test
    fun lengthUnitDefaultsToCentimetersAndSupportsPerDocumentOverride() {
        assertEquals(LengthUnit.Centimeters, ViewportPreferencesState().lengthUnit)
        assertEquals(
            listOf(LengthUnit.Millimeters, LengthUnit.Centimeters, LengthUnit.Meters, LengthUnit.Kilometers),
            LengthUnit.METRIC_OPTIONS,
        )
        val settings = ProjectSettingsState(lengthUnitOverride = LengthUnit.Millimeters)
        assertEquals(LengthUnit.Millimeters, settings.lengthUnitOverride)
    }

    @Test
    fun polygonFillDefaultsToSingleFaceRatherThanWholeModel() {
        assertEquals(PolygonFillModeKind.Face, PaintBrushState().polygonFillMode)
    }

    @Test
    fun tgaGrayscaleDecoderAndWebpEncoderRoundtripCleanly() {
        // Minimal 2x2 uncompressed top-origin 8-bit grayscale TGA.
        val tga = byteArrayOf(
            0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            2, 0, 2, 0, 8, 0x20,
            0, 128.toByte(), 255.toByte(), 64,
        )
        val decoded = Ditto3dImageCodec.decodeTgaGrayscale(tga)
        assertNotNull(decoded)
        assertEquals(2, decoded.first)
        assertEquals(2, decoded.second)
        assertEquals(0f, decoded.third[0], 0.01f)
        assertEquals(1f, decoded.third[2], 0.01f)

        val tex = Texture2D(4, 4, IntArray(16) { 0xFF336699.toInt() })
        val webp = Ditto3dImageCodec.encodeTextureToWebp(tex)
        assertNotNull(webp)
        assertTrue(webp.size > 16, "Encoded WebP bytes must be non-empty")
        assertEquals('R'.code.toByte(), webp[0])
        assertEquals('I'.code.toByte(), webp[1])
        assertEquals('F'.code.toByte(), webp[2])
        assertEquals('F'.code.toByte(), webp[3])
    }

    @Test
    fun boneRaySegmentDistancePicksDirectBoneHit() {
        val dHit = Ditto3dRigWeightOps.rayToSegmentDistance(
            rayOrigin = Vec3(0f, 0.5f, 3f),
            rayDir = Vec3(0f, 0f, -1f),
            a = Vec3(0f, 0f, 0f),
            b = Vec3(0f, 1f, 0f),
        )
        val dMiss = Ditto3dRigWeightOps.rayToSegmentDistance(
            rayOrigin = Vec3(2f, 0.5f, 3f),
            rayDir = Vec3(0f, 0f, -1f),
            a = Vec3(0f, 0f, 0f),
            b = Vec3(0f, 1f, 0f),
        )
        assertTrue(dHit < 1e-4f, "Direct ray through bone midpoint must have ~0 distance, got $dHit")
        assertTrue(dMiss > 1.9f, "Off-axis ray must stay ~2.0 units away, got $dMiss")
    }
}
