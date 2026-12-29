package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BisectToolParams
import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SnapTargetKind
import com.isycat.ditto3d.core.ToolLines
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayQuery
import kotlinx.coroutines.launch

internal const val MAX_LOOP_CUTS = 16
internal const val MAX_LOOP_OFFSET = 0.95f
private const val DEFAULT_SLIDE_FACTOR = 0.25f
private const val DEFAULT_BRIDGE_SEGS = 2
internal const val MAX_BRIDGE_SEGS = 12
private const val DEFAULT_GRID_SPAN = 2
private const val EDGE_PICK_NDC_RADIUS = 0.06f
private const val PLANE_NORM_EPS = 1e-5f
internal const val BISECT_CLICK_COUNT = 2
private const val KNIFE_CLICK_COUNT = 2

/** Stands for an edge that is selected, where a loop cut takes the number of one. */
private const val SELECTED_EDGE = -1

internal enum class InteractiveModelingTool { None, LoopCut, Slide, Knife, Bisect, Bridge, GridFill }

internal data class ModelingToolSession(
    val tool: InteractiveModelingTool = InteractiveModelingTool.None,
    /** Counts the tools that were taken, to tell this one from one that follows. */
    val started: Int = 0,
    val loopCuts: Int = 1,
    val loopOffset: Float = 0f,
    /** The edge that a click picked for the loop cut. Without one it goes through the selected edge. */
    val loopEdge: PickedEdge? = null,
    val slideFactor: Float = DEFAULT_SLIDE_FACTOR,
    val slideClamp: Boolean = true,
    val slideEven: Boolean = false,
    val knifePoints: List<Vec3> = emptyList(),
    val bisectPoints: List<Vec3> = emptyList(),
    val bisectAxis: Int = 0,
    /** Whether the plane goes through [bisectPoints], which clicks place, and not across an axis. */
    val bisectPicked: Boolean = false,
    val bisectClearInner: Boolean = false,
    val bisectClearOuter: Boolean = false,
    val bisectFillCap: Boolean = true,
    val bridgeSegments: Int = DEFAULT_BRIDGE_SEGS,
    val gridFillSpan: Int = DEFAULT_GRID_SPAN,
    val gridFillOffset: Int = 0,
    /** What a loop cut or a slide would draw, once the kernel has told. */
    val lines: ToolLines? = null,
) {
    val isActive: Boolean get() = tool != InteractiveModelingTool.None

    /** Whether something was placed or shown for an edit that is still to be made. It belongs to the mesh that was active then. */
    val isPlaced: Boolean get() = knifePoints.isNotEmpty() || bisectPoints.isNotEmpty() || loopEdge != null || lines != null

    val startEdge: Int get() = loopEdge?.id ?: SELECTED_EDGE

    /** Whether Apply has what it needs. */
    val isReady: Boolean get() = when (tool) {
        InteractiveModelingTool.LoopCut -> lines?.new?.isNotEmpty() == true
        InteractiveModelingTool.Knife -> knifePoints.size >= KNIFE_CLICK_COUNT
        InteractiveModelingTool.Bisect -> !bisectPicked || bisectPoints.size >= BISECT_CLICK_COUNT
        else -> true
    }

    fun withNothingPlaced() = copy(knifePoints = emptyList(), bisectPoints = emptyList(), loopEdge = null, lines = null)
}

internal object Ditto3dModelingTool {
    fun activate(doc: Ditto3dDocument, tool: InteractiveModelingTool) {
        if (doc.state.activeObject()?.isMesh != true) return
        val before = doc.modelingSession.tool
        doc.closeOpenTools()
        doc.setSceneToolMode(ModelToolMode.MeshEdit)
        // The same tool chosen again puts it away.
        if (before == tool) return
        doc.modelingSession = doc.modelingSession.withNothingPlaced().run { copy(tool = tool, bisectPicked = false, started = started + 1) }
        doc.requestRender()
    }

    /** Takes back what was placed for an edit that was not made. */
    fun clearPlaced(doc: Ditto3dDocument) {
        doc.modelingSession = doc.modelingSession.withNothingPlaced()
        doc.requestRender()
    }

    /** Puts the tool away for another. A cut that is shown is made first. */
    fun leave(doc: Ditto3dDocument) {
        val session = doc.modelingSession
        val shows = session.tool == InteractiveModelingTool.Knife || session.tool == InteractiveModelingTool.Bisect ||
            session.lines?.new?.isNotEmpty() == true
        if (shows && session.isReady) commitActive(doc)
        close(doc)
    }

    fun close(doc: Ditto3dDocument) {
        if (!doc.modelingSession.isActive) return
        doc.modelingSession = doc.modelingSession.withNothingPlaced().copy(tool = InteractiveModelingTool.None)
        doc.requestRender()
    }

    fun toggleSnap(doc: Ditto3dDocument) {
        val next = doc.state.snapSettings.copy(enabled = !doc.state.snapSettings.enabled)
        doc.state = doc.state.copy(snapSettings = next)
        doc.announce(
            if (next.enabled) {
                Ditto3dStrings.snapStatusOn(target = snapTargetLabel(next.target))
            } else {
                Ditto3dStrings.snapStatusOff()
            },
        )
    }

    fun setSnapTarget(doc: Ditto3dDocument, target: SnapTargetKind) {
        val next = doc.state.snapSettings.copy(enabled = true, target = target)
        doc.state = doc.state.copy(snapSettings = next)
        doc.announce(Ditto3dStrings.snapStatusOn(target = snapTargetLabel(target)))
    }

    fun handleViewportClick(doc: Ditto3dDocument, normX: Float, normY: Float): Boolean {
        val meshId = doc.state.activeObjectId ?: return false
        return when (doc.modelingSession.tool) {
            InteractiveModelingTool.LoopCut -> true.also { handleLoopCutClick(doc, meshId, normX, normY) }
            InteractiveModelingTool.Knife -> true.also { handleKnifeClick(doc, meshId, normX, normY) }
            InteractiveModelingTool.Bisect -> true.also { handleBisectClick(doc, meshId, normX, normY) }
            else -> false
        }
    }

    fun commitActive(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val session = doc.modelingSession
        if (session.tool == InteractiveModelingTool.LoopCut && session.lines == null) {
            commitOnceShown(doc)
            return
        }
        if (!session.isReady) return
        when (session.tool) {
            InteractiveModelingTool.LoopCut -> runLoopCut(doc, meshId, session)
            InteractiveModelingTool.Slide -> runSlide(doc, meshId, session)
            InteractiveModelingTool.Knife -> runKnife(doc, meshId, session)
            InteractiveModelingTool.Bisect -> runBisect(doc, meshId, session)
            InteractiveModelingTool.Bridge -> runBridgeLoops(doc)
            InteractiveModelingTool.GridFill -> runGridFill(doc)
            InteractiveModelingTool.None -> Unit
        }
    }

    /** Enter can come before the kernel has told where the loop goes. */
    private fun commitOnceShown(doc: Ditto3dDocument) {
        doc.context.scope.launch {
            doc.toolPreview.update()
            val session = doc.modelingSession
            if (session.tool == InteractiveModelingTool.LoopCut && session.isReady) commitActive(doc)
        }
    }

    fun runBridgeLoops(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val session = doc.modelingSession
        doc.history.edit(Ditto3dStrings.modelingAppliedBridge(), EditScope.mesh(meshId)) {
            doc.primitives.modeling.bridgeEdgeLoops(meshId, session.bridgeSegments.coerceIn(1, MAX_BRIDGE_SEGS))
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedBridge())
            closeMade(doc, session)
        }
    }

    fun runGridFill(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val session = doc.modelingSession
        doc.history.edit(Ditto3dStrings.modelingAppliedGridFill(), EditScope.mesh(meshId)) {
            doc.primitives.modeling.gridFill(meshId, session.gridFillSpan.coerceAtLeast(1), session.gridFillOffset)
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedGridFill())
            closeMade(doc, session)
        }
    }
}

/** Puts the tool away that made its cut, unless another was taken since. */
private fun closeMade(doc: Ditto3dDocument, made: ModelingToolSession) {
    if (doc.modelingSession.started == made.started) Ditto3dModelingTool.close(doc)
}

internal fun snapTargetLabel(target: SnapTargetKind): String = when (target) {
    SnapTargetKind.Grid -> Ditto3dStrings.snapTargetGrid()
    SnapTargetKind.Vertex -> Ditto3dStrings.snapTargetVertex()
    SnapTargetKind.Edge -> Ditto3dStrings.snapTargetEdge()
    SnapTargetKind.Face -> Ditto3dStrings.snapTargetFace()
}

private fun handleLoopCutClick(doc: Ditto3dDocument, meshId: Long, normX: Float, normY: Float) {
    val cam = doc.camera
    val aspect = doc.viewportAspect()
    val ndcX = normX * 2f - 1f
    val ndcY = 1f - normY * 2f
    val vp = cam.viewProjectionMatrix(aspect)
    doc.context.scope.launch {
        val edgeIdx = doc.input.pickElementNdc(meshId, ElementPick(vp, ndcX, ndcY, EDGE_PICK_NDC_RADIUS, edge = true))
        if (edgeIdx < 0) return@launch
        doc.modelingSession = doc.modelingSession.copy(loopEdge = PickedEdge(edgeIdx, doc.history.here))
        doc.toolPreview.refresh()
    }
}

private fun handleKnifeClick(doc: Ditto3dDocument, meshId: Long, normX: Float, normY: Float) {
    val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
    val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
    doc.context.scope.launch {
        val hit = doc.input.raycastMesh(meshId, query) ?: return@launch
        val nextPts = doc.modelingSession.knifePoints + Vec3(hit.posX, hit.posY, hit.posZ)
        doc.modelingSession = doc.modelingSession.copy(knifePoints = nextPts)
        doc.requestRender()
    }
}

private fun handleBisectClick(doc: Ditto3dDocument, meshId: Long, normX: Float, normY: Float) {
    val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
    val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
    doc.context.scope.launch {
        val hit = doc.input.raycastMesh(meshId, query) ?: return@launch
        val nextPts = doc.modelingSession.bisectPoints + Vec3(hit.posX, hit.posY, hit.posZ)
        val updated = doc.modelingSession.copy(bisectPoints = nextPts, bisectPicked = true)
        doc.modelingSession = updated
        if (nextPts.size >= BISECT_CLICK_COUNT) {
            runBisect(doc, meshId, updated)
        } else {
            doc.requestRender()
        }
    }
}

private fun runLoopCut(doc: Ditto3dDocument, meshId: Long, session: ModelingToolSession) {
    val safeCuts = session.loopCuts.coerceIn(1, MAX_LOOP_CUTS)
    val safeOff = session.loopOffset.coerceIn(-MAX_LOOP_OFFSET, MAX_LOOP_OFFSET)
    doc.history.edit(Ditto3dStrings.modelingAppliedLoopCut(cuts = safeCuts), EditScope.mesh(meshId)) {
        doc.primitives.modeling.loopCutMulti(meshId, session.startEdge, safeCuts, safeOff)
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedLoopCut(cuts = safeCuts))
        closeMade(doc, session)
    }
}

private fun runSlide(doc: Ditto3dDocument, meshId: Long, session: ModelingToolSession) {
    val slidesVertices = doc.slidesVertices
    val guide = doc.slideGuide()
    doc.history.edit(Ditto3dStrings.modelingToolSlide(), EditScope.mesh(meshId)) {
        val moved = if (slidesVertices) {
            doc.primitives.modeling.vertexSlide(meshId, session.slideFactor, guide, session.slideClamp)
        } else {
            doc.primitives.modeling.edgeSlide(meshId, session.slideFactor, session.slideClamp, session.slideEven)
        }
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedSlide(count = moved))
        closeMade(doc, session)
    }
}

private fun runKnife(doc: Ditto3dDocument, meshId: Long, session: ModelingToolSession) {
    val points = session.knifePoints
    if (points.size < KNIFE_CLICK_COUNT) return
    val viewDir = doc.camera.facing()
    doc.history.edit(Ditto3dStrings.modelingAppliedKnife(), EditScope.mesh(meshId)) {
        doc.primitives.modeling.knifeCutPolyline(meshId, points, viewDir)
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedKnife())
        closeMade(doc, session)
    }
}

private fun runBisect(doc: Ditto3dDocument, meshId: Long, session: ModelingToolSession) {
    val (origin, normal) = resolveBisectPlane(doc.middleOf(meshId), session, doc.camera.facing())
    val params = BisectToolParams(
        origin = origin,
        normal = normal,
        clearInner = session.bisectClearInner,
        clearOuter = session.bisectClearOuter,
        fillCap = session.bisectFillCap,
    )
    doc.history.edit(Ditto3dStrings.modelingAppliedBisect(), EditScope.mesh(meshId)) {
        doc.primitives.modeling.bisectPlane(meshId, params)
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedBisect())
        closeMade(doc, session)
    }
}

/** The plane that Bisect would cut along, once it is known which. */
internal fun Ditto3dDocument.toolPlane(): ConstructionData.Plane? {
    val session = modelingSession
    val mesh = state.activeObject()?.takeIf { it.isMesh } ?: return null
    if (session.tool != InteractiveModelingTool.Bisect || !session.isReady) return null
    val (origin, normal) = resolveBisectPlane(middleOf(mesh.id), session, camera.facing())
    val extent = mesh.bounds.size.length() / 2f
    return ConstructionData.Plane(origin, normal, extent)
}

private fun Ditto3dDocument.middleOf(meshId: Long): Vec3 = state.objectsById[meshId]?.bounds?.center ?: Vec3.ZERO

private fun resolveBisectPlane(center: Vec3, session: ModelingToolSession, viewDir: Vec3): Pair<Vec3, Vec3> {
    if (session.bisectPoints.size >= BISECT_CLICK_COUNT) {
        val a = session.bisectPoints[0]
        val b = session.bisectPoints[1]
        val n = (b - a).cross(viewDir)
        if (n.length() > PLANE_NORM_EPS) return a to n.normalized()
    }
    val axisNormal = when (session.bisectAxis) {
        1 -> Vec3.UNIT_Y
        2 -> Vec3.UNIT_Z
        else -> Vec3.UNIT_X
    }
    return center to axisNormal
}
