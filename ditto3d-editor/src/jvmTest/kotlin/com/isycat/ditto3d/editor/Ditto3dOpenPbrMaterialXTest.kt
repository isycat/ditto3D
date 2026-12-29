package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.ditto3d.kernel.setFillCustomChannel
import com.isycat.dittomat.DittoMatExtension
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import kotlin.io.path.createTempDirectory
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ditto3dOpenPbrMaterialXTest {
    @Test
    fun jvmStackExportsMaterialXAndUpdatesAfterFillCustomChannelEdit() {
        DittoScene.open().use { scene ->
            val cube = scene.primitives.createCube(2f)
            scene.studio.createMaterialStack(32, 32).use { stack ->
                fun document() = checkNotNull(
                    materialXFile(scene.interchange.exportMaterialFile(cube, listOf(stack), "JvmLacquer", "maps", 0)),
                ).bytes.decodeToString()

                fun average(document: String, input: String) =
                    Regex("name=\"$input\" type=\"float\" [^/]*ditto3d_average=\"([^\"]*)\"").find(document)?.groupValues?.get(1)?.toFloat()
                        ?: Float.NaN
                val fillId = stack.addFillLayer(0.6f, 0.3f, 0.2f, metallic = 0.0f, roughness = 0.5f)
                for (name in listOf("Coat", "Coat Roughness", "Sheen", "Subsurface", "Opacity")) {
                    assertTrue(stack.registerCustomChannel(name))
                }
                assertTrue(stack.setFillCustomChannel(fillId, "Coat", 0.8f))
                assertTrue(stack.setFillCustomChannel(fillId, "Coat Roughness", 0.2f))
                assertTrue(stack.setFillCustomChannel(fillId, "Sheen", 0.6f))
                assertTrue(stack.setFillCustomChannel(fillId, "Subsurface", 0.4f))
                assertTrue(stack.setFillCustomChannel(fillId, "Opacity", 0.5f))
                stack.evaluateDirty()

                val mtlx = document()
                assertTrue(mtlx.contains("<materialx version=\"1.39\""), mtlx)
                assertTrue(mtlx.contains("<open_pbr_surface name=\"SR_JvmLacquer\""), mtlx)
                assertEquals(0.8f, average(mtlx, "coat_weight"), 0.003f, mtlx)
                assertEquals(0.2f, average(mtlx, "coat_roughness"), 0.003f, mtlx)
                assertEquals(0.6f, average(mtlx, "fuzz_weight"), 0.003f, mtlx)
                assertEquals(0.4f, average(mtlx, "subsurface_weight"), 0.003f, mtlx)
                assertEquals(0.5f, average(mtlx, "geometry_opacity"), 0.003f, mtlx)

                assertTrue(stack.setFillCustomChannel(fillId, "Coat", 0.25f))
                stack.evaluateDirty()
                val updated = document()
                assertEquals(0.25f, average(updated, "coat_weight"), 0.003f, updated)
            }
        }
    }

    @Test
    fun jvmPaintControllerPacksOpenPbrLobesOnlyWhenCustomChannelsExist(): Unit = runBlocking {
        val (scope, docs, scenes) = openTestDocs()
        try {
            docs.new(scenes)
            val doc = assertIs<Ditto3dDocument>(docs.front)
            val meshId = awaitStartupMeshId(doc)
            assertNull(
                doc.paint.readStack(PaintSet(meshId)).second.openPbr,
                "Ordinary material must not allocate OpenPBR lobe texture on JVM",
            )

            for (name in listOf("Coat", "Coat Roughness", "Sheen", "Subsurface")) {
                doc.paint.customChannels.add(name)
                doc.paint.executeEdit(PaintSet(meshId), LayerEdit.CustomChannel(name))
            }
            val fillId = doc.paint.readLayers(PaintSet(meshId)).first().id
            val cfg = FillLayerConfig(customValues = mapOf("Coat" to 0.8f, "Coat Roughness" to 0.2f, "Sheen" to 0.6f, "Subsurface" to 0.4f))
            val result = doc.paint.executeEdit(PaintSet(meshId), LayerEdit.ConfigureFill(fillId, cfg, changeMaps = false))
            val lobes = assertNotNull(result.textures.openPbr, "Expected packed JVM OpenPBR lobe texture")
            val px = lobes.pixels[0]
            assertTrue(abs(((px ushr 16) and 0xFF) - 204) <= 1)
            assertTrue(abs(((px ushr 8) and 0xFF) - 51) <= 1)
            assertTrue(abs((px and 0xFF) - 153) <= 1)
            assertTrue(abs(((px ushr 24) and 0xFF) - 102) <= 1)
            val files = mutableListOf<String>()
            doc.paint.saveMaterialXFiles(meshId, "Cube", folder = "") { files += it.path }
            assertEquals("Cube.mtlx", files.first())
            for (name in listOf("coat_weight", "coat_roughness", "fuzz_weight", "subsurface_weight")) {
                assertEquals(1, files.count { it.endsWith("_$name.png") }, "$files")
            }

            doc.paint.refreshCustomSoloTexture(PaintSet(meshId), "Coat")
            val soloTex = assertNotNull(doc.customSoloTextures[PaintSet(meshId)], "Expected packed custom solo texture for Coat")
            val sr = (soloTex.pixels[0] ushr 16) and 0xFF
            assertTrue(abs(sr - 204) <= 1, "Custom solo Coat=0.8 must pack to ~204 (got $sr)")

            doc.view.setChannelSolo(com.isycat.ditto3d.viewport.PbrChannelSolo.Height)
            assertEquals(com.isycat.ditto3d.viewport.PbrChannelSolo.Height, doc.channelSolo)
            assertNull(doc.customChannelSolo)
        } finally {
            docs.front?.let { docs.close(it) }
            scope.cancel()
        }
    }

    @Test
    fun aGlbIsOneFileUnlessMoreIsAskedFor(): Unit = runBlocking {
        val (scope, docs, scenes) = openTestDocs()
        val folder = createTempDirectory("export").toFile()
        try {
            docs.new(scenes)
            val doc = assertIs<Ditto3dDocument>(docs.front)
            val meshId = awaitStartupMeshId(doc)
            doc.paint.executeEdit(PaintSet(meshId), LayerEdit.Fill(FillLayerConfig()))
            val target = FilePath.of(folder.resolve("cube.glb").path)
            doc.writeExport(meshId, ExportDialogState(MeshExportFormat.Glb), target)
            assertEquals(listOf("cube.glb"), folder.list()?.toList())
            doc.writeExport(meshId, ExportDialogState(MeshExportFormat.Glb, withMaterialX = true), target)
            assertEquals(setOf("cube.glb", "cube.mtlx", "cube_textures"), folder.list()?.toSet())
        } finally {
            docs.front?.let { docs.close(it) }
            scope.cancel()
            folder.deleteRecursively()
        }
    }

    @Test
    fun linkedMaterialRefreshChangesBothFillsWithoutReorderingOrChangingVisibility(): Unit = runBlocking {
        val (scope, docs, scenes) = openTestDocs()
        try {
            docs.new(scenes)
            val doc = assertIs<Ditto3dDocument>(docs.front)
            val mesh = awaitStartupMeshId(doc)
            suspend fun apply(edit: LayerEdit) = doc.paint.executeEdit(PaintSet(mesh), edit)
            val copperMaterial = assertNotNull(DittoMatRegistry.findByName("Brushed Copper"))
            val fill = LayerEdit.Fill(FillLayerConfig().linkedTo(assertNotNull(DittoMatRegistry.findByName("Studio Clay"))))
            val lowerClay = apply(fill)
            val lower = assertNotNull(lowerClay.id)
            val clay = assertNotNull(lowerClay.textures.baseColor).pixels.copyOf()
            // Compare against a separately evaluated single fill. Compositing twice can change coverage and rounding.
            val reference = apply(LayerEdit.ConfigureFill(lower, fill.config.linkedTo(copperMaterial), true))
            val copper = assertNotNull(reference.textures.baseColor).pixels.copyOf()
            assertTrue(!clay.contentEquals(copper))
            val reset = apply(LayerEdit.ConfigureFill(lower, fill.config, true))
            assertTrue(clay.contentEquals(assertNotNull(reset.textures.baseColor).pixels))
            val upper = apply(fill)
            val top = assertNotNull(upper.id)
            val before = assertNotNull(upper.textures.baseColor).pixels.copyOf()
            val updated = apply(LayerEdit.RefreshFillMaps(mapOf(lower to copperMaterial.link(), top to copperMaterial.link())))
            assertEquals(upper.layers, updated.layers)
            val after = assertNotNull(updated.textures.baseColor).pixels.copyOf()
            assertTrue(!before.contentEquals(after))
            val hidden = apply(LayerEdit.Props(updated.layers.single { it.id == top }.copy(visible = false)))
            assertTrue(copper.contentEquals(assertNotNull(hidden.textures.baseColor).pixels), "Lower fill differs from direct assignment")
        } finally {
            docs.front?.let { docs.close(it) }
            scope.cancel()
        }
    }

    private fun openTestDocs(): Triple<CoroutineScope, HostDocuments, Ditto3dDocumentType> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val extensions = HostExtensions.of(listOf(Ditto3dExtension(), DittoMatExtension()))
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, emptyList(), null)
        val noOpDialogs = object : HostDialogs {
            override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
                null

            override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        }
        val docs = HostDocuments(
            "ditto3D",
            extensions,
            Log(),
            noOpDialogs,
            scope,
            null,
            settings,
            onQuit = {},
            platform = systemHost,
            newMakesDocument = true,
        )
        return Triple(scope, docs, extensions.files.filterIsInstance<Ditto3dDocumentType>().single())
    }

    private suspend fun awaitStartupMeshId(doc: Ditto3dDocument): Long {
        repeat(40) {
            doc.state.activeObjectId?.let { return it }
            delay(25)
        }
        return checkNotNull(doc.state.activeObjectId)
    }
}
