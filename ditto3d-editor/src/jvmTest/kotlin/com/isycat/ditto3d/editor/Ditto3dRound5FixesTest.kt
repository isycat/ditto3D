package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.toPixelMap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.exchange.ThreeMfColorDecoder
import com.isycat.ditto3d.core.exchange.ThreeMfImporter
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.transformSelectedMat4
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
    fun threeMfColorDecoderParsesBambuPaintColorAndStandardColorGroup() {
        assertEquals(1, ThreeMfColorDecoder.decodePaintColorExtruder("4", defaultExtruder = 1))
        assertEquals(2, ThreeMfColorDecoder.decodePaintColorExtruder("8", defaultExtruder = 1))
        assertEquals(3, ThreeMfColorDecoder.decodePaintColorExtruder("0C", defaultExtruder = 1))
        assertEquals(10, ThreeMfColorDecoder.decodePaintColorExtruder("7C", defaultExtruder = 1))
        assertEquals(3, ThreeMfColorDecoder.decodePaintColorExtruder("0C0C0C40C10C0C30C3", defaultExtruder = 1))

        val parsed = ThreeMfImporter.parse("Fallback", buildPainted3mfZip())
        assertEquals(1, parsed.size)
        assertEquals("Pumpkin", parsed[0].name, "Model settings display name should override numeric fallback")
        val colors = requireNotNull(parsed[0].vertexColorsRgba) { "3MF painted mesh must populate vertexColorsRgba" }
        assertEquals(6 * 4, colors.size)
        // Triangle 0 uses paint_color="0C" -> extruder 3 -> #482960 (purple).
        assertEquals(0x48 / 255f, colors[0], 0.01f)
        assertEquals(0x29 / 255f, colors[1], 0.01f)
        assertEquals(0x60 / 255f, colors[2], 0.01f)
        assertEquals(1f, colors[3], 1e-4f)
        // Triangle 1 uses m:colorgroup #1122EE (blue).
        assertEquals(0x11 / 255f, colors[3 * 4], 0.01f)
        assertEquals(0x22 / 255f, colors[3 * 4 + 1], 0.01f)
        assertEquals(0xEE / 255f, colors[3 * 4 + 2], 0.01f)
    }

    @Test
    fun orbitFallbackOverEmptySpacePicksModelNearPointerOverOrigin() {
        val cam = OrbitCamera(target = Vec3(1.5f, 0f, 0f), distance = 10f, yawRad = 0f, pitchRad = 0f)
        val modelObj = com.isycat.ditto3d.core.SceneObjectInfo(
            id = 1L,
            name = "OffsetMesh",
            bounds = com.isycat.ditto3d.core.BoundingBox(Vec3(2.5f, -0.5f, -0.5f), Vec3(3.5f, 0.5f, 0.5f)),
        )
        val w = 1000
        val h = 1000
        // Origin (0,0,0) is in view on the left; pointer is just beside the offset model on the right.
        val besideModel = resolveNearestOrOriginPivot(cam, listOf(modelObj), ViewportPointerPos(0.72f, 0.5f, w, h))
        assertTrue(besideModel != null && besideModel.x >= 2.4f, "Orbit beside model must pivot on model, got $besideModel")
        // Pointer just beside the world origin on the left must pick the origin.
        val besideOrigin = resolveNearestOrOriginPivot(cam, listOf(modelObj), ViewportPointerPos(0.30f, 0.5f, w, h))
        assertEquals(Vec3.ZERO, besideOrigin, "Orbit beside origin when model is farther must pivot on origin")
    }

    @Test
    fun wholeMeshScaleAndTransformDragWorkInObjectModeWithoutTopology() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createCube(size = 2.0f)
            val s0 = scene.surface.syncSurfaceRenderView(id)
            assertEquals(2.0f, s0.boundsMax[0] - s0.boundsMin[0], 1e-3f)

            // Direct whole-mesh scale via transformSelectedMat4 without MeshMode.Edit.
            val scale2 = scaleAroundPivotMat4(Vec3.ZERO, 2f, 3f, 1.5f)
            val moved = scene.edit.transformSelectedMat4(id, scale2)
            assertTrue(moved > 0, "Whole-mesh scale must transform all vertices")
            val s1 = scene.surface.syncSurfaceRenderView(id)
            assertEquals(4.0f, s1.boundsMax[0] - s1.boundsMin[0], 1e-3f)
            assertEquals(6.0f, s1.boundsMax[1] - s1.boundsMin[1], 1e-3f)
            assertEquals(3.0f, s1.boundsMax[2] - s1.boundsMin[2], 1e-3f)

            // Interactive gizmo scale drag in Object mode without MeshMode.Edit.
            val dragged = scene.edit.beginTransformDrag(id)
            assertTrue(dragged > 0, "beginTransformDrag must work on whole mesh in Object mode")
            scene.edit.updateTransformDrag(id, scaleAroundPivotMat4(Vec3.ZERO, 2.5f, 1f, 1f))
            assertTrue(scene.edit.endTransformDrag(id))
            val s2 = scene.surface.syncSurfaceRenderView(id)
            assertEquals(10.0f, s2.boundsMax[0] - s2.boundsMin[0], 1e-3f)
        }
    }

    @Test
    fun subSelectionCountsMatchSelectedVerticesAndFaces() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createCube(size = 2.0f)
            scene.setMode(id, com.isycat.ditto3d.kernel.MeshMode.Edit)
            scene.edit.setSelected(id, com.isycat.ditto3d.kernel.SelectionDomain.Vertex, 0, true)
            scene.edit.setSelected(id, com.isycat.ditto3d.kernel.SelectionDomain.Vertex, 3, true)
            scene.edit.setSelected(id, com.isycat.ditto3d.kernel.SelectionDomain.Face, 1, true)
            val counts = countSubSelection(scene.views.syncEditOverlay(id))
            assertEquals(2, counts.vertices)
            assertEquals(1, counts.faces)
        }
    }

    @Test
    fun elevateSelectedPreventsOverlappingUnselectedMeshPokeThrough() {
        DittoScene.open().use { scene ->
            val bgId = scene.primitives.createUvSphere()
            val fgId = scene.primitives.createUvSphere()
            val bgSrv = scene.surface.syncSurfaceRenderView(bgId)
            val fgSrv = scene.surface.syncSurfaceRenderView(fgId)
            val redTex = Texture2D(16, 16, IntArray(256) { 0xFFFF_2020.toInt() })
            val blueTex = Texture2D(16, 16, IntArray(256) { 0xFF20_20FF.toInt() })
            GpuViewportRenderer().use { gpu ->
                val px = gpu.renderToImageBitmap(
                    ViewportRenderRequest(
                        width = 160,
                        height = 160,
                        camera = OrbitCamera(target = Vec3.ZERO, distance = 2.8f, yawRad = 0f, pitchRad = 0f),
                        meshes = listOf(
                            RenderMeshInput(bgId, bgSrv, selected = false, materialTextures = listOf(PbrTextureSet(baseColor = blueTex))),
                            RenderMeshInput(fgId, fgSrv, selected = true, materialTextures = listOf(PbrTextureSet(baseColor = redTex))),
                        ),
                        shading = ShadingMode.StudioPbr,
                        showGrid = false,
                        elevateSelected = true,
                    ),
                ).toPixelMap()
                val c = px[80, 80]
                assertTrue(
                    c.red > c.blue * 2f,
                    "Elevated active mesh must render cleanly above overlapping inactive mesh (r=${c.red}, b=${c.blue})",
                )
            }
        }
    }

    @Test
    fun viewportPrefsShowFpsDefaultsOnAndToggles() {
        val prefs = com.isycat.ditto3d.core.ViewportPreferencesState()
        assertTrue(prefs.showFps)
        assertFalse(prefs.copy(showFps = !prefs.showFps).showFps)
    }

    private fun buildPainted3mfZip(): ByteArray {
        val projectSettings = """{"filament_colour":["#FF9016","#437230","#482960"]}"""
        val modelSettings = """
            <?xml version="1.0" encoding="UTF-8"?>
            <config>
              <object id="1">
                <metadata key="name" value="Pumpkin"/>
                <metadata key="extruder" value="1"/>
              </object>
            </config>
        """.trimIndent()
        val modelXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <model unit="millimeter"
                   xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"
                   xmlns:m="http://schemas.microsoft.com/3dmanufacturing/material/2015/02">
              <resources>
                <m:colorgroup id="5"><m:color color="#1122EEFF" /></m:colorgroup>
                <object id="1" type="model"><mesh>
                  <vertices>
                    <vertex x="0" y="0" z="0" /><vertex x="10" y="0" z="0" /><vertex x="0" y="10" z="0" />
                    <vertex x="20" y="0" z="0" /><vertex x="30" y="0" z="0" /><vertex x="20" y="10" z="0" />
                  </vertices>
                  <triangles>
                    <triangle v1="0" v2="1" v3="2" paint_color="0C" />
                    <triangle v1="3" v2="4" v3="5" pid="5" p1="0" />
                  </triangles>
                </mesh></object>
              </resources>
              <build><item objectid="1" /></build>
            </model>
        """.trimIndent()
        return ByteArrayOutputStream().use { bos ->
            ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(ZipEntry("Metadata/project_settings.config"))
                zos.write(projectSettings.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("Metadata/model_settings.config"))
                zos.write(modelSettings.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("3D/3dmodel.model"))
                zos.write(modelXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            bos.toByteArray()
        }
    }

    @Test
    fun dynamicDetailIsRestrictedToTopologyRefiningBrushes() {
        assertTrue(supportsDynamicDetail(BrushKind.Draw))
        assertTrue(supportsDynamicDetail(BrushKind.Clay))
        assertFalse(supportsDynamicDetail(BrushKind.Smooth))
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
