@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.ElementsUnderQuery
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.ProportionalMoveSpec
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.cinterop.DmBrushParams
import com.isycat.ditto3d.kernel.cinterop.DmEditOverlayView
import com.isycat.ditto3d.kernel.cinterop.DmRenderView
import com.isycat.ditto3d.kernel.cinterop.dm_edit_begin_transform
import com.isycat.ditto3d.kernel.cinterop.dm_edit_cancel_transform
import com.isycat.ditto3d.kernel.cinterop.dm_edit_clear_selection
import com.isycat.ditto3d.kernel.cinterop.dm_edit_collapse_selected_edges
import com.isycat.ditto3d.kernel.cinterop.dm_edit_delete_selected_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_dissolve_selected_edges
import com.isycat.ditto3d.kernel.cinterop.dm_edit_dissolve_selected_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_dissolve_selected_vertices
import com.isycat.ditto3d.kernel.cinterop.dm_edit_end_transform
import com.isycat.ditto3d.kernel.cinterop.dm_edit_proportional_translate
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_boundary_edges
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_faces_by_sides
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_shortest_path
import com.isycat.ditto3d.kernel.cinterop.dm_edit_set_selected
import com.isycat.ditto3d.kernel.cinterop.dm_edit_update_transform
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_dyntopo_refine
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_edge
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_elements_under_ndc
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_get_selected_indices
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_pick_edge_ndc
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_pick_vertex_ndc
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_raycast
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_mode
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_edit_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_tri_to_face
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_begin_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_dab
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_end_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_set_falloff_hardness
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_set_symmetry_origin
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_stroke_to
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_topology_rake
import com.isycat.ditto3d.kernel.cinterop.dm_select_box_ndc
import com.isycat.ditto3d.kernel.cinterop.dm_select_by_trait
import com.isycat.ditto3d.kernel.cinterop.dm_select_checker_deselect
import com.isycat.ditto3d.kernel.cinterop.dm_select_circle_ndc
import com.isycat.ditto3d.kernel.cinterop.dm_select_edge_loop
import com.isycat.ditto3d.kernel.cinterop.dm_select_edge_ring_nth
import com.isycat.ditto3d.kernel.cinterop.dm_select_invert
import com.isycat.ditto3d.kernel.cinterop.dm_select_lasso_ndc
import com.isycat.ditto3d.kernel.cinterop.dm_select_less
import com.isycat.ditto3d.kernel.cinterop.dm_select_linked_delimited
import com.isycat.ditto3d.kernel.cinterop.dm_select_linked_flat_faces
import com.isycat.ditto3d.kernel.cinterop.dm_select_loop_inner_region
import com.isycat.ditto3d.kernel.cinterop.dm_select_mirror
import com.isycat.ditto3d.kernel.cinterop.dm_select_more
import com.isycat.ditto3d.kernel.cinterop.dm_select_random
import com.isycat.ditto3d.kernel.cinterop.dm_select_region_boundary_loop
import com.isycat.ditto3d.kernel.cinterop.dm_select_shortest_path_edge
import com.isycat.ditto3d.kernel.cinterop.dm_select_shortest_path_face
import com.isycat.ditto3d.kernel.cinterop.dm_select_side_of_active
import com.isycat.ditto3d.kernel.cinterop.dm_select_similar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.launch

internal actual fun createSceneInput(doc: Ditto3dDocument): SceneInput = NativeSceneInput(doc)

private class NativeSceneInput(private val doc: Ditto3dDocument) : SceneInput {
    private val actor get() = doc.actor
    private var lastSculptError: String? = null

    override suspend fun clearSelection(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { dm_edit_clear_selection(it, id.toULong(), domain.code.toUInt()) }
    }

    override suspend fun selectBoundaryEdges(id: Long) {
        actor.runOnKernel { dm_edit_select_boundary_edges(it, id.toULong()) }
    }

    override suspend fun selectByTrait(id: Long, kind: Int, param: Float) {
        actor.runOnKernel { dm_select_by_trait(it, id.toULong(), kind.toUInt(), param) }
    }

    override suspend fun selectCheckerDeselect(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { dm_select_checker_deselect(it, id.toULong(), domain.code.toUInt(), 1u, 1u, 0u) }
    }

    override suspend fun selectEdgeLoop(id: Long, seed: Int) {
        actor.runOnKernel { dm_select_edge_loop(it, id.toULong(), seed.toUInt(), 0u, 0u) }
    }

    override suspend fun selectEdgeRingNth(id: Long, seed: Int) {
        actor.runOnKernel { dm_select_edge_ring_nth(it, id.toULong(), seed.toUInt(), 1u, 0u) }
    }

    override suspend fun selectFacesBySides(id: Long, min: Int, max: Int) {
        actor.runOnKernel { dm_edit_select_faces_by_sides(it, id.toULong(), min.toUInt(), max.toUInt()) }
    }

    override suspend fun selectLinkedDelimited(id: Long, domain: SelectionDomain, seed: Int, delimitFlags: Int) {
        actor.runOnKernel {
            dm_select_linked_delimited(it, id.toULong(), domain.code.toUInt(), seed.toUInt(), delimitFlags.toUInt(), LINKED_ANGLE_RAD)
        }
    }

    override suspend fun selectLinkedFlatFaces(id: Long, seed: Int, angle: Float, coplanarOnly: Boolean) {
        actor.runOnKernel { dm_select_linked_flat_faces(it, id.toULong(), seed.toUInt(), angle, if (coplanarOnly) 1u else 0u) }
    }

    override suspend fun selectLoopInnerRegion(id: Long, pickSmaller: Boolean) {
        actor.runOnKernel { dm_select_loop_inner_region(it, id.toULong(), if (pickSmaller) 1u else 0u) }
    }

    override suspend fun selectMirror(id: Long, domain: SelectionDomain, axis: Int) {
        actor.runOnKernel { dm_select_mirror(it, id.toULong(), domain.code.toUInt(), axis.toUInt(), 1u) }
    }

    override suspend fun selectRandom(id: Long, domain: SelectionDomain, ratio: Float, seed: Int) {
        actor.runOnKernel { dm_select_random(it, id.toULong(), domain.code.toUInt(), ratio, seed.toUInt()) }
    }

    override suspend fun selectRegionBoundaryLoop(id: Long) {
        actor.runOnKernel { dm_select_region_boundary_loop(it, id.toULong()) }
    }

    override suspend fun selectSideOfActive(id: Long, domain: SelectionDomain, seed: Int, axis: Int, positiveSide: Boolean) {
        actor.runOnKernel {
            dm_select_side_of_active(
                it,
                id.toULong(),
                domain.code.toUInt(),
                seed.toUInt(),
                axis.toUInt(),
                if (positiveSide) 1u else 0u,
                SIDE_THRESHOLD,
            )
        }
    }

    override suspend fun selectSimilar(id: Long, domain: SelectionDomain, kind: Int) {
        actor.runOnKernel { dm_select_similar(it, id.toULong(), domain.code.toUInt(), kind.toUInt(), 0u, SIMILAR_THRESHOLD) }
    }

    override suspend fun selectInvert(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { dm_select_invert(it, id.toULong(), domain.code.toUInt()) }
    }

    override suspend fun selectMore(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { dm_select_more(it, id.toULong(), domain.code.toUInt(), 1u) }
    }

    override suspend fun selectLess(id: Long, domain: SelectionDomain) {
        actor.runOnKernel { dm_select_less(it, id.toULong(), domain.code.toUInt(), 1u) }
    }

    override suspend fun deleteSelectedFaces(id: Long) {
        actor.runOnKernel { dm_edit_delete_selected_faces(it, id.toULong()) }
    }

    override suspend fun collapseSelectedEdges(id: Long) {
        actor.runOnKernel { dm_edit_collapse_selected_edges(it, id.toULong()) }
    }

    override suspend fun dissolveSelectedVertices(id: Long) {
        actor.runOnKernel { dm_edit_dissolve_selected_vertices(it, id.toULong()) }
    }

    override suspend fun dissolveSelectedEdges(id: Long) {
        actor.runOnKernel { dm_edit_dissolve_selected_edges(it, id.toULong()) }
    }

    override suspend fun dissolveSelectedFaces(id: Long) {
        actor.runOnKernel { dm_edit_dissolve_selected_faces(it, id.toULong()) }
    }

    override suspend fun setSelected(id: Long, domain: SelectionDomain, idx: Int, state: Boolean) {
        actor.runOnKernel { dm_edit_set_selected(it, id.toULong(), domain.code.toUInt(), idx.toUInt(), if (state) 1u else 0u) }
    }

    override suspend fun selectShortestPath(id: Long, domain: SelectionDomain, start: Int, end: Int): Int = actor.runOnKernel { sc ->
        val uid = id.toULong()
        when (domain) {
            SelectionDomain.Vertex -> dm_edit_select_shortest_path(sc, uid, start.toUInt(), end.toUInt()).toInt()
            SelectionDomain.Edge -> dm_select_shortest_path_edge(sc, uid, start.toUInt(), end.toUInt(), 0u).toInt()
            SelectionDomain.Face -> dm_select_shortest_path_face(sc, uid, start.toUInt(), end.toUInt(), 0u).toInt()
        }
    }

    override suspend fun firstSelected(id: Long, domain: SelectionDomain): Int = actor.runOnKernel { sc ->
        memScoped {
            val out = alloc<UIntVar>()
            val n = dm_mesh_get_selected_indices(sc, id.toULong(), domain.code.toUInt(), out.ptr, 1u).toInt()
            if (n > 0) out.value.toInt() else 0
        }
    }

    override suspend fun isSelected(id: Long, domain: SelectionDomain, idx: Int): Boolean = actor.runOnKernel { sc ->
        memScoped {
            if (domain == SelectionDomain.Edge) {
                val selected = alloc<UIntVar>()
                return@memScoped dm_mesh_edge(sc, id.toULong(), idx.toUInt(), null, selected.ptr) != 0 && selected.value != 0u
            }
            val ov = alloc<DmEditOverlayView>()
            if (dm_mesh_sync_edit_overlay(sc, id.toULong(), ov.ptr) == 0) return@memScoped false
            if (domain == SelectionDomain.Vertex) {
                bitSet(ov.vert_select_words, ov.vert_select_word_count.toInt(), idx)
            } else {
                bitSet(ov.face_select_words, ov.face_select_word_count.toInt(), idx)
            }
        }
    }

    override suspend fun selectBoxNdc(id: Long, query: BoxSelectQuery) {
        actor.runOnKernel { sc ->
            query.viewProjColMajor.usePinned { vp ->
                dm_select_box_ndc(
                    sc,
                    id.toULong(),
                    vp.addressOf(0),
                    query.domain.code.toUInt(),
                    query.minX,
                    query.minY,
                    query.maxX,
                    query.maxY,
                    query.op.code.toUInt(),
                    if (query.xray) 1u else 0u,
                )
            }
        }
    }

    override suspend fun selectCircleNdc(id: Long, query: CircleSelectQuery) {
        actor.runOnKernel { sc ->
            query.viewProjColMajor.usePinned { vp ->
                dm_select_circle_ndc(
                    sc,
                    id.toULong(),
                    vp.addressOf(0),
                    query.domain.code.toUInt(),
                    query.centerX,
                    query.centerY,
                    query.radiusNdc,
                    query.aspect,
                    query.op.code.toUInt(),
                    if (query.xray) 1u else 0u,
                )
            }
        }
    }

    override suspend fun selectLassoNdc(id: Long, query: LassoSelectQuery) {
        actor.runOnKernel { sc ->
            val pointCount = query.polygonNdcXY.size / 2
            if (pointCount <= 0) return@runOnKernel
            query.viewProjColMajor.usePinned { vp ->
                query.polygonNdcXY.usePinned { poly ->
                    dm_select_lasso_ndc(
                        sc,
                        id.toULong(),
                        vp.addressOf(0),
                        query.domain.code.toUInt(),
                        poly.addressOf(0),
                        pointCount.toUInt(),
                        query.op.code.toUInt(),
                        if (query.xray) 1u else 0u,
                    )
                }
            }
        }
    }

    override suspend fun pickElementNdc(id: Long, pick: ElementPick): Int = actor.runOnKernel { sc ->
        pick.vp.usePinned { vp ->
            val raw = if (pick.edge) {
                dm_mesh_pick_edge_ndc(sc, id.toULong(), vp.addressOf(0), pick.x, pick.y, pick.radius)
            } else {
                dm_mesh_pick_vertex_ndc(sc, id.toULong(), vp.addressOf(0), pick.x, pick.y, pick.radius)
            }
            if (raw == NO_HIT_U32) -1 else raw.toInt()
        }
    }

    override suspend fun elementsUnder(id: Long, query: ElementsUnderQuery): List<Int> = actor.runOnKernel { sc ->
        memScoped {
            val found = allocArray<UIntVar>(query.most)
            val (kind, most) = query.domain.code.toUInt() to query.most.toUInt()
            val at = query.place
            val count = query.viewProjColMajor.usePinned { vp ->
                val matrix = vp.addressOf(0)
                dm_mesh_elements_under_ndc(sc, id.toULong(), matrix, kind, at.ndcX, at.ndcY, at.reach, at.aspect, found, most)
            }
            List(count.toInt()) { found[it].toInt() }
        }
    }

    override suspend fun vertex(id: Long, idx: Int): Vec3? = actor.runOnKernel { sc ->
        memScoped {
            val rv = alloc<DmRenderView>()
            if (dm_mesh_sync_render_view(sc, id.toULong(), rv.ptr) == 0) return@memScoped null
            readVertexPos(rv, idx)
        }
    }

    override suspend fun edge(id: Long, idx: Int): MeasuredFeature.Edge? = actor.runOnKernel { sc ->
        readEdgeFeature(sc, id, idx)
    }

    override suspend fun face(id: Long, idx: Int): MeasuredFeature.Face? = actor.runOnKernel { sc ->
        readFaceFeature(sc, id, idx)
    }

    override suspend fun raycastMesh(id: Long, query: RayQuery): RayHit? = actor.runOnKernel { sc ->
        val res = dm_mesh_raycast(sc, id.toULong(), query.ox, query.oy, query.oz, query.dx, query.dy, query.dz, query.tMax)
        res.useContents {
            if (hit == 0u) {
                null
            } else {
                RayHit(t, tri_index.toInt(), face_index.toInt(), pos_x, pos_y, pos_z, norm_x, norm_y, norm_z)
            }
        }
    }

    override suspend fun beginDrag(ids: List<Long>, whole: Boolean) {
        actor.runOnKernel { sc ->
            for (uid in ids.map(Long::toULong)) {
                if (whole) {
                    for (domain in SelectionDomain.entries) dm_edit_clear_selection(sc, uid, domain.code.toUInt())
                } else {
                    dm_mesh_set_mode(sc, uid, MeshMode.Edit.code.toUInt())
                }
                dm_edit_begin_transform(sc, uid)
            }
        }
    }

    override suspend fun drag(ids: List<Long>, matrix: FloatArray, move: ProportionalMoveSpec?, overlay: Boolean) {
        val handles = doc.handleDrag
        actor.runOnKernel { sc ->
            handles?.moved(matrix)
            for (uid in ids.map(Long::toULong)) {
                if (move == null) {
                    matrix.usePinned { pin -> dm_edit_update_transform(sc, uid, pin.addressOf(0)) }
                } else {
                    dm_edit_proportional_translate(
                        sc,
                        uid,
                        move.dx,
                        move.dy,
                        move.dz,
                        move.radius,
                        move.falloff.code.toUInt(),
                        if (move.connectedOnly) 1u else 0u,
                    )
                }
            }
        }
        doc.requestFastRender()
    }

    override suspend fun endDrag(ids: List<Long>, commit: Boolean) {
        val handles = doc.handleDrag
        actor.runOnKernel { sc ->
            if (!commit) handles?.cancelled()
            for (uid in ids.map(Long::toULong)) {
                if (commit) dm_edit_end_transform(sc, uid) else dm_edit_cancel_transform(sc, uid)
            }
        }
    }

    override suspend fun sculpt(id: Long, step: SculptStep) {
        val snap = doc.state
        actor.runOnKernel { sc -> applySculptStepSync(sc, id, step, snap) }
        doc.platform.scheduleIdleFlush()
    }

    override suspend fun sculptDragStep(request: SculptDragRequest): SculptDragOutcome? {
        val snap = doc.state
        val motion = request.motion
        return actor.runOnKernel { sc ->
            val (targetPos, nextNorm) = if (motion.grabTarget != null) {
                motion.grabTarget to motion.prevNorm
            } else {
                val q = motion.ray
                val hit = dm_mesh_raycast(sc, request.meshId.toULong(), q.ox, q.oy, q.oz, q.dx, q.dy, q.dz, q.tMax).useContents {
                    if (hit == 0u) null else Vec3(pos_x, pos_y, pos_z) to Vec3(norm_x, norm_y, norm_z)
                } ?: return@runOnKernel null
                hit.first to smoothSculptNormal(motion.prevNorm, hit.second)
            }
            if ((targetPos - motion.prevDab).length() < motion.minStep) return@runOnKernel null
            val (step, nextDyn) = buildFusedSculptStep(request, targetPos, nextNorm)
            applySculptStepSync(sc, request.meshId, step, snap)
            SculptDragOutcome(targetPos, nextNorm, nextDyn)
        }?.also { doc.platform.scheduleIdleFlush() }
    }

    private fun applySculptStepSync(sc: CPointer<DmScene>, id: Long, step: SculptStep, snap: SceneDocumentState) {
        val uid = id.toULong()
        val p = step.point
        doc.platform.presentReadyFrame()
        if (step.initialHardness != null) dm_mesh_set_mode(sc, uid, MeshMode.Sculpt.code.toUInt())
        dm_sculpt_set_symmetry_origin(sc, uid, step.origin.x, step.origin.y, step.origin.z)
        step.initialHardness?.let {
            dm_sculpt_set_falloff_hardness(sc, uid, it)
            dm_sculpt_begin_stroke(sc, uid, step.params.kind.code.toUInt(), p.cx, p.cy, p.cz)
        }
        for ((pt, radius, detail) in step.refine) {
            dm_mesh_dyntopo_refine(sc, uid, pt.cx, pt.cy, pt.cz, radius, detail)
        }
        memScoped {
            val bp = alloc<DmBrushParams>().apply {
                kind = step.params.kind.code.toUInt()
                falloff = step.params.falloff.code.toUInt()
                radius = step.params.radius
                strength = step.params.strength
                secondary = step.params.secondary
                invert = if (step.params.invert) 1u else 0u
                symmetry = step.params.symmetryMask.toUInt()
                radial_x = step.params.radialX.toUInt()
                radial_y = step.params.radialY.toUInt()
                radial_z = step.params.radialZ.toUInt()
            }
            if (step.initialHardness != null) {
                dm_sculpt_dab(sc, uid, p.cx, p.cy, p.cz, p.nx, p.ny, p.nz, bp.ptr)
            } else {
                dm_sculpt_stroke_to(sc, uid, p.cx, p.cy, p.cz, p.nx, p.ny, p.nz, bp.ptr, step.spacing)
            }
        }
        for (r in step.rakes) {
            dm_sculpt_topology_rake(sc, uid, r.cx, r.cy, r.cz, r.dx, r.dy, r.dz, r.radius, r.strength)
        }
        val kernelErr = NativeSceneActor.readLastError()
        if (kernelErr.isNotBlank() && kernelErr != lastSculptError) {
            lastSculptError = kernelErr
            doc.context.scope.launch { doc.noticeFailure(kernelErr) }
        } else if (kernelErr.isBlank()) {
            lastSculptError = null
        }
        doc.platform.renderImmediately(sc, snap)
    }

    override suspend fun endStroke(id: Long) {
        actor.runOnKernel { dm_sculpt_end_stroke(it, id.toULong()) }
    }

    private fun bitSet(words: CPointer<ULongVar>?, count: Int, index: Int): Boolean {
        if (words == null || index < 0) return false
        val slot = index / Long.SIZE_BITS
        if (slot !in 0 until count) return false
        return (words[slot].toLong() and (1L shl (index % Long.SIZE_BITS))) != 0L
    }

    private fun readVertexPos(rv: DmRenderView, index: Int): Vec3? {
        val verts = rv.moonshine_vertices ?: return null
        if (index !in 0 until rv.vertex_count.toInt()) return null
        val v = verts[index]
        return Vec3(v.px, v.py, v.pz)
    }

    private fun readEdgeFeature(sc: CPointer<DmScene>, meshId: Long, edgeIdx: Int): MeasuredFeature.Edge? = memScoped {
        val ends = allocArray<UIntVar>(2)
        val rv = alloc<DmRenderView>()
        if (dm_mesh_edge(sc, meshId.toULong(), edgeIdx.toUInt(), ends, null) == 0) return@memScoped null
        if (dm_mesh_sync_render_view(sc, meshId.toULong(), rv.ptr) == 0) return@memScoped null
        val a = readVertexPos(rv, ends[0].toInt())
        val b = readVertexPos(rv, ends[1].toInt())
        if (a != null && b != null) MeasuredFeature.Edge(meshId, edgeIdx, a, b) else null
    }

    private fun readFaceFeature(sc: CPointer<DmScene>, meshId: Long, faceIdx: Int): MeasuredFeature.Face? {
        if (faceIdx < 0) return null
        return memScoped {
            val rv = alloc<DmRenderView>()
            if (dm_mesh_sync_render_view(sc, meshId.toULong(), rv.ptr) == 0) return@memScoped null
            val tris = rv.tri_indices ?: return@memScoped null
            val t2fCount = alloc<UIntVar>()
            val t2f = dm_mesh_tri_to_face(sc, meshId.toULong(), t2fCount.ptr) ?: return@memScoped null
            val triCount = minOf(rv.tri_count.toInt(), t2fCount.value.toInt())
            val vertSet = LinkedHashSet<Int>()
            val triangles = ArrayList<Vec3>()
            for (t in 0 until triCount) {
                if (t2f[t].toInt() == faceIdx) {
                    val i0 = tris[t * TRI_STRIDE].toInt()
                    val i1 = tris[t * TRI_STRIDE + 1].toInt()
                    val i2 = tris[t * TRI_STRIDE + 2].toInt()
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
            measuredFace(meshId, faceIdx, vertSet.mapNotNull { readVertexPos(rv, it) }, triangles)
        }
    }

    private companion object {
        const val NO_HIT_U32 = 0xFFFFFFFFu
        const val TRI_STRIDE = 3
        const val LINKED_ANGLE_RAD = 0.5236f
        const val SIDE_THRESHOLD = 1e-4f
        const val SIMILAR_THRESHOLD = 0.05f
    }
}
