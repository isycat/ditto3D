package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.projectToPixel
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.PenPoint
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportPressEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Clicks and strokes that come while something else is still going on. */
class InputOrderTest {
    @Test fun strokesDrawnFasterThanTheKernelAreAllThere() = ArtistScene.paint({ it.primitives.sphere() }) {
        press(0.35f)
        settle()
        whileTheKernelIsBusy {
            drag(0.40f)
            drag(0.45f)
            release()
            press(0.55f, y = 0.4f)
            drag(0.65f, y = 0.4f)
            release()
            press(0.5f, y = 0.65f)
            release()
        }
        assertTrue(redAt(445f, 500f) > 0.5f, "The end of the first stroke")
        assertTrue(redAt(550f, 400f) > 0.5f, "The start of the second")
        assertTrue(redAt(645f, 400f) > 0.5f, "The end of the second")
        assertTrue(redAt(500f, 650f) > 0.5f, "The dab after it")
        assertTrue(redAt(500f, 500f) < 0.1f, "Nothing between them")
        assertFalse(doc.history.inGesture)
        assertFalse(doc.interaction.isInteractiveDragActive)
        assertEquals(3, doc.undo.history.size)
    }

    @Test fun escapeDropsOnlyTheStrokeThatIsBeingDrawn() = ArtistScene.paint({ it.primitives.sphere() }) {
        press(0.35f)
        settle()
        whileTheKernelIsBusy {
            drag(0.45f)
            release()
            press(0.55f, y = 0.4f)
            drag(0.60f, y = 0.4f)
            assertTrue(doc.interaction.cancelActiveDrag())
            drag(0.65f, y = 0.4f)
            release()
        }
        assertTrue(redAt(445f, 500f) > 0.5f)
        assertTrue(redAt(550f, 400f) < 0.1f)
        assertEquals(1, doc.undo.history.size)
        stroke(line(PenPoint(550f, 400f, 1f), PenPoint(650f, 400f, 1f), 8))
        assertTrue(redAt(550f, 400f) > 0.5f)
    }

    @Test fun measuringLeavesTheMeshAlone() = ArtistScene.paint({ it.primitives.sphere() }) {
        for (mode in listOf(ModelToolMode.Paint, ModelToolMode.Sculpt)) {
            doc.studio.setToolMode(mode)
            settle()
            val steps = doc.undo.history.size
            Ditto3dMeasureTool.toggle(doc)
            press(0.5f)
            drag(0.55f)
            release()
            doc.interaction.onPrimaryClick(0.5f, 0.5f, shift = false, ctrl = false)
            settle()
            assertEquals(steps, doc.undo.history.size)
            assertTrue(doc.measureSession.featureA != null)
            Ditto3dMeasureTool.close(doc)
        }
    }

    @Test fun escapeTakesAWeightStrokeBack() = ArtistScene.paint({ it.primitives.sphere() }) {
        Ditto3dHierarchyOps.addSkeletonObject(doc)
        settle()
        repeat(2) {
            doc.studio.addSkeletonBone()
            settle()
        }
        doc.studio.bindSkinWeights()
        settle()
        doc.state = doc.state.copy(macroMode = MacroMode.Rig)
        Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.WeightPaint)
        doc.weightBrush = doc.weightBrush.copy(op = WeightBrushOp.Set, targetWeight = 1f, strength = 1f, radius = 0.4f)
        doc.selectedBoneIndex = 0
        settle()
        val steps = doc.undo.history.size
        val before = weights()

        press(0.4f)
        settle()
        drag(0.45f)
        settle()
        assertTrue(before != weights(), "The stroke paints")
        assertTrue(doc.interaction.cancelActiveDrag())
        drag(0.55f)
        release()
        settle()
        assertEquals(before, weights())
        assertEquals(steps, doc.undo.history.size)

        press(0.4f)
        whileTheKernelIsBusy {
            drag(0.45f)
            doc.interaction.cancelActiveDrag()
            release()
            press(0.6f)
            drag(0.62f)
            release()
        }
        assertEquals(steps + 1, doc.undo.history.size)
        assertFalse(doc.history.inGesture)
        doc.undo.undo()
        settle()
        assertEquals(before, weights())
    }

    @Test fun drawingQuadsEndsWithTheMeshTheyBelongTo() = ArtistScene.paint({ it.primitives.sphere() }) {
        Ditto3dRetopoTool.startNewRetopoMesh(doc, meshId)
        settle()
        val drawn = checkNotNull(doc.state.activeObjectId)
        for (x in listOf(0.45f, 0.5f)) doc.interaction.onPrimaryClick(x, 0.5f, shift = false, ctrl = false).also { settle() }
        assertEquals(2, doc.retopoSession.pendingPoints.size)
        val triangles = doc.state.objectById(meshId)!!.triangleCount

        doc.selectObject(meshId)
        settle()
        assertFalse(doc.retopoSession.isActive)
        assertEquals(0, doc.retopoSession.pendingPoints.size)
        for ((x, y) in listOf(0.45f to 0.45f, 0.5f to 0.45f, 0.5f to 0.5f, 0.45f to 0.5f)) {
            doc.interaction.onPrimaryClick(x, y, shift = false, ctrl = false)
            settle()
        }
        assertEquals(triangles, doc.state.objectById(meshId)!!.triangleCount)
        assertEquals(0, doc.state.objectById(drawn)!!.triangleCount)
    }

    @Test fun aLoopCutFromTheKeyboardCutsTheSelectedEdge() = ArtistScene.paint({ it.primitives.cube(2f) }) {
        doc.studio.setToolMode(ModelToolMode.MeshEdit)
        settle()
        Ditto3dModelingTool.activate(doc, InteractiveModelingTool.LoopCut)
        doc.modelingSession = doc.modelingSession.copy(loopCuts = 2)
        val whole = doc.state.objectById(meshId)!!.triangleCount
        // The right side of the front face.
        val edge = (500..999).first { x -> surface(x.toFloat()) && !surface(x + 1f) } / 1000f
        doc.interaction.onPrimaryClick(edge, 0.5f, shift = false, ctrl = false)
        settle()
        assertEquals(whole, doc.state.objectById(meshId)!!.triangleCount, "The click only places the cut")
        Ditto3dModelingTool.commitActive(doc)
        settle()
        assertTrue(doc.state.objectById(meshId)!!.triangleCount > whole, "Apply cuts")

        val other = doc.primitives.cube(2f)
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(other, "Other")).copy(editContext = EditContext.Edge)
        settle()
        // The top of the front face, which runs along X.
        val (pxX, pxY) = checkNotNull(doc.camera.projectToPixel(Vec3(0f, 1f, 1f), VIEW, VIEW))
        val viewProjection = doc.camera.viewProjectionMatrix(1f)
        val pick = ElementPick(viewProjection, pxX / VIEW * 2f - 1f, 1f - pxY / VIEW * 2f, 0.05f, edge = true)
        doc.input.setSelected(other, SelectionDomain.Edge, doc.input.pickElementNdc(other, pick), true)
        Ditto3dModelingTool.activate(doc, InteractiveModelingTool.LoopCut)
        doc.interaction.onPrimaryClick(0.02f, 0.02f, shift = false, ctrl = false)
        settle()
        assertFalse(doc.modelingSession.isActive, "A click beside the mesh applies the cut that shows")
        val across = places(other).map { abs(it.x) }.filter { it < 0.9f }
        assertTrue(across.isNotEmpty() && across.all { abs(it - 1f / 3f) < 0.01f }, "Cut across X at $across")
    }

    @Test fun aLoopCutShowsWhereItGoes() = ArtistScene.paint({ it.primitives.cube(2f) }) {
        doc.studio.setToolMode(ModelToolMode.MeshEdit)
        settle()
        val whole = doc.state.objectById(meshId)!!.triangleCount
        fun loop() = checkNotNull(doc.modelingSession.lines).new.toList().chunked(3).map { (x, y, z) -> Vec3(x, y, z) }
        fun clickTheTop() {
            val (x, y) = checkNotNull(doc.camera.projectToPixel(Vec3(0f, 1f, 1f), VIEW, VIEW))
            doc.interaction.onPrimaryClick(x / VIEW, y / VIEW, shift = false, ctrl = false)
        }
        Ditto3dModelingTool.activate(doc, InteractiveModelingTool.LoopCut)
        settle()
        assertFalse(doc.modelingSession.isReady, "No edge is picked")
        Ditto3dModelingTool.commitActive(doc)
        settle()
        assertEquals(whole, doc.state.objectById(meshId)!!.triangleCount)

        clickTheTop()
        settle()
        assertTrue(doc.modelingSession.isReady)
        assertEquals(8, loop().size)
        assertTrue(loop().all { abs(it.x) < 1e-5f })
        doc.modelingSession = doc.modelingSession.copy(loopOffset = 0.5f)
        doc.toolPreview.refresh()
        settle()
        val shown = loop()
        assertTrue(shown.all { abs(abs(it.x) - 0.5f) < 1e-5f })
        Ditto3dModelingTool.commitActive(doc)
        settle()
        assertNull(doc.modelingSession.lines)
        assertTrue(places(meshId).toSet().containsAll(shown), "The cut is where it was shown")

        // Undoing numbers the edges anew, so the pick is gone with it.
        Ditto3dModelingTool.activate(doc, InteractiveModelingTool.LoopCut)
        clickTheTop()
        settle()
        assertTrue(doc.modelingSession.loopEdge != null)
        doc.undo.undo()
        settle()
        assertNull(doc.modelingSession.loopEdge)
        assertFalse(doc.modelingSession.isReady)
    }

    @Test fun aSlideShowsTheOldAndTheNewPlace() = ArtistScene.paint({ it.primitives.cube(2f) }) {
        doc.studio.setToolMode(ModelToolMode.MeshEdit)
        doc.view.setEditContext(EditContext.Edge)
        settle()
        val (x, y) = checkNotNull(doc.camera.projectToPixel(Vec3(0f, 1f, 1f), VIEW, VIEW))
        Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Slide)
        settle()
        assertEquals(0, doc.modelingSession.lines!!.new.size, "Nothing is selected")
        doc.interaction.onPrimaryClick(x / VIEW, y / VIEW, shift = false, ctrl = false)
        settle()
        val lines = checkNotNull(doc.modelingSession.lines)
        fun ends(of: FloatArray) = of.toList().chunked(3).map { (a, b, c) -> Vec3(a, b, c) }
        assertEquals(setOf(Vec3(-1f, 1f, 1f), Vec3(1f, 1f, 1f)), ends(lines.old).toSet())
        assertEquals(2, ends(lines.new).size)
        Ditto3dModelingTool.commitActive(doc)
        settle()
        assertTrue(places(meshId).toSet().containsAll(ends(lines.new)), "The edge is where it was shown")

        doc.view.setEditContext(EditContext.Vertex)
        Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Slide)
        settle()
        val corner = ends(lines.new).first()
        val (cornerX, cornerY) = checkNotNull(doc.camera.projectToPixel(corner, VIEW, VIEW))
        doc.interaction.onPrimaryClick(cornerX / VIEW, cornerY / VIEW, shift = false, ctrl = false)
        settle()
        val around = checkNotNull(doc.modelingSession.lines)
        assertEquals(3, ends(around.old).count { it == corner })
        Ditto3dModelingTool.commitActive(doc)
        settle()
        assertTrue(places(meshId).toSet().containsAll(ends(around.new)))
    }

    private suspend fun ArtistScene.places(mesh: Long): List<Vec3> = doc.actor.runOnKernel { scene ->
        val view = scene.surface.syncSurfaceRenderView(mesh)
        List(view.triCount * 3) { corner ->
            val vertex = view.triIndices.getAtIndex(ValueLayout.JAVA_INT, corner.toLong()) * 12L
            Vec3(
                view.moonshineVertices.getAtIndex(ValueLayout.JAVA_FLOAT, vertex),
                view.moonshineVertices.getAtIndex(ValueLayout.JAVA_FLOAT, vertex + 1),
                view.moonshineVertices.getAtIndex(ValueLayout.JAVA_FLOAT, vertex + 2),
            )
        }
    }

    private suspend fun ArtistScene.surface(x: Float): Boolean = surfaceAt(x, 500f) != null

    private suspend fun ArtistScene.weights(): Int = doc.projectBytes().contentHashCode()

    private fun ArtistScene.press(x: Float, y: Float = 0.5f) =
        doc.interaction.onPrimaryPress(ViewportPressEvent(normX = x, normY = y, pressure = 1f))

    private fun ArtistScene.drag(x: Float, y: Float = 0.5f) =
        doc.interaction.onPrimaryDrag(ViewportDragEvent(x, y, dxPx = 10f, dyPx = 0f, shift = false, ctrl = false, pressure = 1f))

    private fun ArtistScene.release() = doc.interaction.onPrimaryRelease(wasDrag = true)

    /** Makes everything that [input] asks of the kernel wait until all of it has come in. */
    private suspend fun ArtistScene.whileTheKernelIsBusy(input: () -> Unit) {
        val started = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        val holder = CoroutineScope(Dispatchers.IO).launch {
            doc.actor.runOnKernel {
                started.complete(Unit)
                runBlocking { done.await() }
            }
        }
        started.await()
        try {
            input()
        } finally {
            done.complete(Unit)
        }
        holder.join()
        settle()
    }

    private companion object {
        const val VIEW = 1000
    }
}
