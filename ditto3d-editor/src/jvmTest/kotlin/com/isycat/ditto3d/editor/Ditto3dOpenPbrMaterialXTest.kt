package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.exportMaterialX
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.ditto3d.kernel.setFillCustomChannel
import com.isycat.dittomat.DittoMatExtension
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
            scene.studio.createMaterialStack(32, 32).use { stack ->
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

                val mtlx = stack.exportMaterialX("JvmLacquer").decodeToString()
                assertTrue(mtlx.contains("<materialx version=\"1.39\">"), mtlx)
                assertTrue(mtlx.contains("<open_pbr_surface name=\"SR_JvmLacquer\""), mtlx)
                assertTrue(mtlx.contains("name=\"coat_weight\" type=\"float\" value=\"0.800000\""), mtlx)
                assertTrue(mtlx.contains("name=\"coat_roughness\" type=\"float\" value=\"0.200000\""), mtlx)
                assertTrue(mtlx.contains("name=\"fuzz_weight\" type=\"float\" value=\"0.600000\""), mtlx)
                assertTrue(mtlx.contains("name=\"subsurface_weight\" type=\"float\" value=\"0.400000\""), mtlx)
                assertTrue(mtlx.contains("name=\"geometry_opacity\" type=\"float\" value=\"0.500000\""), mtlx)

                assertTrue(stack.setFillCustomChannel(fillId, "Coat", 0.25f))
                stack.evaluateDirty()
                val updated = stack.exportMaterialX("JvmLacquer").decodeToString()
                assertTrue(updated.contains("name=\"coat_weight\" type=\"float\" value=\"0.250000\""), updated)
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
            assertNull(doc.paint.readStack(meshId).second.openPbr, "Ordinary material must not allocate OpenPBR lobe texture on JVM")

            for (name in listOf("Coat", "Coat Roughness", "Sheen", "Subsurface")) {
                doc.paint.customChannels.add(name)
                doc.paint.executeEdit(meshId, LayerEdit.CustomChannel(name), saveUndo = false)
            }
            val fillId = doc.paint.readLayers(meshId).first().id
            val cfg = FillLayerConfig(customValues = mapOf("Coat" to 0.8f, "Coat Roughness" to 0.2f, "Sheen" to 0.6f, "Subsurface" to 0.4f))
            val result = doc.paint.executeEdit(meshId, LayerEdit.ConfigureFill(fillId, cfg, changeMaps = false), saveUndo = false)
            val lobes = assertNotNull(result.textures.openPbr, "Expected packed JVM OpenPBR lobe texture")
            val px = lobes.pixels[0]
            assertTrue(abs(((px ushr 16) and 0xFF) - 204) <= 1)
            assertTrue(abs(((px ushr 8) and 0xFF) - 51) <= 1)
            assertTrue(abs((px and 0xFF) - 153) <= 1)
            assertTrue(abs(((px ushr 24) and 0xFF) - 102) <= 1)
            assertEquals(8, PbrExportPreset.OpenPbrMaterialX.paintMaps(1, 1).size)

            doc.paint.refreshCustomSoloTexture(meshId, "Coat")
            val soloTex = assertNotNull(doc.customSoloTextures[meshId], "Expected packed custom solo texture for Coat")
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
