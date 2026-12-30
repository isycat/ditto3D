package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.ElementsUnderQuery
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.ProportionalMoveSpec
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.TopologyRakeParams

internal data class Refinement(val point: DabPoint, val radius: Float, val detail: Float)

internal data class SculptStep(
    val point: DabPoint,
    val params: BrushDabParams,
    val origin: Vec3,
    val initialHardness: Float?,
    val spacing: Float,
    val refine: List<Refinement>,
    val rakes: List<TopologyRakeParams>,
)

internal data class SculptDragMotion(
    val ray: RayQuery,
    val grabTarget: Vec3?,
    val prevDab: Vec3,
    val prevNorm: Vec3,
    val prevDyntopo: Vec3,
    val minStep: Float,
)

internal data class SculptDragBrush(
    val dabIndex: Long,
    val effectiveRadius: Float,
    val grabLike: Boolean,
    val prefs: BrushPreferencesState,
    val sym: SymmetrySettings,
    val params: BrushDabParams,
)

internal data class SculptDragRequest(val meshId: Long, val motion: SculptDragMotion, val brush: SculptDragBrush)

internal data class SculptDragOutcome(val targetPos: Vec3, val nextNorm: Vec3, val nextDyntopo: Vec3)

internal class ElementPick(val vp: FloatArray, val x: Float, val y: Float, val radius: Float, val edge: Boolean)

internal val Ditto3dDocument.input get() = interaction.input

internal expect fun createSceneInput(doc: Ditto3dDocument): SceneInput

internal interface SceneInput :
    SelectionFilters,
    SelectionChanges,
    SelectionGeometry,
    MeshPicking,
    SurfaceInteraction {
    suspend fun sculptDragStep(request: SculptDragRequest): SculptDragOutcome? {
        val motion = request.motion
        val (targetPos, nextNorm) = if (motion.grabTarget != null) {
            motion.grabTarget to motion.prevNorm
        } else {
            val hit = raycastMesh(request.meshId, motion.ray) ?: return null
            Vec3(hit.posX, hit.posY, hit.posZ) to smoothSculptNormal(motion.prevNorm, Vec3(hit.normX, hit.normY, hit.normZ))
        }
        if ((targetPos - motion.prevDab).length() < motion.minStep) return null
        val (step, nextDyn) = buildFusedSculptStep(request, targetPos, nextNorm)
        sculpt(request.meshId, step)
        return SculptDragOutcome(targetPos, nextNorm, nextDyn)
    }
}

internal interface SelectionFilters {
    suspend fun clearSelection(id: Long, domain: SelectionDomain)
    suspend fun selectBoundaryEdges(id: Long)
    suspend fun selectByTrait(id: Long, kind: Int, param: Float = 0f)
    suspend fun selectCheckerDeselect(id: Long, domain: SelectionDomain)
    suspend fun selectEdgeLoop(id: Long, seed: Int)
    suspend fun selectEdgeRingNth(id: Long, seed: Int)
    suspend fun selectFacesBySides(id: Long, min: Int, max: Int)
    suspend fun selectLinkedDelimited(id: Long, domain: SelectionDomain, seed: Int, delimitFlags: Int)
    suspend fun selectLinkedFlatFaces(id: Long, seed: Int, angle: Float, coplanarOnly: Boolean)
    suspend fun selectLoopInnerRegion(id: Long, pickSmaller: Boolean)
}

internal interface SelectionChanges {
    suspend fun selectMirror(id: Long, domain: SelectionDomain, axis: Int)
    suspend fun selectRandom(id: Long, domain: SelectionDomain, ratio: Float, seed: Int)
    suspend fun selectRegionBoundaryLoop(id: Long)
    suspend fun selectSideOfActive(id: Long, domain: SelectionDomain, seed: Int, axis: Int, positiveSide: Boolean)
    suspend fun selectSimilar(id: Long, domain: SelectionDomain, kind: Int)
    suspend fun selectInvert(id: Long, domain: SelectionDomain)
    suspend fun selectMore(id: Long, domain: SelectionDomain)
    suspend fun selectLess(id: Long, domain: SelectionDomain)
}

internal interface SelectionGeometry {
    suspend fun deleteSelectedFaces(id: Long)
    suspend fun collapseSelectedEdges(id: Long)
    suspend fun dissolveSelectedVertices(id: Long)
    suspend fun dissolveSelectedEdges(id: Long)
    suspend fun dissolveSelectedFaces(id: Long)
    suspend fun setSelected(id: Long, domain: SelectionDomain, idx: Int, state: Boolean)
    suspend fun selectShortestPath(id: Long, domain: SelectionDomain, start: Int, end: Int): Int
    suspend fun firstSelected(id: Long, domain: SelectionDomain): Int
    suspend fun isSelected(id: Long, domain: SelectionDomain, idx: Int): Boolean
}

internal interface MeshPicking {
    suspend fun selectBoxNdc(id: Long, query: BoxSelectQuery)
    suspend fun selectCircleNdc(id: Long, query: CircleSelectQuery)
    suspend fun selectLassoNdc(id: Long, query: LassoSelectQuery)
    suspend fun pickElementNdc(id: Long, pick: ElementPick): Int
    suspend fun elementsUnder(id: Long, query: ElementsUnderQuery): List<Int>
    suspend fun vertex(id: Long, idx: Int): Vec3?
    suspend fun edge(id: Long, idx: Int): MeasuredFeature.Edge?
    suspend fun face(id: Long, idx: Int): MeasuredFeature.Face?
    suspend fun raycastMesh(id: Long, query: RayQuery): RayHit?
}

internal interface SurfaceInteraction {
    /** Starts to move meshes as one. There may be none, where only a skeleton is dragged. */
    suspend fun beginDrag(ids: List<Long>, whole: Boolean)
    suspend fun drag(ids: List<Long>, matrix: FloatArray, move: ProportionalMoveSpec?, overlay: Boolean)
    suspend fun endDrag(ids: List<Long>, commit: Boolean)
    suspend fun sculpt(id: Long, step: SculptStep)
    suspend fun endStroke(id: Long)
}
