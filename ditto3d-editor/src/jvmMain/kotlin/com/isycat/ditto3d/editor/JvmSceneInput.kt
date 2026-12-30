package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.ElementsUnderQuery
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.ProportionalMoveSpec
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import com.isycat.ditto3d.kernel.collapseSelectedEdges
import com.isycat.ditto3d.kernel.deleteSelectedFaces
import com.isycat.ditto3d.kernel.dissolveSelectedEdges
import com.isycat.ditto3d.kernel.dissolveSelectedFaces
import com.isycat.ditto3d.kernel.dissolveSelectedVertices
import com.isycat.ditto3d.kernel.edge
import com.isycat.ditto3d.kernel.elementsUnderNdc
import com.isycat.ditto3d.kernel.getSelectedIndices
import com.isycat.ditto3d.kernel.proportionalTranslate
import com.isycat.ditto3d.kernel.selectBoundaryEdges
import com.isycat.ditto3d.kernel.selectByTrait
import com.isycat.ditto3d.kernel.selectCheckerDeselect
import com.isycat.ditto3d.kernel.selectCircleNdc
import com.isycat.ditto3d.kernel.selectEdgeLoop
import com.isycat.ditto3d.kernel.selectEdgeRingNth
import com.isycat.ditto3d.kernel.selectFacesBySides
import com.isycat.ditto3d.kernel.selectInvert
import com.isycat.ditto3d.kernel.selectLassoNdc
import com.isycat.ditto3d.kernel.selectLess
import com.isycat.ditto3d.kernel.selectLinkedDelimited
import com.isycat.ditto3d.kernel.selectLinkedFlatFaces
import com.isycat.ditto3d.kernel.selectLoopInnerRegion
import com.isycat.ditto3d.kernel.selectMirror
import com.isycat.ditto3d.kernel.selectMore
import com.isycat.ditto3d.kernel.selectRandom
import com.isycat.ditto3d.kernel.selectRegionBoundaryLoop
import com.isycat.ditto3d.kernel.selectShortestPath
import com.isycat.ditto3d.kernel.selectSideOfActive
import com.isycat.ditto3d.kernel.selectSimilar
import com.isycat.ditto3d.kernel.topologyRake
import java.lang.foreign.ValueLayout

private const val FLOAT_STRIDE = 4L
private const val TRI_STRIDE = 12L

internal actual fun createSceneInput(doc: Ditto3dDocument): SceneInput = JvmSceneInput(doc)

private class JvmSceneInput(private val doc: Ditto3dDocument) : SceneInput {
    private val actor get() = doc.actor

    override suspend fun clearSelection(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { scene ->
            scene.edit.clearSelection(id, domain)
        }
    }

    override suspend fun selectBoundaryEdges(id: Long) {
        actor.runOnKernel { scene ->
            scene.edit.selectBoundaryEdges(id)
        }
    }

    override suspend fun selectByTrait(id: Long, kind: Int, param: Float) {
        actor.runOnKernel { scene ->
            scene.edit.selectByTrait(id, kind, param)
        }
    }

    override suspend fun selectCheckerDeselect(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { scene ->
            scene.edit.selectCheckerDeselect(id, domain)
        }
    }

    override suspend fun selectEdgeLoop(id: Long, seed: Int) {
        actor.runOnKernel { scene ->
            scene.edit.selectEdgeLoop(id, seed)
        }
    }

    override suspend fun selectEdgeRingNth(id: Long, seed: Int) {
        actor.runOnKernel { scene ->
            scene.edit.selectEdgeRingNth(id, seed)
        }
    }

    override suspend fun selectFacesBySides(id: Long, min: Int, max: Int) {
        actor.runOnKernel { scene ->
            scene.edit.selectFacesBySides(id, min, max)
        }
    }

    override suspend fun selectLinkedDelimited(id: Long, domain: SelectionDomain, seed: Int, delimitFlags: Int) {
        actor.runOnKernel { scene ->
            scene.edit.selectLinkedDelimited(id, domain, seed, delimitFlags)
        }
    }

    override suspend fun selectLinkedFlatFaces(id: Long, seed: Int, angle: Float, coplanarOnly: Boolean) {
        actor.runOnKernel { scene ->
            scene.edit.selectLinkedFlatFaces(id, seed, angle, coplanarOnly)
        }
    }

    override suspend fun selectLoopInnerRegion(id: Long, pickSmaller: Boolean) {
        actor.runOnKernel { scene ->
            scene.edit.selectLoopInnerRegion(id, pickSmaller)
        }
    }

    override suspend fun selectMirror(id: Long, domain: SelectionDomain, axis: Int) {
        actor.runOnKernel { scene ->
            scene.edit.selectMirror(id, domain, axis)
        }
    }

    override suspend fun selectRandom(id: Long, domain: SelectionDomain, ratio: Float, seed: Int) {
        actor.runOnKernel { scene ->
            scene.edit.selectRandom(id, domain, ratio, seed)
        }
    }

    override suspend fun selectRegionBoundaryLoop(id: Long) {
        actor.runOnKernel { scene ->
            scene.edit.selectRegionBoundaryLoop(id)
        }
    }

    override suspend fun selectSideOfActive(id: Long, domain: SelectionDomain, seed: Int, axis: Int, positiveSide: Boolean) {
        actor.runOnKernel { scene ->
            scene.edit.selectSideOfActive(id, domain, seed, axis, positiveSide)
        }
    }

    override suspend fun selectSimilar(id: Long, domain: SelectionDomain, kind: Int) {
        actor.runOnKernel { scene ->
            scene.edit.selectSimilar(id, domain, kind)
        }
    }

    override suspend fun selectInvert(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { scene ->
            scene.edit.selectInvert(id, domain)
        }
    }

    override suspend fun selectMore(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { scene ->
            scene.edit.selectMore(id, domain)
        }
    }

    override suspend fun selectLess(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { scene ->
            scene.edit.selectLess(id, domain)
        }
    }

    override suspend fun deleteSelectedFaces(id: Long) {
        actor.runOnKernel { scene ->
            scene.edit.deleteSelectedFaces(id)
        }
    }

    override suspend fun collapseSelectedEdges(id: Long) {
        actor.runOnKernel { scene ->
            scene.edit.collapseSelectedEdges(id)
        }
    }

    override suspend fun dissolveSelectedVertices(id: Long) {
        actor.runOnKernel { scene ->
            scene.edit.dissolveSelectedVertices(id)
        }
    }

    override suspend fun dissolveSelectedEdges(id: Long) {
        actor.runOnKernel { scene ->
            scene.edit.dissolveSelectedEdges(id)
        }
    }

    override suspend fun dissolveSelectedFaces(id: Long) {
        actor.runOnKernel { scene ->
            scene.edit.dissolveSelectedFaces(id)
        }
    }

    override suspend fun setSelected(id: Long, domain: SelectionDomain, idx: Int, state: Boolean) {
        actor.runOnKernel { scene ->
            scene.edit.setSelected(id, domain, idx, state)
        }
    }

    override suspend fun selectShortestPath(id: Long, domain: SelectionDomain, start: Int, end: Int): Int = actor.runOnKernel { scene ->
        scene.edit.selectShortestPath(id, domain, start, end)
    }

    override suspend fun firstSelected(id: Long, domain: SelectionDomain): Int = actor.runOnKernel { scene ->
        scene.edit.getSelectedIndices(id, domain, 1).firstOrNull() ?: 0
    }

    override suspend fun isSelected(id: Long, domain: SelectionDomain, idx: Int): Boolean = actor.runOnKernel { scene ->
        val selection = scene.views.syncEditOverlay(id).selection
        when (domain) {
            SelectionDomain.Edge -> scene.edit.edge(id, idx)?.selected == true
            SelectionDomain.Vertex -> bitSet(selection.vertSelectWords, selection.vertSelectWordCount, idx)
            SelectionDomain.Face -> bitSet(selection.faceSelectWords, selection.faceSelectWordCount, idx)
        }
    }

    override suspend fun selectBoxNdc(id: Long, query: BoxSelectQuery) {
        actor.runOnKernel { scene ->
            scene.edit.selectBoxNdc(id, query)
        }
    }

    override suspend fun selectCircleNdc(id: Long, query: CircleSelectQuery) {
        actor.runOnKernel { scene ->
            scene.edit.selectCircleNdc(id, query)
        }
    }

    override suspend fun selectLassoNdc(id: Long, query: LassoSelectQuery) {
        actor.runOnKernel { scene ->
            scene.edit.selectLassoNdc(id, query)
        }
    }

    override suspend fun pickElementNdc(id: Long, pick: ElementPick): Int = actor.runOnKernel { scene ->
        scene.surface.pickElementNdc(id, pick.vp, pick.x, pick.y, pick.radius, edge = pick.edge)
    }

    override suspend fun elementsUnder(id: Long, query: ElementsUnderQuery): List<Int> = actor.runOnKernel { scene ->
        scene.surface.elementsUnderNdc(id, query).toList()
    }

    override suspend fun vertex(id: Long, idx: Int): Vec3? = actor.runOnKernel { scene ->
        readVertexPos(scene.views.syncRenderView(id), idx)
    }

    override suspend fun edge(id: Long, idx: Int): MeasuredFeature.Edge? = actor.runOnKernel { scene ->
        readEdgeFeature(scene, id, idx)
    }

    override suspend fun face(id: Long, idx: Int): MeasuredFeature.Face? = actor.runOnKernel { scene ->
        readFaceFeature(scene, id, idx)
    }

    override suspend fun raycastMesh(id: Long, query: RayQuery): RayHit? = actor.runOnKernel { scene ->
        scene.views.raycastMesh(id, query)
    }

    override suspend fun beginDrag(ids: List<Long>, whole: Boolean) {
        actor.runOnKernel { scene ->
            for (id in ids) {
                if (whole) {
                    for (domain in SelectionDomain.entries) scene.edit.clearSelection(id, domain)
                } else {
                    scene.setMode(id, MeshMode.Edit)
                }
                scene.edit.beginTransformDrag(id)
            }
        }
    }

    override suspend fun drag(ids: List<Long>, matrix: FloatArray, move: ProportionalMoveSpec?, overlay: Boolean) {
        actor.runOnKernel { scene ->
            for (id in ids) {
                if (move == null) scene.edit.updateTransformDrag(id, matrix) else scene.edit.proportionalTranslate(id, move)
                sync(scene, id, overlay)
            }
        }
        doc.requestFastRender()
    }

    override suspend fun endDrag(ids: List<Long>, commit: Boolean) {
        actor.runOnKernel { scene ->
            for (id in ids) if (commit) scene.edit.endTransformDrag(id) else scene.edit.cancelTransformDrag(id)
        }
    }

    override suspend fun sculpt(id: Long, step: SculptStep) {
        actor.runOnKernel { scene -> applySculptStepSync(scene, id, step) }
        doc.requestFastRender()
    }

    override suspend fun sculptDragStep(request: SculptDragRequest): SculptDragOutcome? {
        val motion = request.motion
        return actor.runOnKernel { scene ->
            val (targetPos, nextNorm) = if (motion.grabTarget != null) {
                motion.grabTarget to motion.prevNorm
            } else {
                val hit = scene.views.raycastMesh(request.meshId, motion.ray) ?: return@runOnKernel null
                Vec3(hit.posX, hit.posY, hit.posZ) to smoothSculptNormal(motion.prevNorm, Vec3(hit.normX, hit.normY, hit.normZ))
            }
            if ((targetPos - motion.prevDab).length() < motion.minStep) return@runOnKernel null
            val (step, nextDyn) = buildFusedSculptStep(request, targetPos, nextNorm)
            applySculptStepSync(scene, request.meshId, step)
            SculptDragOutcome(targetPos, nextNorm, nextDyn)
        }?.also { doc.requestFastRender() }
    }

    private fun applySculptStepSync(scene: DittoScene, id: Long, step: SculptStep) {
        val p = step.point
        if (step.initialHardness != null) scene.setMode(id, MeshMode.Sculpt)
        with(step.origin) { scene.sculpt.setSymmetryOrigin(id, x, y, z) }
        step.initialHardness?.let {
            scene.sculpt.setFalloffHardness(id, it)
            scene.sculpt.beginStroke(id, step.params.kind, p.cx, p.cy, p.cz)
        }
        for ((pt, radius, detail) in step.refine) scene.sculpt.dyntopoRefine(id, pt, radius, detail)
        if (step.initialHardness != null) {
            scene.sculpt.dab(id, p, step.params)
        } else {
            scene.sculpt.strokeTo(id, p, step.params, spacingRatio = step.spacing)
        }
        for (rake in step.rakes) scene.sculpt.topologyRake(id, rake)
        val vp = doc.state.viewportPrefs
        sync(
            scene,
            id,
            doc.state.wireframeShare() > 0f || vp.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.Wireframe,
        )
    }

    override suspend fun endStroke(id: Long) {
        actor.runOnKernel { scene ->
            scene.sculpt.endStroke(id)
        }
    }

    private fun sync(scene: DittoScene, id: Long, overlay: Boolean) {
        val surface = scene.surface.syncSurfaceRenderView(id)
        val edit = if (overlay) scene.views.syncEditOverlay(id) else null
        val topology = if (overlay) scene.views.syncRenderView(id) else null
        val inputs = doc.directMeshInputs
        val index = inputs.indexOfFirst { it.id == id }
        if (index < 0) return
        val updated = ArrayList(inputs)
        updated[index] = inputs[index].copy(surfaceView = surface, overlayView = edit, overlayRenderView = topology)
        doc.directMeshInputs = updated
    }

    private fun bitSet(words: java.lang.foreign.MemorySegment, count: Int, index: Int): Boolean {
        val slot = index / Long.SIZE_BITS
        if (slot !in 0 until count) return false
        return words.get(ValueLayout.JAVA_LONG, slot.toLong() * Long.SIZE_BYTES) and (1L shl (index % Long.SIZE_BITS)) != 0L
    }

    private fun readEdgeFeature(scene: DittoScene, meshId: Long, edgeIdx: Int): MeasuredFeature.Edge? {
        val edge = scene.edit.edge(meshId, edgeIdx) ?: return null
        val rv = scene.views.syncRenderView(meshId)
        val a = readVertexPos(rv, edge.a)
        val b = readVertexPos(rv, edge.b)
        return if (a != null && b != null) MeasuredFeature.Edge(meshId, edgeIdx, a, b) else null
    }

    private fun readFaceFeature(scene: DittoScene, meshId: Long, faceIdx: Int): MeasuredFeature.Face? {
        if (faceIdx < 0) return null
        val rv = scene.views.syncRenderView(meshId)
        val t2f = scene.surface.triToFace(meshId)
        val triCount = minOf(rv.triCount, t2f.count)
        val vertSet = LinkedHashSet<Int>()
        val triangles = mutableListOf<Vec3>()
        for (t in 0 until triCount) {
            if (t2f.triToFace.get(ValueLayout.JAVA_INT, t.toLong() * FLOAT_STRIDE) == faceIdx) {
                val base = t.toLong() * TRI_STRIDE
                val i0 = rv.triIndices.get(ValueLayout.JAVA_INT, base)
                val i1 = rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_STRIDE)
                val i2 = rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_STRIDE * 2L)
                vertSet.add(i0)
                vertSet.add(i1)
                vertSet.add(i2)
                val a = readVertexPos(rv, i0)
                val b = readVertexPos(rv, i1)
                val c = readVertexPos(rv, i2)
                if (a != null && b != null && c != null) {
                    triangles.add(a)
                    triangles.add(b)
                    triangles.add(c)
                }
            }
        }
        return measuredFace(meshId, faceIdx, vertSet.mapNotNull { readVertexPos(rv, it) }, triangles)
    }

    private fun readVertexPos(rv: ZeroCopyRenderView, index: Int): Vec3? {
        if (index !in 0 until rv.vertexCount) return null
        val off = index.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        return Vec3(
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off),
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off + FLOAT_STRIDE),
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off + FLOAT_STRIDE * 2L),
        )
    }
}
