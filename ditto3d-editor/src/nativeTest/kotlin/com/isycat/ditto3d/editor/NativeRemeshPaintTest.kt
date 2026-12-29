package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val VOXEL = 0.05f
private const val FINE_VOXEL = 0.012f
private const val BYTE = 0xFF
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val SHARE_TOLERANCE = 0.04f
private const val SAME_SHARE = 0.01f
private const val PICTURE = 64
private const val RED = 0xFFFF0000.toInt()
private const val GREEN = 0xFF00FF00.toInt()
private const val TILTED = 0xFFCC80E6.toInt()
private const val MATERIAL_SHARE = 0.1f
private const val LOAD_POLLS = 100
private const val LOAD_POLL_MS = 100L

/** The native app's own calls: a voxel remesh takes the paint along, is one undo step, and survives a closing document. */
class NativeRemeshPaintTest {
    private data class Look(val triangles: Int, val pixels: List<Int>)

    /** Jobs of the host that last as long as the app. */
    private var resident = emptySet<Job>()

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private fun withNewScene(check: suspend (Ditto3dDocument, Long) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val extensions = HostExtensions.of(listOf(Ditto3dExtension()))
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, emptyList(), null)
        val docs = HostDocuments(
            "ditto3D",
            extensions,
            Log(),
            NoDialogs,
            scope,
            null,
            settings,
            onQuit = {},
            platform = systemHost,
            newMakesDocument = true,
        )
        try {
            docs.new(extensions.files.filterIsInstance<Ditto3dDocumentType>().single())
            val doc = assertIs<Ditto3dDocument>(docs.front)
            repeat(LOAD_POLLS) { if (!doc.hasRenderedFrame) delay(LOAD_POLL_MS) }
            assertTrue(doc.hasRenderedFrame, "The new scene never appeared")
            delay(LOAD_POLL_MS)
            resident = checkNotNull(doc.context.scope.coroutineContext[Job]).children.toSet()
            check(doc, assertNotNull(doc.state.activeObjectId))
        } finally {
            docs.documentContext.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.awaitIdle() {
        val job = checkNotNull(context.scope.coroutineContext[Job])
        while (true) {
            val running = job.children.filterNot { it in resident }.toList()
            if (running.isEmpty()) return
            running.forEach { it.join() }
        }
    }

    private suspend fun Ditto3dDocument.look(id: Long): Look {
        val textures = paint.readStack(paintSet(id)).second
        val pixels = checkNotNull(textures.baseColor).pixels + checkNotNull(textures.aorm).pixels
        return Look(checkNotNull(state.objectById(id)).triangleCount, pixels.toList())
    }

    /** How much of the texture shows the red strokes rather than the green under them. Red is the first or the last byte. */
    private fun Look.redShare(): Float {
        val base = pixels.take(pixels.size / 2)
        return base.count { maxOf(it and BYTE, it shr RED_SHIFT and BYTE) > (it shr GREEN_SHIFT and BYTE) }.toFloat() / base.size
    }

    private suspend fun Ditto3dDocument.paintTwoLayers(id: Long) {
        paint.editActive(LayerEdit.Fill(FillLayerConfig(baseR = 0f, baseG = 0.6f, baseB = 0f)), "Fill")
        awaitIdle()
        paint.editActive(LayerEdit.Paint, "Layer")
        awaitIdle()
        val brush = PaintBrushState(baseR = 1f, baseG = 0f, baseB = 0f, strength = 1f)
        val layer = paint.readLayers(paintSet(id)).last().id
        paint.runEdit(paintSet(id), LayerEdit.Dabs2d(listOf(0.3f to 0.4f, 0.5f to 0.5f, 0.7f to 0.6f), 0.2f, brush, layer))
    }

    @Test
    fun aRemeshKeepsThePaintAndIsOneExactStep() = withNewScene { doc, id ->
        doc.paintTwoLayers(id)
        val before = doc.look(id)
        val steps = doc.undo.history.size
        doc.voxelRemesh(id, "Remesh", VOXEL, 0)
        doc.awaitIdle()
        val after = doc.look(id)
        println("Red share ${before.redShare()} then ${after.redShare()}, triangles ${before.triangles} then ${after.triangles}")
        assertEquals(steps + 1, doc.undo.history.size)
        assertNotEquals(before.triangles, after.triangles)
        assertTrue(before.redShare() > SHARE_TOLERANCE, "No red strokes")
        assertTrue(after.redShare() > SHARE_TOLERANCE, "The red strokes are gone")
        repeat(3) {
            doc.undo.undo()
            doc.awaitIdle()
            assertEquals(before, doc.look(id), "undone")
            doc.undo.redo()
            doc.awaitIdle()
            assertEquals(after, doc.look(id), "redone")
        }
    }

    @Test
    fun aRemeshModifierAndNodeKeepThePaint() = withNewScene { doc, id ->
        doc.paintTwoLayers(id)
        val before = doc.look(id)
        val source = GeoNodeItem(1, GeoNodeKind.SceneObject, 0f, 0f, params = encodeSceneMeshIdParams(id))
        val remesh = GeoNodeItem(2, GeoNodeKind.VoxelRemesh, 0f, 0f, in0 = 1, params = listOf(VOXEL, 0f))
        doc.setGeoGraph(GeoNodesGraphState(listOf(source, remesh), outputNodeId = 2, selectedNodeId = null, nextNodeId = 3))
        doc.evaluateGeoNodesGraph(spawnNew = true)
        doc.awaitIdle()
        val made = doc.look(doc.geoGraphState.targetMeshId)
        assertNotEquals(before.triangles, made.triangles)
        assertEquals(before.redShare(), made.redShare(), SAME_SHARE)

        doc.addObjectModifier(id, ObjectModifierKind.VoxelRemesh)
        doc.awaitIdle()
        val live = doc.look(id)
        doc.applyObjectModifier(id, doc.objectModifiers.getValue(id).single())
        doc.awaitIdle()
        val after = doc.look(id)
        assertNotEquals(before.triangles, after.triangles)
        assertTrue(after.redShare() > SHARE_TOLERANCE, "The red strokes are gone")
        doc.undo.undo()
        doc.awaitIdle()
        assertTrue(live == doc.look(id), "Undo did not bring back the live modifier and the paint")
    }

    @Test
    fun materialsOnTheSamePlaceKeepTheirTexturesThroughARemesh() = withNewScene { doc, _ ->
        val mesh = doc.sceneFiles.readSceneFile("fbx", twoMaterialBoxes(sameUvs = true)).meshes.single()
        val id = mesh.id
        fun flat(argb: Int) = Texture2D(PICTURE, PICTURE, IntArray(PICTURE * PICTURE) { argb })
        val imported = listOf(PbrTextureSet(baseColor = flat(RED), normal = flat(TILTED)), PbrTextureSet(baseColor = flat(GREEN)))
        doc.texturesByMesh = doc.texturesByMesh + (id to imported)
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Boxes").copy(paintSlots = mesh.materialNames), select = true)
        doc.voxelRemesh(id, "Remesh", VOXEL, 0)
        doc.awaitIdle()
        val (first, second) = doc.texturesByMesh.getValue(id)
        fun PbrTextureSet.greenShare() = checkNotNull(baseColor).pixels.let { base ->
            base.count { it shr GREEN_SHIFT and BYTE == BYTE }.toFloat() / base.size
        }
        assertEquals(0f, first.greenShare(), "The red material shows the green one")
        assertTrue(second.greenShare() > MATERIAL_SHARE, "The green material lost its textures")
        val normals = checkNotNull(first.normal).pixels.toList()
        val flatNormal = normals.groupingBy { it }.eachCount().values.max()
        assertTrue(flatNormal < normals.size * (1 - MATERIAL_SHARE), "The normal map is gone")

        doc.undo.undo()
        doc.awaitIdle()
        val undone = doc.texturesByMesh.getValue(id).map { it.greenShare() }
        assertEquals(listOf(0f, 1f), undone, "Undo shows other textures than the model came with")
    }

    @Test
    fun closingADocumentWaitsForItsRemesh() = repeat(5) {
        var closing: Job? = null
        withNewScene { doc, id ->
            doc.paintTwoLayers(id)
            doc.voxelRemesh(id, "Remesh", FINE_VOXEL, 2)
            doc.close()
            closing = doc.platform.closing
        }
        runBlocking { assertNotNull(closing).join() }
    }
}
