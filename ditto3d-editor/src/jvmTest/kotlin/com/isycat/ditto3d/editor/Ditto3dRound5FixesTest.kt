package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.toPixelMap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.viewport.GpuViewportRenderer
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Ditto3dRound5FixesTest {
    @Test
    fun documentTypeRegisters3mfAndStlForOpenAndImport() {
        val type = Ditto3dDocumentType()
        assertTrue("3mf" in type.imports, "3mf must be registered in Ditto3dDocumentType.imports")
        assertTrue("stl" in type.imports, "stl must be registered in Ditto3dDocumentType.imports")
    }

    @Test
    fun importBinaryAndAsciiStlRoundtrip() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(size = 2.0f)
            val binaryStl = scene.interchange.exportStl(cubeId)
            assertTrue(binaryStl.size >= 84 + 12 * 50, "Binary STL export must contain 12 triangles")

            val importedBinId = scene.interchange.importBytes("stl", binaryStl)
            assertTrue(importedBinId > 0L, "Binary STL import must return a valid mesh id")
            val binView = scene.surface.syncSurfaceRenderView(importedBinId)
            assertEquals(12, binView.triCount, "Imported binary STL cube must preserve all 12 triangles")

            val asciiStl = """
                solid test_tri
                  facet normal 0 0 1
                    outer loop
                      vertex 0 0 0
                      vertex 1 0 0
                      vertex 0 1 0
                    endloop
                  endfacet
                  facet normal 0 0 1
                    outer loop
                      vertex 1 0 0
                      vertex 1 1 0
                      vertex 0 1 0
                    endloop
                  endfacet
                endsolid test_tri
            """.trimIndent().toByteArray(Charsets.UTF_8)
            val importedAsciiId = scene.interchange.importBytes("stl", asciiStl)
            assertTrue(importedAsciiId > 0L, "ASCII STL import must return a valid mesh id")
            val asciiView = scene.surface.syncSurfaceRenderView(importedAsciiId)
            assertEquals(2, asciiView.triCount, "Imported ASCII STL quad must have 2 triangles")
        }
    }

    @Test
    fun import3mfArchiveParsesObjectsComponentsTransformsAndUnits() {
        val modelXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02">
              <resources>
                <object id="1" name="Bracket" type="model">
                  <mesh>
                    <vertices>
                      <vertex x="0" y="0" z="0" />
                      <vertex x="100" y="0" z="0" />
                      <vertex x="100" y="100" z="0" />
                      <vertex x="0" y="100" z="0" />
                    </vertices>
                    <triangles>
                      <triangle v1="0" v2="1" v3="2" />
                      <triangle v1="0" v2="2" v3="3" />
                    </triangles>
                  </mesh>
                </object>
                <object id="2" name="Assembly" type="model">
                  <components>
                    <component objectid="1" transform="1 0 0 0 1 0 0 0 1 20 0 50" />
                  </components>
                </object>
              </resources>
              <build>
                <item objectid="2" />
              </build>
            </model>
        """.trimIndent()
        val zipBytes = ByteArrayOutputStream().use { bos ->
            ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(ZipEntry("3D/3dmodel.model"))
                zos.write(modelXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            bos.toByteArray()
        }

        val parsed = ThreeMfImporter.parse("Part", zipBytes)
        assertEquals(1, parsed.size, "Expected 1 mesh emitted from component build item")
        assertEquals("Bracket", parsed[0].name)
        assertEquals(6, parsed[0].triIndices.size, "Expected 2 triangles (6 indices)")
        // Vertex (0, 0, 0) translated by (20, 0, 50) mm -> (0.02, 0.05, 0.0) m in Y-up.
        assertEquals(0.02f, parsed[0].positionsXyz[0], 1e-4f)
        assertEquals(0.05f, parsed[0].positionsXyz[1], 1e-4f)
        assertEquals(0.0f, parsed[0].positionsXyz[2], 1e-4f)
    }

    @Test
    fun dynamicDetailIsRestrictedToTopologyRefiningBrushes() {
        assertTrue(supportsDynamicDetail(BrushKind.Draw))
        assertTrue(supportsDynamicDetail(BrushKind.Clay))
        assertTrue(supportsDynamicDetail(BrushKind.Smooth))
        assertTrue(supportsDynamicDetail(BrushKind.Simplify))
        assertFalse(supportsDynamicDetail(BrushKind.Grab))
        assertFalse(supportsDynamicDetail(BrushKind.Elastic))
        assertFalse(supportsDynamicDetail(BrushKind.Pose))
        assertFalse(supportsDynamicDetail(BrushKind.Twist))
        assertFalse(supportsDynamicDetail(BrushKind.Mask))
        assertFalse(supportsDynamicDetail(BrushKind.Layer))
        assertFalse(supportsDynamicDetail(BrushKind.SlideRelax))
        assertFalse(supportsDynamicDetail(BrushKind.Cloth))
    }

    @Test
    fun openPbrSolidBlackFullRoughnessNeverBrightensOnBottom() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createUvSphere()
            val srv = scene.surface.syncSurfaceRenderView(sphereId)
            val blackTex = Texture2D(16, 16, IntArray(256) { 0xFF00_0000.toInt() })
            // AORM packing: R=AO (255), G=Roughness (255 -> 1.0), B=Metallic (0 -> 0.0).
            val fullRoughTex = Texture2D(16, 16, IntArray(256) { 0xFFFF_FF00.toInt() })
            val pbr = PbrTextureSet(baseColor = blackTex, aorm = fullRoughTex)
            GpuViewportRenderer().use { gpu ->
                val meshInput = RenderMeshInput(
                    id = sphereId,
                    surfaceView = srv,
                    selected = false,
                    materialTextures = listOf(pbr),
                )
                val size = 256
                val topCam = OrbitCamera(target = Vec3.ZERO, distance = 2.8f, yawRad = 0f, pitchRad = 1.15f)
                val botCam = OrbitCamera(target = Vec3.ZERO, distance = 2.8f, yawRad = 0f, pitchRad = -1.15f)
                val topPx = gpu.renderToImageBitmap(
                    ViewportRenderRequest(
                        width = size,
                        height = size,
                        camera = topCam,
                        meshes = listOf(meshInput),
                        shading = ShadingMode.StudioPbr,
                        showGrid = false,
                    ),
                ).toPixelMap()
                val botPx = gpu.renderToImageBitmap(
                    ViewportRenderRequest(
                        width = size,
                        height = size,
                        camera = botCam,
                        meshes = listOf(meshInput),
                        shading = ShadingMode.StudioPbr,
                        showGrid = false,
                    ),
                ).toPixelMap()
                val topLuma = centerPatchLuma(topPx, size)
                val botLuma = centerPatchLuma(botPx, size)
                val botMax = centerPatchMaxChannel(botPx, size)
                assertTrue(
                    topLuma >= botLuma,
                    "OpenPBR black full-roughness sphere must not be brighter on bottom (top=$topLuma, bottom=$botLuma)",
                )
                assertTrue(
                    botMax <= 18,
                    "OpenPBR black full-roughness bottom should stay dark without retroreflective glare (botMax=$botMax)",
                )
            }
        }
    }

    private fun centerPatchLuma(px: androidx.compose.ui.graphics.PixelMap, size: Int): Double {
        var sum = 0.0
        var count = 0
        for (y in size / 2 - 16 until size / 2 + 16) {
            for (x in size / 2 - 16 until size / 2 + 16) {
                val c = px[x, y]
                sum += 0.2126 * c.red + 0.7152 * c.green + 0.0722 * c.blue
                count++
            }
        }
        return (sum / count) * 255.0
    }

    private fun centerPatchMaxChannel(px: androidx.compose.ui.graphics.PixelMap, size: Int): Int {
        var peak = 0
        for (y in size / 2 - 16 until size / 2 + 16) {
            for (x in size / 2 - 16 until size / 2 + 16) {
                val c = px[x, y]
                val m = maxOf((c.red * 255f).toInt(), (c.green * 255f).toInt(), (c.blue * 255f).toInt())
                if (m > peak) peak = m
            }
        }
        return peak
    }
}
