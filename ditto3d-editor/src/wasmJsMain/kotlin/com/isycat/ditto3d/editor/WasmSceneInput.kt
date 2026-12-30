@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.inputCommand
import com.isycat.ditto3d.core.inputCommandRaw
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.ElementsUnderQuery
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.ProportionalMoveSpec
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlin.math.max

internal actual fun createSceneInput(doc: Ditto3dDocument): SceneInput = WasmSceneInput(doc)

private const val VECTOR_SIZE = 3

private class WasmSceneInput(private val doc: Ditto3dDocument) : SceneInput {
    private suspend fun call(op: String, id: Long, vararg args: Number) = doc.actor.inputCommand(op, id, args.asList())
    private fun Boolean.bit() = if (this) 1 else 0

    override suspend fun clearSelection(id: Long, domain: SelectionDomain) {
        call("clearSelection", id, domain.code)
    }

    override suspend fun selectBoundaryEdges(id: Long) {
        call("selectBoundaryEdges", id)
    }

    override suspend fun selectByTrait(id: Long, kind: Int, param: Float) {
        call("selectByTrait", id, kind, param)
    }

    override suspend fun selectCheckerDeselect(id: Long, domain: SelectionDomain) {
        call("selectCheckerDeselect", id, domain.code)
    }

    override suspend fun selectEdgeLoop(id: Long, seed: Int) {
        call("selectEdgeLoop", id, seed)
    }

    override suspend fun selectEdgeRingNth(id: Long, seed: Int) {
        call("selectEdgeRingNth", id, seed)
    }

    override suspend fun selectFacesBySides(id: Long, min: Int, max: Int) {
        call("selectFacesBySides", id, min, max)
    }

    override suspend fun selectLinkedDelimited(id: Long, domain: SelectionDomain, seed: Int, delimitFlags: Int) {
        call("selectLinkedDelimited", id, domain.code, seed, delimitFlags)
    }

    override suspend fun selectLinkedFlatFaces(id: Long, seed: Int, angle: Float, coplanarOnly: Boolean) {
        call("selectLinkedFlatFaces", id, seed, angle, coplanarOnly.bit())
    }

    override suspend fun selectLoopInnerRegion(id: Long, pickSmaller: Boolean) {
        call("selectLoopInnerRegion", id, pickSmaller.bit())
    }

    override suspend fun selectMirror(id: Long, domain: SelectionDomain, axis: Int) {
        call("selectMirror", id, domain.code, axis)
    }

    override suspend fun selectRandom(id: Long, domain: SelectionDomain, ratio: Float, seed: Int) {
        call("selectRandom", id, domain.code, ratio, seed)
    }

    override suspend fun selectRegionBoundaryLoop(id: Long) {
        call("selectRegionBoundaryLoop", id)
    }

    override suspend fun selectSideOfActive(id: Long, domain: SelectionDomain, seed: Int, axis: Int, positiveSide: Boolean) {
        call("selectSideOfActive", id, domain.code, seed, axis, positiveSide.bit())
    }

    override suspend fun selectSimilar(id: Long, domain: SelectionDomain, kind: Int) {
        call("selectSimilar", id, domain.code, kind)
    }

    override suspend fun selectInvert(id: Long, domain: SelectionDomain) {
        call("selectInvert", id, domain.code)
    }

    override suspend fun selectMore(id: Long, domain: SelectionDomain) {
        call("selectMore", id, domain.code)
    }

    override suspend fun selectLess(id: Long, domain: SelectionDomain) {
        call("selectLess", id, domain.code)
    }

    override suspend fun deleteSelectedFaces(id: Long) {
        call("deleteSelectedFaces", id)
    }

    override suspend fun collapseSelectedEdges(id: Long) {
        call("collapseSelectedEdges", id)
    }

    override suspend fun dissolveSelectedVertices(id: Long) {
        call("dissolveSelectedVertices", id)
    }

    override suspend fun dissolveSelectedEdges(id: Long) {
        call("dissolveSelectedEdges", id)
    }

    override suspend fun dissolveSelectedFaces(id: Long) {
        call("dissolveSelectedFaces", id)
    }

    override suspend fun setSelected(id: Long, domain: SelectionDomain, idx: Int, state: Boolean) {
        call("setSelected", id, domain.code, idx, state.bit())
    }

    override suspend fun selectShortestPath(id: Long, domain: SelectionDomain, start: Int, end: Int): Int =
        call("selectShortestPath", id, domain.code, start, end).first().toInt()

    override suspend fun firstSelected(id: Long, domain: SelectionDomain): Int = call("firstSelected", id, domain.code).first().toInt()

    override suspend fun isSelected(id: Long, domain: SelectionDomain, idx: Int): Boolean =
        call("isSelected", id, domain.code, idx).first() != 0.0

    override suspend fun selectBoxNdc(id: Long, query: BoxSelectQuery) {
        with(query) {
            val args = listOf<Number>(domain.code, minX, minY, maxX, maxY, op.code, xray.bit())
            doc.actor.inputCommand("box", id, args + viewProjColMajor.asList())
        }
    }

    override suspend fun selectCircleNdc(id: Long, query: CircleSelectQuery) {
        with(query) {
            val args = listOf<Number>(domain.code, centerX, centerY, radiusNdc, aspect, op.code, xray.bit())
            doc.actor.inputCommand("circle", id, args + viewProjColMajor.asList())
        }
    }

    override suspend fun selectLassoNdc(id: Long, query: LassoSelectQuery) {
        with(query) {
            val args = listOf<Number>(domain.code, op.code, xray.bit())
            doc.actor.inputCommand("lasso", id, args + viewProjColMajor.asList() + polygonNdcXY.asList())
        }
    }

    override suspend fun pickElementNdc(id: Long, pick: ElementPick): Int =
        with(pick) { doc.actor.inputCommand("pick", id, listOf<Number>(x, y, radius, edge.bit()) + vp.asList()).first().toInt() }

    override suspend fun elementsUnder(id: Long, query: ElementsUnderQuery): List<Int> = with(query) {
        val args = listOf<Number>(domain.code, place.ndcX, place.ndcY, place.reach, place.aspect, most)
        doc.actor.inputCommand("elementsUnder", id, args + viewProjColMajor.asList()).map { it.toInt() }
    }

    override suspend fun vertex(id: Long, idx: Int): Vec3? = call("vertex", id, idx).takeIf { it.isNotEmpty() }?.vec(0)

    override suspend fun edge(id: Long, idx: Int): MeasuredFeature.Edge? {
        val pair = call("edge", id, idx)
        return if (pair.isEmpty()) null else MeasuredFeature.Edge(id, idx, pair.vec(0), pair.vec(VECTOR_SIZE))
    }

    override suspend fun face(id: Long, idx: Int): MeasuredFeature.Face? {
        val data = call("face", id, idx)
        if (data.isEmpty()) return null
        val split = data.first().toInt()
        val points = (1 until data.size step 3).map { data.vec(it) }
        return measuredFace(id, idx, points.take(split), points.drop(split))
    }

    override suspend fun raycastMesh(id: Long, query: RayQuery): RayHit? {
        val hit = with(query) { call("raycastMesh", id, ox, oy, oz, dx, dy, dz, tMax) }
        if (hit.isEmpty()) return null
        val pos = hit.vec(3)
        val n = hit.vec(6)
        return RayHit(hit[0].toFloat(), hit[1].toInt(), hit[2].toInt(), pos.x, pos.y, pos.z, n.x, n.y, n.z)
    }

    override suspend fun beginDrag(ids: List<Long>, whole: Boolean) {
        for (id in ids) call("beginDrag", id, whole.bit())
    }

    override suspend fun drag(ids: List<Long>, matrix: FloatArray, move: ProportionalMoveSpec?, overlay: Boolean) {
        val handles = doc.handleDrag
        for (id in ids) {
            if (move == null) {
                doc.actor.inputCommand("drag", id, matrix.asList())
            } else {
                with(move) { call("proportional", id, dx, dy, dz, radius, falloff.code, connectedOnly.bit()) }
            }
        }
        val view = doc.platform.sceneView
        for (id in ids) view.refreshMesh(id) { handles?.moved(matrix) }
        if (ids.isEmpty()) {
            handles?.moved(matrix)
            view.showHandles()
        }
    }

    override suspend fun endDrag(ids: List<Long>, commit: Boolean) {
        val handles = doc.handleDrag
        for (id in ids) call("endDrag", id, commit.bit())
        if (!commit) handles?.cancelled()
    }

    override suspend fun sculpt(id: Long, step: SculptStep) {
        val args = buildSculptArgs(step)
        val view = doc.platform.sceneView
        if (!doc.state.isInMeshSubEdit) {
            val revision = view.currentRevision()
            val version = view.meshVersion(id)
            val snap = doc.actor.inputCommandRaw("sculptAndSnapshot", id, listOf<Number>(version) + args)
            if (snap != null) {
                view.applyMeshSnapshot(id, snap, revision)
                return
            }
        }
        doc.actor.inputCommand("sculpt", id, args)
        view.refreshMesh(id)
    }

    override suspend fun sculptDragStep(request: SculptDragRequest): SculptDragOutcome? {
        val view = doc.platform.sceneView
        val revision = view.currentRevision()
        val version = view.meshVersion(request.meshId)
        val args = buildSculptDragArgs(request, version)
        val raw = doc.actor.inputCommandRaw("sculptDragStep", request.meshId, args) ?: return null
        val res = asSculptDragResult(raw)
        val targetPos = Vec3(res.hitX, res.hitY, res.hitZ)
        val nextNorm = Vec3(res.normX, res.normY, res.normZ)
        val nextDyn = if (res.refined != 0) targetPos else request.motion.prevDyntopo
        view.applyMeshSnapshot(request.meshId, raw, revision)
        return SculptDragOutcome(targetPos, nextNorm, nextDyn)
    }

    private fun buildSculptArgs(step: SculptStep): List<Number> = buildList {
        with(step.point) { addAll(listOf(cx, cy, cz, nx, ny, nz)) }
        with(step.params) {
            addAll(listOf(kind.code, falloff.code, radius, strength, secondary, invert.bit(), symmetryMask, radialX, radialY, radialZ))
        }
        with(step.origin) { addAll(listOf(x, y, z)) }
        add(step.initialHardness ?: -1f)
        add(step.spacing)
        add(step.refine.size)
        for ((pt, radius, detail) in step.refine) addAll(listOf(pt.cx, pt.cy, pt.cz, radius, detail))
        for (rake in step.rakes) with(rake) { addAll(listOf(cx, cy, cz, dx, dy, dz, radius, strength)) }
    }

    private fun buildSculptDragArgs(request: SculptDragRequest, version: Int): List<Number> {
        val m = request.motion
        val b = request.brush
        val grab = m.grabTarget
        val allowDyntopo = b.prefs.dyntopoEnabled && allowsDynamicDetail(b.params.kind)
        val dynStep = max(b.effectiveRadius * Ditto3dInteractionController.DYNTOPO_STEP_RATIO, b.prefs.detailEdge)
        val dynDetail = dynamicDetailEdge(b.prefs.detailEdge, b.params.radius)
        return buildList {
            add(version)
            add((grab != null).bit())
            if (grab != null) {
                addAll(listOf(grab.x, grab.y, grab.z, 0f, 0f, 0f, 0f))
            } else {
                with(m.ray) { addAll(listOf(ox, oy, oz, dx, dy, dz, tMax)) }
            }
            with(m.prevDab) { addAll(listOf(x, y, z)) }
            with(m.prevNorm) { addAll(listOf(x, y, z)) }
            with(m.prevDyntopo) { addAll(listOf(x, y, z)) }
            add(m.minStep)
            with(b.params) {
                addAll(listOf(kind.code, falloff.code, radius, strength, secondary, invert.bit(), symmetryMask, radialX, radialY, radialZ))
            }
            with(b.sym.origin) { addAll(listOf(x, y, z)) }
            add(b.prefs.strokeSpacing)
            add(b.sym.radialAxis)
            add(b.sym.effectiveRadialCount)
            add(allowDyntopo.bit())
            add(dynStep)
            add(dynDetail)
            add(b.rakeStrength)
            add(b.effectiveRadius)
            add(b.dabIndex.toInt())
            add((b.dabIndex ushr LONG_HIGH_SHIFT).toInt())
            add(b.prefs.sizeJitter.coerceIn(0f, 1f))
            add(b.prefs.strengthJitter.coerceIn(0f, 1f))
            add(b.prefs.scatter.coerceIn(0f, 1f))
        }
    }

    override suspend fun endStroke(id: Long) {
        call("endStroke", id)
    }

    private fun DoubleArray.vec(offset: Int) = Vec3(this[offset].toFloat(), this[offset + 1].toFloat(), this[offset + 2].toFloat())
}

private const val LONG_HIGH_SHIFT = 32

private external interface SculptDragResult : JsAny {
    val hitX: Float
    val hitY: Float
    val hitZ: Float
    val normX: Float
    val normY: Float
    val normZ: Float
    val refined: Int
}

@JsFun("(value) => value")
private external fun asSculptDragResult(value: JsAny): SculptDragResult
