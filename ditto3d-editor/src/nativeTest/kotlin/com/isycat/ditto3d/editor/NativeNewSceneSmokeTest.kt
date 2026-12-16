@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.viewport.Ditto3dTheme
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
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NativeNewSceneSmokeTest {
    @Test
    fun newSceneCreatesQuadSphereRendersNativeViewportAndComposesAllModes(): Unit = runBlocking {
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
        val scenes = extensions.files.filterIsInstance<Ditto3dDocumentType>().single()
        var composeScene: ImageComposeScene? = null
        try {
            docs.new(scenes)
            val doc = assertIs<Ditto3dDocument>(docs.front)
            repeat(60) {
                if (doc.state.stats.objectCount > 0 && doc.hasRenderedFrame) return@repeat
                delay(50)
            }
            assertTrue(doc.state.stats.objectCount > 0, "Expected initial Quad Sphere to load in New Scene")
            assertTrue(doc.hasRenderedFrame, "Expected native Vulkan viewport to render first frame")

            composeScene = ImageComposeScene(width = 1280, height = 720, density = Density(1f)) {
                EditorTheme {
                    Ditto3dTheme {
                        doc.Content(Modifier.fillMaxSize())
                    }
                }
            }
            composeScene.render(0L)
            doc.setSceneToolMode(ModelToolMode.Sculpt)
            composeScene.render(16_000_000L)
            doc.setSceneToolMode(ModelToolMode.Paint)
            composeScene.render(32_000_000L)
            doc.setSceneMacroMode(MacroMode.Uv)
            composeScene.render(48_000_000L)
            doc.setSceneMacroMode(MacroMode.Rig)
            composeScene.render(64_000_000L)
            doc.setSceneMacroMode(MacroMode.Nodes)
            composeScene.render(80_000_000L)
            doc.setSceneMacroMode(MacroMode.Model)
            composeScene.render(96_000_000L)
        } finally {
            composeScene?.close()
            docs.documentContext.close()
            scope.cancel()
        }
    }
}
