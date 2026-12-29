package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ToolLines
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import kotlinx.coroutines.launch

private const val DIRECTION_EPS = 1e-5f

/** An edge that a click picked, by its number in the kernel. Another step of the history may number the edges anew. */
internal data class PickedEdge(val id: Int, val at: SceneHistory.Point)

/** Keeps the lines that show what a loop cut or a slide would do up to date. The kernel works them out as it does the edit. */
internal class ToolPreview(private val doc: Ditto3dDocument) {
    private var asking = false
    private var again = false

    /** Something changed that the lines may depend on. While the kernel is at work, any number of changes make one more round. */
    fun refresh() {
        if (doc.modelingSession.tool !in setOf(InteractiveModelingTool.LoopCut, InteractiveModelingTool.Slide)) return
        again = true
        if (asking) return
        asking = true
        doc.context.scope.launch {
            try {
                while (again) {
                    again = false
                    update()
                }
            } finally {
                asking = false
            }
        }
    }

    /** The view turned. Only vertices slide by where it looks. */
    fun viewChanged() {
        if (doc.modelingSession.tool == InteractiveModelingTool.Slide && doc.slidesVertices) refresh()
    }

    suspend fun update() {
        val meshId = doc.state.activeObjectId ?: return
        val picked = doc.modelingSession.loopEdge
        if (picked != null && picked.at != doc.history.here) doc.modelingSession = doc.modelingSession.copy(loopEdge = null)
        val asked = doc.modelingSession
        val lines = linesOf(meshId, asked) ?: return
        val now = doc.modelingSession
        if (now.tool == asked.tool && now.loopEdge == asked.loopEdge && doc.state.activeObjectId == meshId) {
            doc.modelingSession = now.copy(lines = lines)
        }
    }

    private suspend fun linesOf(meshId: Long, session: ModelingToolSession): ToolLines? {
        val modeling = doc.primitives.modeling
        return when (session.tool) {
            InteractiveModelingTool.LoopCut ->
                modeling.loopCutLines(meshId, session.startEdge, session.loopCuts, session.loopOffset)
            InteractiveModelingTool.Slide -> if (doc.slidesVertices) {
                modeling.vertexSlideLines(meshId, session.slideFactor, doc.slideGuide(), session.slideClamp)
            } else {
                modeling.edgeSlideLines(meshId, session.slideFactor, session.slideClamp, session.slideEven)
            }
            else -> null
        }
    }
}

/** Whether Slide moves the selected vertices, and not the selected edges. */
internal val Ditto3dDocument.slidesVertices: Boolean get() = state.editContext == EditContext.Vertex

/** Vertices slide along the edge that points most to the right of the view. */
internal fun Ditto3dDocument.slideGuide(): Vec3 {
    val right = camera.facing().cross(Vec3.UNIT_Y)
    return if (right.length() > DIRECTION_EPS) right.normalized() else Vec3.UNIT_X
}
