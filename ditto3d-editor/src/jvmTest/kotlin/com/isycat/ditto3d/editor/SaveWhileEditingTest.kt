package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.FileStore
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** An edit that is made while the project is being written is not in the file, and the scene knows that. */
class SaveWhileEditingTest {
    private val file = FilePath.of("/tmp/Saved.ditto3d")

    private fun scene(test: suspend (Ditto3dDocument) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = documentWithCube(scope)
        try {
            test(doc)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.move(merge: String? = null) {
        val id = assertNotNull(state.activeObjectId)
        history.run("Move", EditScope.mesh(id, merge)) {
            primitives.selectAll(id, SelectionDomain.Vertex)
            primitives.translateSelected(id, 1f, 0f, 0f)
            refreshGeometryAfterEdit(id)
        }
    }

    /** Saves the scene, and does [meanwhile] when all of it has been read but the file is not there yet. */
    private suspend fun Ditto3dDocument.save(meanwhile: () -> Unit = {}) {
        val files = Proxy.newProxyInstance(FileStore::class.java.classLoader, arrayOf(FileStore::class.java)) { _, method, _ ->
            assertEquals("write", method.name)
            meanwhile()
        } as FileStore
        val snapshot = assertNotNull(snapshot())
        snapshot.write(files, file)
        snapshot.savedAs(file)
    }

    @Test
    fun aLaterEditIsStillUnsaved() = scene { doc ->
        doc.move()
        doc.save { runBlocking { doc.move() } }
        assertTrue(doc.dirty)
        assertEquals(1, doc.history.savedAt)
        doc.history.undo()
        await { !doc.dirty }
        doc.history.redo()
        await { doc.dirty }
        doc.save()
        assertFalse(doc.dirty)
        assertEquals(2, doc.history.savedAt)
    }

    @Test
    fun aLaterEditOfTheSameSliderIsStillUnsaved() = scene { doc ->
        doc.move(merge = "slider")
        doc.save { runBlocking { doc.move(merge = "slider") } }
        assertEquals(1, doc.history.history.size)
        assertTrue(doc.dirty)
        assertEquals(-1, doc.history.savedAt)
    }

    @Test
    fun aSavedStepThatIsGoneLeavesTheSceneUnsaved() = scene { doc ->
        doc.move()
        doc.save {
            doc.history.undo()
            runBlocking {
                await { !doc.history.canUndo }
                doc.move()
            }
        }
        assertTrue(doc.dirty)
        doc.history.undo()
        await { doc.state.activeObject()?.location == Vec3.ZERO }
        assertFalse(doc.history.canUndo)
        assertTrue(doc.dirty)
    }

    @Test
    fun aMaterialChangedMeanwhileIsStillUnsaved() = scene { doc ->
        val material = com.isycat.dittomat.DittoMatData(id = "test-material", name = "Before", layers = emptyList())
        doc.paint.materials.put(material)
        doc.paint.materials.update(material.copy(name = "Saved"))
        doc.save { doc.paint.materials.update(material.copy(name = "After")) }
        assertTrue(doc.dirty)
        doc.save()
        assertFalse(doc.dirty)
    }
}
