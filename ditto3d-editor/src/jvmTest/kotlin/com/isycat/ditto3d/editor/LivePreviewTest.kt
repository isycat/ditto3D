package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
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
import kotlinx.coroutines.withTimeout
import toolkit.files.FilePath
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class LivePreviewTest {
    @Test
    fun aSlowSliderShowsASmallCopyAndThenTheFullTextures(): Unit = runBlocking {
        val (scope, docs, scenes) = openTestDocs()
        try {
            docs.new(scenes)
            val doc = assertIs<Ditto3dDocument>(docs.front)
            val meshId = awaitStartupMeshId(doc)
            val fillId = doc.paint.readLayers(PaintSet(meshId)).first().id
            fun red(value: Float): LayerEdit {
                val config = FillLayerConfig(baseR = value, baseG = 0f, baseB = 0f)
                return LayerEdit.ConfigureFill(fillId, config, changeMaps = false)
            }
            fun shown() = doc.texturesByMesh[meshId]?.single()?.baseColor

            doc.paint.resizeStack(PaintSet(meshId), LiveEdits.EDGE)
            val small = doc.paint.executeEdit(PaintSet(meshId), red(0.1f), live = true)
            assertTrue(small.settled, "A texture that is small already needs no smaller copy")

            doc.state = doc.state.copy(projectSettings = doc.state.projectSettings.withAddedCustomChannel("Wear"))
            doc.paint.resizeStack(PaintSet(meshId), FULL)
            val live = doc.paint.executeEdit(PaintSet(meshId), red(0.2f), live = true)
            assertEquals(false to LiveEdits.EDGE, live.settled to live.textures.baseColor?.width)

            doc.paint.liveEdits.slowEdit = Duration.ZERO
            val sizes = mutableSetOf<Int>()
            withTimeout(20.seconds) {
                for (step in 1..8) {
                    doc.paint.updateLive(PaintSet(meshId), fillId, red(step / 8f))
                    delay(40)
                    shown()?.let { sizes += it.width }
                }
                // On a busy machine the first small copy can come after the drag, while the old full textures still show.
                while (LiveEdits.EDGE !in sizes || shown()?.width != FULL) {
                    delay(20)
                    shown()?.let { sizes += it.width }
                }
            }
            val color = checkNotNull(shown()).pixels[FULL * FULL / 2 + FULL / 2]
            assertTrue((color ushr 16 and 0xFF) >= 254 && abs(color ushr 8 and 0xFF) <= 1, "The full textures show the last value")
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

    private companion object {
        const val FULL = 2048
    }
}
