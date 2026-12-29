package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.foreign.ValueLayout
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SURFACE_VERTEX_WORDS = 12L
private const val SURFACE_NORMAL_WORD = 3L

/** Regression coverage ensuring temporary Sculpt/Edit mesh-mode switches restore the document's active mode. */
class TemporaryMeshModeUndoTest {
    @Test fun sculptMenuActionFromEditModeRestoresEditShading() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = emptyDocument(scope)
        try {
            val id = doc.primitives.cube(2f)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Cube"))
            doc.refreshGeometryAfterEdit(id)
            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            doc.view.setEditContext(EditContext.Face)
            doc.awaitIdle()
            doc.primitives.setMode(id, MeshMode.Edit)
            doc.primitives.selectAll(id, SelectionDomain.Face)

            val beforeNormals = doc.packedSurfaceNormals(id)
            Ditto3dMeshDispatcher.runSculptMenuAction(doc, "mask-normal")
            doc.awaitIdle()
            val afterNormals = doc.packedSurfaceNormals(id)
            assertEquals(
                beforeNormals,
                afterNormals,
                "Running a Sculpt menu action while in MeshEdit must restore MeshEdit shading instead of leaking Sculpt mode",
            )
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.packedSurfaceNormals(id: Long): List<Int> = actor.runOnKernel { scene ->
        val view = scene.surface.syncSurfaceRenderView(id)
        List(view.triCount * 3) { corner ->
            val v = view.triIndices.getAtIndex(ValueLayout.JAVA_INT, corner.toLong()) * SURFACE_VERTEX_WORDS
            view.moonshineVertices.getAtIndex(ValueLayout.JAVA_INT, v + SURFACE_NORMAL_WORD)
        }.sorted()
    }
}
