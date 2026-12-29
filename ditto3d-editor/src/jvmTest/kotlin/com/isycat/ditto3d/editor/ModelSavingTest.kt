package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.MeshExportFormat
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
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Save on a scene that was opened from the file of another program, by the way that Ctrl+S takes. */
class ModelSavingTest {
    private val folder = createTempDirectory("ditto3d-saving").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var chosen: FilePath? = null
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = chosen
    }
    private val docs = HostDocuments(
        "ditto3D",
        HostExtensions.of(listOf(Ditto3dExtension())),
        Log(),
        dialogs,
        scope,
        null,
        HostSettings(null, Command.STANDARD, emptyList(), null),
        platform = systemHost,
    )

    @AfterTest
    fun close() {
        docs.documents.toList().forEach { docs.open.drop(it) }
        scope.cancel()
        Ditto3dHostHooks.onPickExportFile = null
        folder.deleteRecursively()
    }

    private val glb: File by lazy {
        File(folder, "box.glb").also { file ->
            file.writeBytes(checkNotNull(javaClass.getResource("/two-materials.glb")).readBytes())
        }
    }

    private suspend fun opened(file: File): Ditto3dDocument {
        docs.open(FilePath.of(file.absolutePath))
        await({ docs.problem }) { docs.front is Ditto3dDocument }
        return (docs.front as Ditto3dDocument).also { it.awaitIdle() }
    }

    /** Saves, and returns the question where there is one instead. */
    private suspend fun Ditto3dDocument.save(): SaveQuestion? {
        var saved = false
        docs.save(this) { saved = true }
        await({ docs.problem }) { saved || saveQuestion != null || docs.problem != null }
        assertNull(docs.problem)
        return saveQuestion
    }

    private suspend fun Ditto3dDocument.answer(question: SaveQuestion?, answer: SaveAnswer) {
        assertNotNull(question).answer.complete(answer)
        await({ docs.problem }) { saveQuestion == null && (answer == SaveAnswer.Cancel || !dirty) }
        assertNull(docs.problem)
    }

    @Test
    fun savingWhatTheFileHoldsAsksNothing() = runBlocking {
        val doc = opened(glb)
        assertNull(doc.save())
        doc.setSceneToolMode(ModelToolMode.Paint)
        doc.awaitIdle()
        assertTrue(doc.materialLayers.isNotEmpty())
        assertNull(doc.save(), "Looking at the layers is no work on them")
        assertEquals(FilePath.of(glb.absolutePath).text, doc.filePath.text)
    }

    @Test
    fun paintedLayersAreNotLostWithoutAWord() = runBlocking {
        val doc = opened(glb)
        val before = glb.readBytes()
        doc.setSceneToolMode(ModelToolMode.Paint)
        doc.awaitIdle()
        doc.addFill()
        val question = doc.save()
        assertEquals(setOf(SaveLoss.PaintLayers), question?.losses)
        assertTrue(assertNotNull(question).canWriteModel)
        doc.answer(question, SaveAnswer.Cancel)
        assertTrue(doc.dirty)
        assertContentEquals(before, glb.readBytes())

        doc.answer(doc.save(), SaveAnswer.Model)
        assertFalse(before.contentEquals(glb.readBytes()))
        assertNull(doc.save(), "The answer stands")

        doc.recorded { doc.addLook() }
        assertEquals(setOf(SaveLoss.PaintLayers, SaveLoss.Looks), doc.save()?.losses, "Something else would be lost now")
    }

    @Test
    fun undoneWorkIsNoLoss() = runBlocking {
        val doc = opened(glb)
        doc.setSceneToolMode(ModelToolMode.Paint)
        doc.awaitIdle()
        doc.addFill()
        doc.undo.undo()
        doc.awaitIdle()
        assertNull(doc.save())
    }

    @Test
    fun aProjectKeepsItAll() = runBlocking {
        val doc = opened(glb)
        val before = glb.readBytes()
        doc.recorded { doc.addLook() }
        val project = File(folder, "box.ditto3d")
        var suggested = ""
        Ditto3dHostHooks.onPickExportFile = { _, name, _, _ ->
            suggested = name
            FilePath.of(File(folder, "box").absolutePath)
        }
        doc.answer(doc.save(), SaveAnswer.Project)
        assertEquals(FilePath.of(project.absolutePath).text, FilePath.of(suggested).text)
        assertContentEquals(before, glb.readBytes())
        assertEquals("box.ditto3d", doc.filePath.name)
        assertNull(doc.save())

        docs.open.drop(doc)
        val again = opened(project)
        assertEquals(2, again.state.activeObject()?.looks?.size)
    }

    @Test
    fun noPlaceForTheProjectLeavesAllAsItWas() = runBlocking {
        val doc = opened(glb)
        doc.recorded { doc.addLook() }
        Ditto3dHostHooks.onPickExportFile = { _, _, _, _ -> null }
        assertNotNull(doc.save()).answer.complete(SaveAnswer.Project)
        await { doc.saveQuestion == null }
        assertNull(docs.problem)
        assertTrue(doc.dirty)
        assertEquals("box.glb", doc.filePath.name)
    }

    @Test
    fun otherObjectsAreNotLeftOutWithoutAWord() = runBlocking {
        val doc = opened(glb)
        val cube = doc.primitives.objectInfo(doc.primitives.cube(1f), "Cube")
        doc.recorded { doc.history.commit("Add", doc.state, doc.state.withAddedObject(cube)) }
        assertEquals(setOf(SaveLoss.Objects), doc.save()?.losses)
    }

    @Test
    fun aFormatWithoutTexturesSaysSo() = runBlocking {
        val doc = opened(glb)
        val textured = doc.lossesIn("fbx")
        assertEquals(setOf(SaveLoss.Textures), textured)
        assertEquals(emptySet(), doc.lossesIn("glb"))
    }

    @Test
    fun aFormatThatIsOnlyReadIsNeverWritten() = runBlocking {
        val text = "o Tri\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n"
        val file = File(folder, "tri.obj").also { it.writeText(text) }
        val doc = opened(file)
        val question = assertNotNull(doc.save())
        assertFalse(question.canWriteModel)
        doc.answer(question, SaveAnswer.Cancel)
        assertEquals(text, file.readText())
    }

    @Test
    fun closingWithTheQuestionOpenEndsIt() = runBlocking {
        val doc = opened(glb)
        doc.recorded { doc.addLook() }
        val question = assertNotNull(doc.save())
        docs.open.drop(doc)
        assertEquals(SaveAnswer.Cancel, question.answer.await())
    }

    @Test
    fun aCrashCopyHoldsTheWholeScene() = runBlocking {
        val doc = opened(glb)
        doc.recorded { doc.addLook() }
        assertNull(doc.snapshot())
        val copy = File(folder, "copy.ditto3d")
        assertNotNull(doc.crashCopy()).write(systemHost.files, FilePath.of(copy.absolutePath))
        assertEquals(2, opened(copy).state.activeObject()?.looks?.size)
    }

    @Test
    fun aNewSceneAsksForItsPlaceOnlyOnce() = runBlocking {
        docs.new(docs.extensions.files.filterIsInstance<Ditto3dDocumentType>().single())
        await { (docs.front as? Ditto3dDocument)?.state?.activeObjectId != null }
        val doc = docs.front as Ditto3dDocument
        doc.awaitIdle()
        assertTrue(doc.untitled)
        chosen = FilePath.of(File(folder, "new.ditto3d").absolutePath)
        assertNull(doc.save())
        assertFalse(doc.untitled)
        assertEquals("new", doc.title)
        chosen = null
        assertNull(doc.save())
    }

    @Test
    fun everyFormatThatIsExportedIsSaved() {
        val written = MeshExportFormat.entries.map { it.name.lowercase().replace("threemf", "3mf") }
        assertTrue(written.all { SaveQuestion(FilePath.of("/a/b.$it"), emptySet()).canWriteModel })
    }
}
