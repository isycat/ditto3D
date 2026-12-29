package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.samplePbrAtWorld
import com.isycat.ditto3d.viewport.PenPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val LEFT = 400f
private const val RIGHT = 600f
private const val MIDDLE = 500f
private const val STROKE = 40f
private const val PAINTED = 0.9f

/** How far the second box is from the first, whose UVs it shares. */
private const val APART = 1.2f

/** Several sets of paint layers on one mesh: one for each material, and more than one look. */
class PaintLooksTest {
    private fun boxes(sameCorners: Boolean = false, scenario: suspend ArtistScene.() -> Unit) = ArtistScene.paint({ doc ->
        doc.sceneFiles.readSceneFile("fbx", twoMaterialBoxes(sameUvs = true, sameCorners = sameCorners)).meshes.single().id
    }) { scenario() }

    /** Paints both boxes at the place that shows the same part of the texture. */
    private suspend fun ArtistScene.redStroke(x: Float) {
        val left = assertNotNull(surfaceAt(LEFT, MIDDLE)).x
        val perPixel = left / (LEFT - MIDDLE)
        val at = if (x == LEFT) LEFT else LEFT + APART / perPixel
        stroke(line(PenPoint(at, MIDDLE - STROKE), PenPoint(at, MIDDLE + STROKE), 8))
    }

    /** Which of the two materials are painted red, in the look that shows. */
    private suspend fun ArtistScene.reds(of: Ditto3dDocument = doc, mesh: Long = meshId): List<Boolean> = listOf(0, 1).map { slot ->
        val left = assertNotNull(surfaceAt(LEFT, MIDDLE), "Nothing there")
        val place = left.copy(x = left.x + APART * slot)
        val set = of.paintSet(mesh, slot)
        val color: Vec3 = if (of === doc) colorAt(place, set) else of.colorAt(place, set)
        color.x > PAINTED && color.y < 1f - PAINTED
    }

    private suspend fun ArtistScene.undo() {
        doc.undo.undo()
        settle()
    }

    private suspend fun ArtistScene.redo() {
        doc.undo.redo()
        settle()
    }

    private suspend fun ArtistScene.reopened(test: suspend (Ditto3dDocument, Long) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val copy = emptyDocument(scope)
        try {
            assertTrue(copy.loadProjectBytes(doc.projectBytes()))
            test(copy, copy.state.order.single())
        } finally {
            copy.close()
            scope.cancel()
        }
    }

    @Test
    fun aLookIsPaintedByItself() = boxes {
        redStroke(LEFT)
        val first = checkNotNull(doc.state.activeObject()).look
        doc.addLook()
        settle()
        assertEquals(listOf(true, false), reds(), "A new look starts as a copy")
        redStroke(RIGHT)
        assertEquals(listOf(true, true), reds())
        doc.chooseLook(first)
        settle()
        assertEquals(listOf(true, false), reds())
        assertEquals(2, doc.texturesByMesh.getValue(meshId).size)
        undo()
        assertEquals(listOf(true, true), reds())
        undo()
        assertEquals(listOf(true, false), reds())
        undo()
        assertTrue(assertNotNull(doc.state.activeObject()).looks.isEmpty())
        assertEquals(listOf(true, false), reds())
        undo()
        assertEquals(listOf(false, false), reds())
        repeat(4) { redo() }
        assertEquals(listOf(true, false), reds())
    }

    @Test
    fun aRemovedLookComesBackWithItsPaint() = boxes {
        doc.addLook()
        settle()
        redStroke(RIGHT)
        val added = checkNotNull(doc.state.activeObject()).look
        doc.removeLook(added)
        settle()
        assertEquals(listOf(false, false), reds())
        doc.addLook()
        settle()
        assertFalse(added == doc.state.activeObject()?.look, "The new look has the place of the removed one")
        repeat(2) { undo() }
        assertEquals(listOf(false, true), reds())
    }

    @Test
    fun allLooksAreInTheProject() = boxes {
        redStroke(LEFT)
        doc.addLook()
        settle()
        redStroke(RIGHT)
        reopened { copy, mesh ->
            assertEquals(listOf(true, true), reds(copy, mesh))
            assertTrue(copy.texturesByMesh.getValue(mesh).all { it.hasAny }, "Paint is there and doesn't show")
            val info = assertNotNull(copy.state.objectById(mesh))
            assertEquals(2, info.looks.size)
            copy.chooseLook(info.looks.first().id)
            copy.awaitIdle()
            assertEquals(listOf(true, false), reds(copy, mesh))
            copy.addLook()
            copy.awaitIdle()
            assertEquals(3, copy.state.objectById(mesh)?.looks?.distinctBy { it.id }?.size)
        }
    }

    @Test
    fun aMaterialKeepsItsSeamsWhenAnotherSharesItsEdges() = boxes(sameCorners = true) {
        brush { it.copy(height = 1f) }
        stroke(line(PenPoint(LEFT, MIDDLE), PenPoint(LEFT, 0f), 20))
        val set = doc.paintSet(meshId)
        suspend fun bumps(of: Ditto3dDocument, on: PaintSet) = assertNotNull(of.paint.readStack(on).second.normal).pixels.copyOf()
        val before = bumps(doc, set)
        assertTrue(before.distinct().size > 1, "Nothing is raised")
        reopened { copy, mesh -> assertEquals(0, differs(before, bumps(copy, set.copy(mesh = mesh)))) }
    }

    @Test
    fun aRemeshAndACopyTakeAllLooksAlong() = boxes {
        redStroke(LEFT)
        doc.addLook()
        settle()
        redStroke(RIGHT)
        doc.voxelRemesh(meshId, "Remesh", 0.05f, 0)
        settle()
        doc.copyActive()
        doc.pasteClipboard()
        settle()
        val copy = checkNotNull(doc.state.activeObjectId)
        assertFalse(copy == meshId)
        assertEquals(listOf(true, true), reds(mesh = copy))
        doc.chooseLook(checkNotNull(doc.state.activeObject()).looks.first().id)
        settle()
        assertEquals(listOf(true, false), reds(mesh = copy))
        assertEquals(listOf(true, true), reds())
    }

    @Test
    fun layersOfTheWholeMeshAreSharedUntilTheyAreSeparated() = boxes {
        // Projects from before materials had layers of their own have one set for the whole mesh.
        doc.state = doc.state.withUpdatedObject(meshId) { it.copy(paintSlots = emptyList()) }
        doc.syncPaintLayers()
        settle()
        redStroke(LEFT)
        assertEquals(listOf(true, true), reds(), "Both materials show the same part of the texture")
        reopened { copy, mesh ->
            assertTrue(assertNotNull(copy.state.objectById(mesh)).paintSlots.isEmpty())
            assertEquals(listOf(true, true), reds(copy, mesh))
        }
        doc.separatePaint()
        settle()
        assertEquals(listOf(true, true), reds())
        brush { it.copy(baseR = 0f, baseB = 1f) }
        redStroke(RIGHT)
        assertEquals(listOf(true, false), reds())
        repeat(2) { undo() }
        assertEquals(listOf(true, true), reds())
        assertEquals(1, doc.texturesByMesh.getValue(meshId).size)
    }

    @Test
    fun aGlbHasThePaintOfEachMaterial() = boxes {
        redStroke(LEFT)
        redStroke(RIGHT)
        val glb = doc.paint.exportPaintedGlb(meshId)
        val length = java.nio.ByteBuffer.wrap(glb, 12, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        val json = glb.decodeToString(20, 20 + length)
        assertEquals(2, Regex("\"baseColorTexture\"").findAll(json).count(), json)
    }
}

private suspend fun Ditto3dDocument.colorAt(place: Vec3, set: PaintSet): Vec3 = actor.runOnKernel { scene ->
    val stack = paint.ensureStackSync(scene, set)
    stack.evaluateDirty()
    checkNotNull(stack.samplePbrAtWorld(set.mesh, place.x, place.y, place.z)).let { Vec3(it.r, it.g, it.b) }
}
