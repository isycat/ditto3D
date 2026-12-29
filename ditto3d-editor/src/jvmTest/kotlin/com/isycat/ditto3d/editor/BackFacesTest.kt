package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.MeshExportFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val OUTLINE = 1

/** Each material of a mesh can hide the backs of its faces. */
class BackFacesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()

    private fun document() = emptyDocument(scope).also(documents::add)

    /** A box with a body and an outline. */
    private fun boxes(test: suspend Ditto3dDocument.(Long) -> Unit) = runBlocking {
        try {
            val doc = document()
            val file = twoMaterialBoxes(sameUvs = true, listOf("body", "outline"))
            assertTrue(doc.loadSceneFile("fbx", "Boxes", file.asSource()))
            doc.awaitIdle()
            doc.test(doc.state.order.single())
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
        }
    }

    private fun Ditto3dDocument.hidden(id: Long = state.order.single()) =
        checkNotNull(state.objectById(id)).materials.filter { it.hidesBacks }.map { it.name }

    @Test
    fun theChoiceCanBeUndoneAndGoesIntoCopies() = boxes { mesh ->
        assertEquals(listOf("body", "outline"), state.objectById(mesh)?.materials?.map { it.name })
        assertEquals(emptyList(), hidden())
        setHidesBacks(mesh, OUTLINE, true)
        awaitIdle()
        assertEquals(listOf("outline"), hidden())
        undo.undo()
        awaitIdle()
        assertEquals(emptyList(), hidden())
        undo.redo()
        awaitIdle()
        assertEquals(listOf("outline"), hidden())

        duplicateActive()
        awaitIdle()
        val copy = checkNotNull(state.activeObjectId)
        assertEquals(listOf("outline"), hidden(copy))
        setHidesBacks(copy, OUTLINE, false)
        awaitIdle()
        assertEquals(listOf("outline"), hidden(mesh), "Only the copy changed")
    }

    @Test
    fun aLockedObjectKeepsIt() = boxes { mesh ->
        toggleLock(mesh)
        awaitIdle()
        setHidesBacks(mesh, OUTLINE, true)
        awaitIdle()
        assertEquals(emptyList(), hidden())
    }

    @Test
    fun projectsAndGlbFilesKeepIt() = boxes { mesh ->
        val before = document()
        assertTrue(before.loadProjectBytes(projectBytes()))
        assertEquals(emptyList(), before.hidden())

        setHidesBacks(mesh, OUTLINE, true)
        awaitIdle()
        val project = document()
        assertTrue(project.loadProjectBytes(projectBytes()))
        assertEquals(listOf("outline"), project.hidden())
        for (glb in listOf(exportMesh(mesh, MeshExportFormat.Glb), paint.exportPaintedGlb(mesh))) {
            val copy = document()
            assertTrue(copy.loadSceneFile("glb", "Copy", glb.asSource()))
            assertEquals(listOf("outline"), copy.hidden())
        }
    }

    @Test
    fun aMeshWithoutMaterialsHasOneChoice() = boxes {
        val cube = primitives.cube(2f)
        state = state.withAddedObject(primitives.objectInfo(cube, "Cube"))
        assertEquals(listOf(""), state.objectById(cube)?.materials?.map { it.name })
        setHidesBacks(cube, 0, true)
        awaitIdle()
        assertEquals(listOf(""), hidden(cube))
        assertTrue(primitives.objectInfo(cube, "Cube").materials.single().hidesBacks)
    }
}
