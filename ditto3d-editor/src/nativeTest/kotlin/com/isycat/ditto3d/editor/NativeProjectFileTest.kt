package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.SkeletonClip
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val MESHES = 600
private const val WAIT_MS = 60_000L

/** The desktop app reads a project from its file piece by piece, and writes a large one the same way. */
class NativeProjectFileTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private fun withDocuments(check: suspend (() -> Ditto3dDocument, FilePath) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val extensions = HostExtensions.of(listOf(Ditto3dExtension()))
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, emptyList(), null)
        val host = HostDocuments("ditto3D", extensions, Log(), NoDialogs, scope, null, settings, onQuit = {}, platform = systemHost)
        val directory = systemHost.files.temporaryDirectory("ditto3d-project")
        val opened = ArrayList<Ditto3dDocument>()
        try {
            check({ Ditto3dDocument.createEmpty(host.documentContext).also(opened::add) }, directory.resolve("Projekt ü.ditto3d"))
        } finally {
            opened.forEach { it.close() }
            for (entry in systemHost.files.entries(directory)) systemHost.files.delete(entry.path)
            systemHost.files.delete(directory)
            host.documentContext.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.addCube(): Long {
        val id = primitives.cube(2f)
        state = state.withAddedObject(primitives.objectInfo(id, "Cube"))
        return id
    }

    private suspend fun Ditto3dDocument.settle(host: Job) = withTimeout(WAIT_MS) {
        while (true) {
            val running = host.children.filter { it.isActive && it !in resident }.toList().ifEmpty { return@withTimeout }
            running.forEach { it.join() }
        }
    }

    private var resident = emptySet<Job>()

    private suspend fun Ditto3dDocument.saveTo(file: FilePath, atOnce: Long): ByteArray = history.unrecorded {
        val project = exportProject()
        try {
            project.write(systemHost.files, file, atOnce)
            project.toByteArray()
        } finally {
            project.free()
        }
    }

    @Test
    fun aProjectWrittenInPiecesOpensWithItsPaintAndSkeleton() = withDocuments { document, file ->
        val doc = document()
        val jobs = checkNotNull(doc.context.scope.coroutineContext[Job])
        resident = jobs.children.toSet()
        doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(textureResolution = 64))
        val cube = doc.addCube()
        // The UVs of the cube need one tile, and the file remembers that there are two.
        doc.paint.setUdimGrid(2, 1)
        doc.settle(jobs)
        val rig = Ditto3dHierarchyOps.addSkeletonObject(doc, cube)
        Ditto3dRigWeightOps.addChildBone(doc)
        doc.settle(jobs)
        systemHost.files.write(file, byteArrayOf(1))

        val bytes = doc.saveTo(file, atOnce = 0L)
        assertContentEquals(bytes, systemHost.files.read(file))
        assertEquals(listOf(file.name), systemHost.files.entries(file.parent!!).map { it.path.name })

        val copy = document()
        copy.loadSceneFile("ditto3d", "Saved", openSceneFile(copy.context, file))
        val (mesh, skeleton) = copy.state.order
        val before = doc.paint.stacks.getValue(PaintSet(cube))
        val after = copy.paint.stacks.getValue(PaintSet(mesh))
        assertEquals(2 to 1, after.udimCols to after.udimRows)
        assertEquals(before.width to before.height, after.width to after.height)
        assertEquals(doc.bonesBySkeletonId[rig], copy.bonesBySkeletonId[skeleton])
        assertEquals(mesh, copy.state.objectById(skeleton)?.targetGroupId)
        assertContentEquals(bytes, copy.saveTo(file, Long.MAX_VALUE), "Saved again, the file is the same")
    }

    @Test
    fun theClipsOfASkeletonStayInItsProject() = withDocuments { document, file ->
        val doc = document()
        val clips = listOf(SkeletonClip("Lift", 2f), SkeletonClip("Slide", 1f))
        doc.loadSceneFile("fbx", "Square", LIFTED_SQUARE.encodeToByteArray().asSource())
        val rig = doc.state.objectsById.values.single { it.kind == SceneObjectKind.Skeleton }.id
        assertEquals(clips, doc.clips.of(rig))
        doc.saveTo(file, Long.MAX_VALUE)
        val copy = document()
        copy.loadSceneFile("ditto3d", "Saved", openSceneFile(copy.context, file))
        assertEquals(clips, copy.clips.of(copy.state.objectsById.values.single { it.kind == SceneObjectKind.Skeleton }.id))
    }

    @Test
    fun allMeshesOfALargeSceneAreOpened() = withDocuments { document, file ->
        val doc = document()
        val ids = List(MESHES) { doc.primitives.cube(0.1f) }
        doc.state = ids.fold(doc.state) { state, id -> state.withAddedObject(SceneObjectInfo(id, "Cube $id"), select = false) }
        doc.saveTo(file, Long.MAX_VALUE)
        val copy = document()
        copy.loadSceneFile("ditto3d", "Saved", openSceneFile(copy.context, file))
        assertEquals(MESHES, copy.state.order.size)
    }

    @Test
    fun aProjectThatCannotBeWrittenLeavesTheOldFile() = withDocuments { _, file ->
        systemHost.files.write(file, byteArrayOf(7))
        val broken = object : ProjectPiece {
            override val size = 1L
            override fun copyInto(target: ByteArray, targetOffset: Int, from: Long, count: Int) = error("No more")
        }
        assertFailsWith<IllegalStateException> { writeInChunks(systemHost.files, file, ProjectFile(listOf(broken))) }
        assertContentEquals(byteArrayOf(7), systemHost.files.read(file))
        assertEquals(1, systemHost.files.entries(file.parent!!).size)
    }

    @Test
    fun aDamagedProjectIsRefused() = withDocuments { document, _ ->
        val doc = document()
        val source: ProjectSource = ByteArray(200) { it.toByte() }.asSource()
        assertFailsWith<IllegalStateException> { doc.loadSceneFile("ditto3d", "Broken", source) }
        assertNull(doc.state.activeObjectId)
    }
}
