package com.isycat.ditto3d.app

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.editor.Ditto3dExtension
import com.isycat.ditto3d.editor.EditScope
import com.isycat.ditto3d.editor.addFill
import com.isycat.ditto3d.editor.await
import com.isycat.ditto3d.editor.awaitIdle
import com.isycat.ditto3d.editor.setSceneToolMode
import com.isycat.ditto3d.viewport.ViewportPressEvent
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostRecovery
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.Runs
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import java.io.File
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

private const val LARGE = 300L shl 20

/** Unsaved work is in the recovery folder whatever the scene came from, and stays there until it is saved or let go. */
class CrashCopyTest {
    private val folder = createTempDirectory("ditto3d-crash").toFile()
    private val kept = File(folder, "recovery")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val clock = TestTimeSource()
    private var quit = false
    private val docs = run("first")

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    /** A run of the program. One that no other run hears of again has crashed. */
    private fun run(name: String) = HostDocuments(
        "ditto3D",
        HostExtensions.of(listOf(Ditto3dExtension())),
        Log(),
        NoDialogs,
        scope,
        null,
        HostSettings(null, Command.STANDARD, emptyList(), null),
        onQuit = { quit = true },
        platform = systemHost,
        recovery = RecoveryOfAnySize(HostRecovery(FilePath.of(kept.absolutePath), runs = Runs.ended(name))),
    )

    @AfterTest
    fun close() {
        docs.documents.toList().forEach { docs.open.drop(it) }
        scope.cancel()
        folder.deleteRecursively()
    }

    private val model: File by lazy {
        File(folder, "box.glb").also { it.writeBytes(checkNotNull(javaClass.getResource("/two-materials.glb")).readBytes()) }
    }

    private fun copies(): List<File> = kept.walk().filter { it.extension == "ditto3d" }.toList()

    private suspend fun opened(): Ditto3dDocument {
        docs.open(FilePath.of(model.absolutePath))
        await({ docs.problem }) { docs.front is Ditto3dDocument }
        return (docs.front as Ditto3dDocument).also {
            it.crashCopies.time = clock
            it.awaitIdle()
        }
    }

    private suspend fun painted(): Ditto3dDocument = opened().also {
        it.setSceneToolMode(ModelToolMode.Paint)
        it.awaitIdle()
        it.addFill()
        assertTrue(it.dirty)
    }

    /** Lets a minute pass, as the program looks every few seconds. */
    private fun aMinuteLater() {
        docs.keepWhatIsDue()
        clock += 1.minutes
        docs.keepWhatIsDue()
    }

    @Test
    fun theWorkOnAnImportedModelIsOfferedAfterACrash() = runBlocking {
        val layers = painted().materialLayers.size
        aMinuteLater()
        await { copies().size == 1 && kept.walk().any { it.name.endsWith(".from") } }

        val next = run("second")
        await { next.leftUnsaved.isNotEmpty() }
        assertEquals(listOf("box"), next.leftTitles)
        next.openLeftUnsaved()
        await({ next.problem }) { next.front is Ditto3dDocument }
        val again = next.front as Ditto3dDocument
        assertTrue(again.dirty)
        assertEquals("box.glb", again.filePath.name)
        await { copies().size == 1 }
        again.setSceneToolMode(ModelToolMode.Paint)
        again.awaitIdle()
        assertEquals(layers, again.materialLayers.size)
        next.open.drop(again)
        await { copies().isEmpty() }
    }

    @Test
    fun aLargeFileIsNoReasonForNoCopy() = runBlocking {
        painted()
        RandomAccessFile(model, "rw").use { it.setLength(LARGE) }
        aMinuteLater()
        await { copies().size == 1 }
    }

    @Test
    fun aStrokePutsTheCopyOffOnlyUntilItEnds() = runBlocking {
        val doc = painted()
        doc.setSceneToolMode(ModelToolMode.Sculpt)
        doc.awaitIdle()
        doc.interaction.onPrimaryPress(ViewportPressEvent(normX = 0.5f, normY = 0.5f))
        assertTrue(doc.isStrokeActive)
        aMinuteLater()
        assertTrue(copies().isEmpty())
        doc.interaction.onPrimaryRelease(wasDrag = false)
        await { !doc.isStrokeActive }
        clock += 5.seconds
        docs.keepWhatIsDue()
        await { copies().size == 1 }
    }

    @Test
    fun aStrokeThatNeverEndsHasACopyAllTheSame() = runBlocking {
        val doc = painted()
        doc.setSceneToolMode(ModelToolMode.Sculpt)
        doc.awaitIdle()
        doc.interaction.onPrimaryPress(ViewportPressEvent(normX = 0.5f, normY = 0.5f))
        aMinuteLater()
        aMinuteLater()
        await { copies().size == 1 }
        doc.interaction.onPrimaryRelease(wasDrag = false)
        doc.awaitIdle()
    }

    @Test
    fun aCopyThatFailsIsSaidAndTriedAgain() = runBlocking {
        val doc = painted()
        val normalPatience = doc.crashCopies.patience
        doc.crashCopies.patience = 50.milliseconds
        val hang = CompletableDeferred<Unit>()
        doc.history.edit("Hang", EditScope()) { hang.await() }
        aMinuteLater()
        await { docs.problem != null }
        assertTrue("busy with an earlier change" in assertNotNull(docs.problem))
        assertTrue(copies().isEmpty())
        hang.complete(Unit)
        doc.awaitIdle()
        doc.crashCopies.patience = normalPatience
        aMinuteLater()
        await { copies().size == 1 }
    }

    @Test
    fun aSceneThatStayedTheSameIsNotWrittenAgain() = runBlocking {
        val doc = painted()
        aMinuteLater()
        await { copies().size == 1 }
        val copy = copies().single()
        assertTrue(copy.setLastModified(0L))
        doc.crashCopies.write(systemHost.files, FilePath.of(copy.absolutePath))
        assertEquals(0L, copy.lastModified())
        doc.addFill()
        doc.crashCopies.write(systemHost.files, FilePath.of(copy.absolutePath))
        assertTrue(copy.lastModified() > 0L)
    }

    @Test
    fun aCopyGoesOnlyWithASaveOrWhenTheWorkIsLetGo() = runBlocking {
        val doc = painted()
        aMinuteLater()
        await { copies().size == 1 }
        docs.quit()
        await { docs.asking != null }
        assertFalse(quit)
        assertEquals(1, copies().size)
        docs.cancelAsked()
        assertEquals(1, copies().size)
        assertTrue(doc in docs.documents)
        docs.quit()
        await { docs.asking != null }
        docs.discardAsked()
        await { quit }
        assertTrue(copies().isEmpty())
    }

    @Test
    fun quittingWaitsForAnEditAndThenAsks() = runBlocking {
        val doc = opened()
        assertFalse(doc.dirty)
        val slow = CompletableDeferred<Unit>()
        doc.history.edit("Slow", EditScope()) {
            slow.await()
            doc.state = doc.state.copy(objectsById = doc.state.objectsById.mapValues { it.value.copy(name = "Renamed") })
        }
        docs.quit()
        assertFalse(quit)
        assertNull(docs.asking)
        slow.complete(Unit)
        await { docs.asking != null }
        assertFalse(quit)
        docs.cancelAsked()
    }
}
