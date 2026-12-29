package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.SkeletonClip
import com.isycat.ditto3d.kernel.MeshExportFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The clips that a file brings stay with their skeleton. */
class SkeletonClipsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()
    private val clips = listOf(SkeletonClip("Lift", 2f), SkeletonClip("Slide", 1f))

    private fun document() = emptyDocument(scope).also(documents::add)

    private fun scenes(test: suspend () -> Unit) = runBlocking {
        try {
            test()
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
        }
    }

    private suspend fun liftedSquare() = document().also {
        assertTrue(it.loadSceneFile("fbx", "Square", LIFTED_SQUARE.toByteArray().asSource()))
        it.setSceneMacroMode(MacroMode.Rig)
        it.awaitIdle()
    }

    private fun Ditto3dDocument.only(kind: SceneObjectKind): SceneObjectInfo = state.objectsById.values.single { it.kind == kind }
    private val Ditto3dDocument.rig get() = only(SceneObjectKind.Skeleton).id
    private val Ditto3dDocument.square get() = only(SceneObjectKind.Mesh).id

    /** The keys of the clips are in this file, so two that are the same have the same motion. */
    private suspend fun Ditto3dDocument.glb() = exportMesh(square, MeshExportFormat.Glb)

    @Test
    fun clipsStayInProjectsFilesAndCopies() = scenes {
        val doc = liftedSquare()
        assertEquals(clips, doc.clips.of(doc.rig))
        val saved = document()
        assertTrue(saved.loadProjectBytes(doc.projectBytes()))
        assertEquals(clips, saved.clips.of(saved.rig))
        assertContentEquals(doc.glb(), saved.glb(), "A project keeps the motion")
        for (format in listOf(MeshExportFormat.Fbx, MeshExportFormat.Glb)) {
            val copy = document()
            assertTrue(copy.loadSceneFile(format.fileExtension(), "Copy", saved.exportMesh(saved.square, format).asSource()))
            assertEquals(clips, copy.clips.of(copy.rig), "$format")
        }
        val rig = doc.rig
        doc.selectObject(rig)
        doc.duplicateActive()
        doc.awaitIdle()
        val copy = doc.state.objectsById.values.single { it.kind == SceneObjectKind.Skeleton && it.id != rig }
        assertEquals(clips, doc.clips.of(copy.id))
    }

    @Test
    fun clipsStayThroughBoneEditsAndUndo() = scenes {
        val doc = liftedSquare()
        val before = doc.glb()
        doc.poseBoneEuler(doc.skeletonBones.single().id, 0f, 0f, 90f)
        doc.awaitIdle()
        Ditto3dRigWeightOps.addChildBone(doc)
        doc.awaitIdle()
        assertEquals(2, doc.skeletonBones.size)
        val edited = doc.glb()
        assertEquals(clips, document().also { it.loadSceneFile("glb", "Edited", edited.asSource()) }.let { it.clips.of(it.rig) })
        repeat(2) { doc.history.undo() }
        doc.awaitIdle()
        assertContentEquals(before, doc.glb())
        repeat(2) { doc.history.redo() }
        doc.awaitIdle()
        assertContentEquals(edited, doc.glb())
        assertEquals(clips, doc.clips.of(doc.rig))
    }
}
