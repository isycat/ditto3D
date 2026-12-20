package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.exchange.ThreeMfImporter
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.paint3dDab
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BambuThreeMfExportTest {
    @Test
    fun paintedMeshExportsValidBambuStudio3mfAndRoundTripsColors() {
        assertEquals(MeshExportFormat.ThreeMf, MeshExportFormat.fromExtension("3mf"))
        val bytes = exportTwoToneSphere3mf(paintMode = ThreeMfPaintMethod.BambuPaint.code)
        assertTrue(bytes.size > 1024, "Exported Bambu 3MF must be non-empty")
        assertBambuArchiveStructure(readZipEntries(bytes))
        assertRoundTripPreservesPaintedColors(bytes)
    }

    @Test
    fun geometryOnlyAndStandard3mfOmitBambuMetadata() {
        val geomEntries = readZipEntries(exportTwoToneSphere3mf(paintMode = ThreeMfPaintMethod.GeometryOnly.code))
        assertFalse("Metadata/project_settings.config" in geomEntries)
        assertFalse("3D/Objects/object_1.model" in geomEntries)
        val geomModel = geomEntries.getValue("3D/3dmodel.model")
        assertFalse("BambuStudio:3mfVersion" in geomModel)
        assertFalse("paint_color=" in geomModel)
        assertFalse("<m:colorgroup" in geomModel)

        val stdEntries = readZipEntries(exportTwoToneSphere3mf(paintMode = ThreeMfPaintMethod.StandardMaterials.code))
        assertFalse("Metadata/project_settings.config" in stdEntries)
        assertFalse("3D/Objects/object_1.model" in stdEntries)
        val stdModel = stdEntries.getValue("3D/3dmodel.model")
        assertFalse("BambuStudio:3mfVersion" in stdModel)
        assertFalse("paint_color=" in stdModel)
        assertTrue("<m:colorgroup id=\"1\">" in stdModel)
    }

    private fun exportTwoToneSphere3mf(paintMode: Int = ThreeMfPaintMethod.BambuPaint.code): ByteArray = DittoScene.open().use { scene ->
        val meshId = scene.primitives.createUvSphere(0.05f, 16, 12)
        val stack = scene.studio.createMaterialStack(256, 256)
        try {
            stack.addFillLayer(0.85f, 0.85f, 0.85f, metallic = 0f, roughness = 0.5f)
            val paintLayer = stack.addPaintLayer()
            paintPole(stack, meshId, paintLayer, cy = 0.05f, rgb = floatArrayOf(0.85f, 0.02f, 0.02f))
            paintPole(stack, meshId, paintLayer, cy = -0.05f, rgb = floatArrayOf(0.02f, 0.06f, 0.85f))
            stack.evaluateDirty()
            scene.interchange.exportThreeMf(
                meshId = meshId,
                stack = stack,
                modelName = "PaintedFigurine",
                maxColors = 4,
                scaleToMm = 1000f,
                maxSubdiv = 1,
                paintMode = paintMode,
            )
        } finally {
            stack.close()
        }
    }

    private fun paintPole(stack: DittoSceneMaterialStack, meshId: Long, layerId: Int, cy: Float, rgb: FloatArray) {
        stack.paint3dDab(
            meshId,
            PaintDab3dParams(
                layerId = layerId,
                cx = 0f,
                cy = cy,
                cz = 0f,
                channelMask = 1,
                r = rgb[0],
                g = rgb[1],
                b = rgb[2],
                a = 1f,
                metallic = 0f,
                roughness = 0.4f,
                height = 0.5f,
                radius = 0.028f,
                strength = 1f,
                falloff = FalloffCurve.Constant,
            ),
        )
    }

    private fun assertBambuArchiveStructure(entries: Map<String, String>) {
        val expected = listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "3D/_rels/3dmodel.model.rels",
            "3D/3dmodel.model",
            "3D/Objects/object_1.model",
            "Metadata/model_settings.config",
            "Metadata/project_settings.config",
        )
        for (name in expected) assertTrue(name in entries, "Missing 3MF archive entry: $name")
        assertTrue("BambuStudio:3mfVersion" in entries.getValue("3D/3dmodel.model"))
        val objXml = entries.getValue("3D/Objects/object_1.model")
        assertTrue("<m:colorgroup id=\"1\">" in objXml)
        assertTrue("paint_color=\"8\"" in objXml)
        assertTrue("paint_color=\"0C\"" in objXml)
        assertTrue("\"filament_colour\"" in entries.getValue("Metadata/project_settings.config"))
    }

    private fun assertRoundTripPreservesPaintedColors(bytes: ByteArray) {
        val parsed = ThreeMfImporter.parse("Fallback", bytes)
        assertEquals(1, parsed.size)
        val mesh = parsed[0]
        assertEquals("PaintedFigurine", mesh.name)
        assertTrue(mesh.triIndices.size >= 36)
        val colors = assertNotNull(mesh.vertexColorsRgba)
        var redVerts = 0
        var blueVerts = 0
        for (i in 0 until colors.size / 4) {
            val r = colors[i * 4]
            val g = colors[i * 4 + 1]
            val b = colors[i * 4 + 2]
            if (r > 0.65f && g < 0.35f && b < 0.35f) redVerts++
            if (b > 0.65f && r < 0.35f) blueVerts++
        }
        assertTrue(redVerts > 0, "Round-tripped 3MF must retain painted red region")
        assertTrue(blueVerts > 0, "Round-tripped 3MF must retain painted blue region")
    }

    private fun readZipEntries(bytes: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                out[entry.name] = zis.readBytes().decodeToString()
                zis.closeEntry()
            }
        }
        return out
    }
}
