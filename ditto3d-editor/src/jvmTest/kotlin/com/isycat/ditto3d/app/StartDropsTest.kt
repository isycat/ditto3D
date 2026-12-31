package com.isycat.ditto3d.app

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.editor.Ditto3dExtension
import com.isycat.ditto3d.editor.await
import com.isycat.editormodule.Command
import com.isycat.editormodule.LetGo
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
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TRIANGLE = "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n"

/** What files do that are dropped on the start or on a scene. */
class StartDropsTest {
    private val folder = createTempDirectory("drops").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = HostDocuments(
        "ditto3D",
        HostExtensions.of(listOf(Ditto3dExtension())),
        Log(),
        NoDialogs,
        scope,
        null,
        HostSettings(null, Command.STANDARD, emptyList(), null),
        platform = systemHost,
    )

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private fun image(name: String): FilePath {
        val file = File(folder, name)
        ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", file)
        return FilePath.of(file.path)
    }

    private fun model() = FilePath.of(File(folder, "fox.obj").also { it.writeText(TRIANGLE) }.path)

    private fun names() = documents.documents.map { doc -> (doc as Ditto3dDocument).state.objectsById.values.map { it.name }.toSet() }

    @AfterTest
    fun close() {
        documents.documents.toList().forEach { documents.open.drop(it) }
        scope.cancel()
        folder.deleteRecursively()
    }

    @Test
    fun imagesMakeOneNewScene() = runBlocking {
        assertTrue(StartDrops(documents).dropped(LetGo(listOf(image("front.PNG"), image("side.png"))), Offset.Zero))
        await(::names) { names() == listOf(setOf("front", "side")) }
        assertTrue(documents.documents.single().dirty)
    }

    @Test
    fun aModelOpensWithoutTheImagesBesideIt() = runBlocking {
        assertTrue(StartDrops(documents).dropped(LetGo(listOf(model(), image("color.png"))), Offset.Zero))
        await(::names) { names() == listOf(setOf("fox")) }
    }

    @Test
    fun aSceneInFrontTakesImagesAndLeavesModels() = runBlocking {
        StartDrops(documents).dropped(LetGo(listOf(image("front.png"))), Offset.Zero)
        await(::names) { names() == listOf(setOf("front")) }
        assertTrue(documents.dropped(listOf(image("side.png"))))
        await(::names) { names() == listOf(setOf("front", "side")) }
        assertTrue(documents.dropped(listOf(model(), image("color.png"))))
        await(::names) { names().size == 2 && setOf("fox") in names() }
        assertEquals(setOf("front", "side"), names().first { "front" in it })
    }
}
