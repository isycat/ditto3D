package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportPressEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

private const val GUTTER_TEST_TEXTURE = 256
private const val GUTTER_TEST_VIEW_PX = 600
private const val GUTTER_STROKE_START_X = 0.45f
private const val GUTTER_STROKE_STEP_X = 0.03f
private const val GUTTER_STROKE_Y = 0.5f
private const val GUTTER_STROKE_STEPS = 4

/** Regression coverage for UV gutter/seam syncing when topology edits are undone and redone around paint edits. */
class PaintGutterUndoTest {
    @Test fun paintGutterFollowsTopologyEditsAcrossUndo() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = emptyDocument(scope)
        try {
            doc.state = doc.state.copy(
                paintBrush = doc.state.paintBrush.copy(textureResolution = GUTTER_TEST_TEXTURE),
                sceneSymmetry = SymmetrySettings(mirrorX = true),
                uvPrefs = UvPreferencesState(relaxIterations = 2),
            )
            val id = doc.primitives.cube(2f)
            doc.primitives.subdivide(id, 2)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Cube"))
            val set = PaintSet(id)
            doc.paint.readStack(set)
            doc.paint.syncActiveMeshLayers()
            doc.refreshGeometryAfterEdit(id)
            doc.updateCamera { OrbitCamera(yawRad = 0f, pitchRad = 0f, distance = 6f) }
            doc.onViewportResize(GUTTER_TEST_VIEW_PX, GUTTER_TEST_VIEW_PX)
            doc.awaitIdle()

            doc.updateBrushPrefs { it.copy(dyntopoEnabled = true) }
            doc.strokeAcross(ModelToolMode.Sculpt)
            doc.paint.updateBrush {
                it.copy(tool = PaintToolKind.PolygonFill, baseR = 1f, baseG = 0f, baseB = 0f, radius = 0.2f)
            }
            doc.strokeAcross(ModelToolMode.Paint)
            val painted = doc.paintHashes(set)
            val afterPaint = doc.undo.history.size

            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            doc.view.setEditContext(EditContext.Face)
            doc.awaitIdle()
            doc.primitives.setMode(id, MeshMode.Edit)
            doc.primitives.selectAll(id, SelectionDomain.Face)
            Ditto3dMeshDispatcher.runTopologyAction(doc, "poke")
            doc.awaitIdle()
            doc.strokeAcross(ModelToolMode.Paint)
            val repainted = doc.paintHashes(set)
            val afterRepaint = doc.undo.history.size

            doc.undo.jumpTo(afterPaint)
            doc.awaitIdle()
            assertEquals(painted, doc.paintHashes(set), "UV gutter must match pre-poke paint after undo")

            doc.undo.jumpTo(afterRepaint)
            doc.awaitIdle()
            assertEquals(repainted, doc.paintHashes(set), "UV gutter must match post-poke paint after redo")
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.strokeAcross(mode: ModelToolMode) {
        studio.setToolMode(mode)
        awaitIdle()
        interaction.onPrimaryPress(ViewportPressEvent(normX = GUTTER_STROKE_START_X, normY = GUTTER_STROKE_Y))
        awaitIdle()
        for (step in 1..GUTTER_STROKE_STEPS) {
            val x = GUTTER_STROKE_START_X + step * GUTTER_STROKE_STEP_X
            interaction.onPrimaryDrag(
                ViewportDragEvent(x, GUTTER_STROKE_Y, GUTTER_STROKE_STEP_X * GUTTER_TEST_VIEW_PX, 0f, shift = false, ctrl = false),
            )
            awaitIdle()
        }
        interaction.onPrimaryRelease(wasDrag = true)
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.paintHashes(set: PaintSet): List<Int?> {
        val (_, textures) = paint.readStack(set)
        return listOf(textures.baseColor, textures.aorm).map { it?.pixels?.contentHashCode() }
    }
}
