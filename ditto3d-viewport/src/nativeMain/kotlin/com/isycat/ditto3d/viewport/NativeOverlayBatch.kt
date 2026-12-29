@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import cnames.structs.DmScene
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.GpuOverlayGenerations
import com.isycat.ditto3d.kernel.GpuOverlayVerts
import com.isycat.ditto3d.kernel.cinterop.DmEditOverlayView
import com.isycat.ditto3d.kernel.cinterop.DmMoonshineVertex48
import com.isycat.ditto3d.kernel.cinterop.DmRenderView
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_edit_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_tri_to_face
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value

internal class NativeOverlayCache {
    var key: Long = Long.MIN_VALUE
    var depthLines: FloatArray = FloatArray(0)
    var depthTris: FloatArray = FloatArray(0)
    var depthPts: FloatArray = FloatArray(0)
    var selPts: FloatArray = FloatArray(0)
    var rebuildCount: Long = 0L
    val litFaces = LitFaces()

    fun invalidate() {
        key = Long.MIN_VALUE
        depthLines = FloatArray(0)
        depthTris = FloatArray(0)
        depthPts = FloatArray(0)
        selPts = FloatArray(0)
        litFaces.clear()
    }
}

/**
 * Builds packed GPU overlay batches directly from native `DmScene` pointers for `dittomesh-gpu`
 * (Vulkan/Metal) in Kotlin/Native: wireframe edges, UV seams, selected faces/edges/vertices,
 * symmetry planes, brush cursor, construction geometry, and where planes cross the models.
 *
 * Static mesh overlays are cached by native `(geometry, topology, attribute)` generations so
 * camera-only orbits do O(meshes) cache hits instead of re-walking edges and faces every frame.
 */
internal object NativeOverlayBatch {
    private const val EDGE_SELECTED_BIT = 1
    private const val EDGE_SEAM_BIT = 2
    private const val EDGE_UV_CUT_BIT = 16
    private const val WORD_SHIFT = 6
    private const val WORD_MASK = 63
    private const val MAX_IDLE_VERTEX_MARKERS = 16_384
    private const val IDLE_DOT_SIZE_PX = 5.5f
    private const val SEL_DOT_SIZE_PX = 9.0f
    private const val IDLE_VERT_ALPHA = 0.80f
    private const val FACE_SEL_ALPHA = 0.55f
    private const val WIRE_DARK_SCALE = 0.5f
    private const val WIRE_SHADED_ALPHA = 0.78f
    private const val WIRE_SHADED_UNSEL_ALPHA = 0.48f
    private const val WIRE_VOID_ALPHA = 0.86f
    private const val WIRE_UNSEL_ALPHA = 0.45f
    private const val SEAM_RED_R = 1.0f
    private const val SEAM_RED_G = 0.22f
    private const val SEAM_RED_B = 0.22f
    private const val UV_CUT_ORANGE_R = 1.0f
    private const val UV_CUT_ORANGE_G = 0.56f
    private const val UV_CUT_ORANGE_B = 0.22f
    private const val LINE_VERTEX_FLOATS = 7
    private const val POINT_VERTEX_FLOATS = 10
    private const val QUAD_VERTS_PER_POINT = 6
    private const val CORNERS = 3
    private const val DEFAULT_BATCH_CAP = 256
    private const val CACHE_SEED = 17L
    private const val CACHE_PRIME = 31L
    private const val FLAG_WIRE = 1L
    private const val FLAG_SOLID = 2L
    private const val FLAG_SUBEDIT = 4L

    private val emptyFloats = FloatArray(0)
    private val quadCorners = floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f)

    private class WirePalette(val sel: Rgba, val idle: Rgba, val picked: Rgba, val seam: Rgba, val cut: Rgba)

    private class NativeMeshViews(
        val rv: DmRenderView,
        val ov: DmEditOverlayView,
        val verts: CPointer<DmMoonshineVertex48>,
        val vCount: Int,
    )

    fun build(scene: CPointer<DmScene>, req: NativeViewportRenderRequest, cache: NativeOverlayCache? = null): GpuOverlayVerts {
        val style = req.style
        val scOv = req.sceneOverlays
        val drawWire = style.shading == ShadingMode.Wireframe || style.wireframe > 0f || scOv.inSubEdit
        val onSolid = style.shading != ShadingMode.Wireframe
        val needStatic = drawWire || scOv.inSubEdit || scOv.planeCuts.isNotEmpty()

        val staticKey = if (needStatic) computeStaticKey(scene, req, drawWire, onSolid) else 0L
        val batches = if (!needStatic) {
            StaticBatches(emptyFloats, emptyFloats, emptyFloats, emptyFloats)
        } else {
            resolveStaticBatches(scene, req, cache, staticKey, drawWire)
        }
        val symPlanes = scOv.symmetryOverlay?.let(GpuSymmetryPlaneBatch::buildTriangles) ?: emptyFloats
        val overlayLines = buildDynamicOverlayLines(req)
        val lit = (cache?.litFaces ?: LitFaces()).also { it.sync(scene, req) }
        val gens = computeOverlayGenerations(needStatic, staticKey, batches)
        return GpuOverlayVerts(
            depthLineVerts = batches.depthLines,
            overlayLineVerts = overlayLines,
            depthPointVerts = batches.depthPts,
            overlayPointVerts = batches.selPts,
            symPlaneVerts = symPlanes,
            depthTriVerts = concat(batches.depthTris, lit.vertices),
            generations = if (lit.vertices.isEmpty()) gens else gens.copy(depthTris = gens.depthTris * CACHE_PRIME + lit.generation),
        )
    }

    private fun computeOverlayGenerations(needStatic: Boolean, staticKey: Long, batches: StaticBatches): GpuOverlayGenerations {
        val gen = if (!needStatic) 0L else staticKey.takeIf { it != 0L } ?: 1L
        return GpuOverlayGenerations(
            depthLines = if (batches.depthLines.isNotEmpty()) gen else 0L,
            depthPoints = if (batches.depthPts.isNotEmpty()) gen else 0L,
            overlayPoints = if (batches.selPts.isNotEmpty()) gen else 0L,
            depthTris = if (batches.depthTris.isNotEmpty()) gen else 0L,
        )
    }

    private fun resolveStaticBatches(
        scene: CPointer<DmScene>,
        req: NativeViewportRenderRequest,
        cache: NativeOverlayCache?,
        staticKey: Long,
        drawWire: Boolean,
    ): StaticBatches {
        if (cache != null && cache.key == staticKey) {
            return StaticBatches(cache.depthLines, cache.depthTris, cache.depthPts, cache.selPts)
        }
        val onSolid = req.style.shading != ShadingMode.Wireframe
        return rebuildStaticBatches(scene, req, drawWire, onSolid).also { built ->
            cache?.apply {
                key = staticKey
                depthLines = built.depthLines
                depthTris = built.depthTris
                depthPts = built.depthPts
                selPts = built.selPts
                rebuildCount++
            }
        }
    }

    private fun buildDynamicOverlayLines(req: NativeViewportRenderRequest): FloatArray {
        val scOv = req.sceneOverlays
        val fgCursor = scOv.sculptCursor?.let(::brushCursorVertices) ?: emptyFloats
        return concat(fgCursor, GpuSceneExtrasOverlayBatch.build(scOv.constructionOverlays))
    }

    private class StaticBatches(val depthLines: FloatArray, val depthTris: FloatArray, val depthPts: FloatArray, val selPts: FloatArray)

    private fun computeStaticKey(scene: CPointer<DmScene>, req: NativeViewportRenderRequest, drawWire: Boolean, onSolid: Boolean): Long {
        val scOv = req.sceneOverlays
        val flags = (if (drawWire) FLAG_WIRE else 0L) +
            (if (onSolid) FLAG_SOLID else 0L) +
            (if (scOv.inSubEdit) FLAG_SUBEDIT else 0L)
        var h = CACHE_SEED * CACHE_PRIME + flags
        h = h * CACHE_PRIME + scOv.editContext.ordinal.toLong()
        h = h * CACHE_PRIME + wireShare(req).toRawBits().toLong()
        h = h * CACHE_PRIME + scOv.planeCuts.hashCode().toLong()
        memScoped {
            val rv = alloc<DmRenderView>()
            val ov = alloc<DmEditOverlayView>()
            for (mesh in req.meshes) {
                h = h * CACHE_PRIME + mesh.id
                h = h * CACHE_PRIME + if (mesh.selected) 1L else 0L
                if (dm_mesh_sync_render_view(scene, mesh.id.toULong(), rv.ptr) != 0) {
                    h = h * CACHE_PRIME + rv.geometry_generation.toLong()
                    h = h * CACHE_PRIME + rv.topology_generation.toLong()
                    h = h * CACHE_PRIME + rv.attribute_generation.toLong()
                }
                if (dm_mesh_sync_edit_overlay(scene, mesh.id.toULong(), ov.ptr) != 0) {
                    h = h * CACHE_PRIME + ov.edge_count.toLong()
                    h = h * CACHE_PRIME + ov.vert_select_word_count.toLong()
                    h = h * CACHE_PRIME + ov.face_select_word_count.toLong()
                }
            }
        }
        return h
    }

    private fun rebuildStaticBatches(
        scene: CPointer<DmScene>,
        req: NativeViewportRenderRequest,
        drawWire: Boolean,
        onSolid: Boolean,
    ): StaticBatches {
        val scOv = req.sceneOverlays
        val depthLines = FloatBatch(DEFAULT_BATCH_CAP)
        val depthTris = FloatBatch(DEFAULT_BATCH_CAP)
        val depthPts = FloatBatch(DEFAULT_BATCH_CAP)
        val selPts = FloatBatch(DEFAULT_BATCH_CAP)
        val (selWire, idleWire) = wireColors(onSolid, scOv.inSubEdit)
        val pickedCol = accentRgba()
        val share = wireShare(req)
        val palette = WirePalette(
            sel = selWire.copy(a = selWire.a * share),
            idle = idleWire.copy(a = idleWire.a * share),
            picked = pickedCol,
            seam = Rgba(SEAM_RED_R, SEAM_RED_G, SEAM_RED_B, share),
            cut = Rgba(UV_CUT_ORANGE_R, UV_CUT_ORANGE_G, UV_CUT_ORANGE_B, share),
        )
        val faceFillCol = accentRgba(FACE_SEL_ALPHA)
        val idlePtCol = selWire.copy(a = IDLE_VERT_ALPHA)

        for (mesh in req.meshes) {
            memScoped {
                val rv = alloc<DmRenderView>()
                val ov = alloc<DmEditOverlayView>()
                if (dm_mesh_sync_render_view(scene, mesh.id.toULong(), rv.ptr) == 0) return@memScoped
                if (dm_mesh_sync_edit_overlay(scene, mesh.id.toULong(), ov.ptr) == 0) return@memScoped
                val verts = rv.moonshine_vertices ?: return@memScoped
                val views = NativeMeshViews(rv, ov, verts, rv.vertex_count.toInt())
                if (drawWire) {
                    appendEdges(depthLines, views, mesh.selected, scOv.inSubEdit, palette)
                }
                val cuts = scOv.planeCuts.filter { it.crosses(mesh.id) }
                if (cuts.isNotEmpty()) appendCuts(depthLines, views, cuts)
                if (scOv.inSubEdit && mesh.selected) {
                    val t2fCount = alloc<UIntVar>()
                    val t2fPtr = dm_mesh_tri_to_face(scene, mesh.id.toULong(), t2fCount.ptr)
                    val outline = appendSelectedFaces(depthTris, views, t2fPtr, t2fCount.value.toInt(), faceFillCol)
                    outline.forEachOnce { a, b -> pushVertLine(depthLines, verts, a, b, pickedCol) }
                    if (scOv.editContext == EditContext.Vertex) {
                        appendIdleVertexDots(depthPts, verts, views.vCount, idlePtCol)
                    }
                    appendSelectedVertexDots(selPts, views, pickedCol)
                }
            }
        }
        return StaticBatches(depthLines.toArray(), depthTris.toArray(), depthPts.toArray(), selPts.toArray())
    }

    /** How strong the edges are: in full where they are what is edited, or all that shows. */
    private fun wireShare(req: NativeViewportRenderRequest): Float =
        if (req.sceneOverlays.inSubEdit || req.style.shading == ShadingMode.Wireframe) 1f else req.style.wireframe

    /** The edges of the chosen meshes and of the others. Lavender marks what is chosen, so edges to choose from are grey. */
    private fun wireColors(onSolidMesh: Boolean, inSubEdit: Boolean): Pair<Rgba, Rgba> {
        val win = ViewportPalette.window
        val muted = ViewportPalette.textMuted
        return if (onSolidMesh) {
            Rgba(win.red * WIRE_DARK_SCALE, win.green * WIRE_DARK_SCALE, win.blue * WIRE_DARK_SCALE, WIRE_SHADED_ALPHA) to
                Rgba(win.red * WIRE_DARK_SCALE, win.green * WIRE_DARK_SCALE, win.blue * WIRE_DARK_SCALE, WIRE_SHADED_UNSEL_ALPHA)
        } else {
            val others = Rgba(muted.red, muted.green, muted.blue, WIRE_UNSEL_ALPHA)
            (if (inSubEdit) others.copy(a = WIRE_VOID_ALPHA) else accentRgba(WIRE_VOID_ALPHA)) to others
        }
    }

    private fun appendEdges(out: FloatBatch, views: NativeMeshViews, selected: Boolean, showSelectedEdges: Boolean, palette: WirePalette) {
        val pairs = views.ov.edge_pairs ?: return
        val flags = views.ov.edge_flags ?: return
        val baseCol = if (selected) palette.sel else palette.idle
        val highlightSelected = showSelectedEdges && selected
        val edgeCount = views.ov.edge_count.toInt()
        out.ensure(edgeCount * LINE_VERTEX_FLOATS * 2)
        for (e in 0 until edgeCount) {
            val a = pairs[e * 2].toInt()
            val b = pairs[e * 2 + 1].toInt()
            if (a !in 0 until views.vCount || b !in 0 until views.vCount) continue
            val fl = flags[e].toInt()
            val col = when {
                highlightSelected && (fl and EDGE_SELECTED_BIT) != 0 -> palette.picked
                (fl and EDGE_SEAM_BIT) != 0 -> palette.seam
                (fl and EDGE_UV_CUT_BIT) != 0 -> palette.cut
                else -> baseCol
            }
            pushVertLineUnchecked(out, views.verts, a, b, col)
        }
    }

    private class CutSink(private val out: FloatBatch, private val cut: PlaneCut) {
        private val ink = cut.ink

        fun appendTriangle(va: DmMoonshineVertex48, vb: DmMoonshineVertex48, vc: DmMoonshineVertex48) {
            val ha = cut.heightOf(va.px, va.py, va.pz)
            val hb = cut.heightOf(vb.px, vb.py, vb.pz)
            val hc = cut.heightOf(vc.px, vc.py, vc.pz)
            val na = ha < 0f
            val nb = hb < 0f
            val nc = hc < 0f
            if (na == nb && nb == nc) return
            val ab = na != nb
            val bc = nb != nc
            out.ensure(LINE_VERTEX_FLOATS * 2)
            if (ab) putLerp(va, ha, vb, hb) else putLerp(vb, hb, vc, hc)
            if (ab && bc) putLerp(vb, hb, vc, hc) else putLerp(vc, hc, va, ha)
        }

        private fun putLerp(p0: DmMoonshineVertex48, h0: Float, p1: DmMoonshineVertex48, h1: Float) {
            val part = h0 / (h0 - h1)
            out.put(p0.px + (p1.px - p0.px) * part)
            out.put(p0.py + (p1.py - p0.py) * part)
            out.put(p0.pz + (p1.pz - p0.pz) * part)
            out.put(ink.r)
            out.put(ink.g)
            out.put(ink.b)
            out.put(ink.a)
        }
    }

    private fun appendCuts(out: FloatBatch, views: NativeMeshViews, cuts: List<PlaneCut>) {
        val tris = views.rv.tri_indices ?: return
        val sinks = Array(cuts.size) { CutSink(out, cuts[it]) }
        val verts = views.verts
        val triCorners = views.rv.tri_count.toInt() * CORNERS
        for (corner in 0 until triCorners step CORNERS) {
            val va = verts[tris[corner].toInt()]
            val vb = verts[tris[corner + 1].toInt()]
            val vc = verts[tris[corner + 2].toInt()]
            for (ci in sinks.indices) {
                sinks[ci].appendTriangle(va, vb, vc)
            }
        }
    }

    private fun hasAnyBit(words: CPointer<ULongVar>, wordCount: Int): Boolean {
        for (w in 0 until wordCount) {
            if (words[w] != 0uL) return true
        }
        return false
    }

    /** Fills the chosen faces, and gives back their edges. */
    private fun appendSelectedFaces(
        out: FloatBatch,
        views: NativeMeshViews,
        t2fPtr: CPointer<UIntVar>?,
        t2fCount: Int,
        col: Rgba,
    ): EdgeTally {
        val outline = EdgeTally()
        val words = views.ov.face_select_words
        val wordCount = views.ov.face_select_word_count.toInt()
        val tris = views.rv.tri_indices
        if (words == null || tris == null || !hasAnyBit(words, wordCount)) return outline
        val triCount = views.rv.tri_count.toInt()
        for (t in 0 until triCount) {
            val faceIdx = if (t2fPtr != null && t < t2fCount) t2fPtr[t].toInt() else t
            val wIdx = faceIdx ushr WORD_SHIFT
            if (wIdx !in 0 until wordCount) continue
            if ((words[wIdx].toLong() and (1L shl (faceIdx and WORD_MASK))) == 0L) continue
            val i0 = tris[t * 3].toInt()
            val i1 = tris[t * 3 + 1].toInt()
            val i2 = tris[t * 3 + 2].toInt()
            if (i0 in 0 until views.vCount && i1 in 0 until views.vCount && i2 in 0 until views.vCount) {
                out.ensure(LINE_VERTEX_FLOATS * CORNERS)
                pushVertVertexUnchecked(out, views.verts, i0, col)
                pushVertVertexUnchecked(out, views.verts, i1, col)
                pushVertVertexUnchecked(out, views.verts, i2, col)
                outline.add(i0, i1, i2)
            }
        }
        return outline
    }

    private fun appendIdleVertexDots(out: FloatBatch, verts: CPointer<DmMoonshineVertex48>, vCount: Int, col: Rgba) {
        val step = ((vCount + MAX_IDLE_VERTEX_MARKERS - 1) / MAX_IDLE_VERTEX_MARKERS).coerceAtLeast(1)
        out.ensure(((vCount + step - 1) / step) * QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        var i = 0
        while (i < vCount) {
            pushVertPointQuadUnchecked(out, verts, i, col, IDLE_DOT_SIZE_PX)
            i += step
        }
    }

    private fun appendSelectedVertexDots(out: FloatBatch, views: NativeMeshViews, col: Rgba) {
        val words = views.ov.vert_select_words ?: return
        val wordCount = views.ov.vert_select_word_count.toInt()
        var selectedCount = 0
        for (wIdx in 0 until wordCount) {
            selectedCount += words[wIdx].toLong().countOneBits()
        }
        if (selectedCount == 0) return
        out.ensure(selectedCount * QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        for (wIdx in 0 until wordCount) {
            var bits = words[wIdx].toLong()
            while (bits != 0L) {
                val vIdx = wIdx * Long.SIZE_BITS + bits.countTrailingZeroBits()
                if (vIdx in 0 until views.vCount) {
                    pushVertPointQuadUnchecked(out, views.verts, vIdx, col, SEL_DOT_SIZE_PX)
                }
                bits = bits and (bits - 1L)
            }
        }
    }

    private fun pushVertVertexUnchecked(out: FloatBatch, verts: CPointer<DmMoonshineVertex48>, idx: Int, col: Rgba) {
        val v = verts[idx]
        out.put(v.px)
        out.put(v.py)
        out.put(v.pz)
        out.put(col.r)
        out.put(col.g)
        out.put(col.b)
        out.put(col.a)
    }

    private fun pushVertLine(out: FloatBatch, verts: CPointer<DmMoonshineVertex48>, a: Int, b: Int, col: Rgba) {
        out.ensure(LINE_VERTEX_FLOATS * 2)
        pushVertVertexUnchecked(out, verts, a, col)
        pushVertVertexUnchecked(out, verts, b, col)
    }

    private fun pushVertLineUnchecked(out: FloatBatch, verts: CPointer<DmMoonshineVertex48>, a: Int, b: Int, col: Rgba) {
        pushVertVertexUnchecked(out, verts, a, col)
        pushVertVertexUnchecked(out, verts, b, col)
    }

    private fun pushVertPointQuadUnchecked(out: FloatBatch, verts: CPointer<DmMoonshineVertex48>, idx: Int, col: Rgba, sizePx: Float) {
        val v = verts[idx]
        val px = v.px
        val py = v.py
        val pz = v.pz
        for (i in 0 until QUAD_VERTS_PER_POINT) {
            out.put(px)
            out.put(py)
            out.put(pz)
            out.put(quadCorners[i * 2])
            out.put(quadCorners[i * 2 + 1])
            out.put(col.r)
            out.put(col.g)
            out.put(col.b)
            out.put(col.a)
            out.put(sizePx)
        }
    }

    private fun concat(a: FloatArray, b: FloatArray): FloatArray = when {
        a.isEmpty() -> b
        b.isEmpty() -> a
        else -> FloatArray(a.size + b.size).also { out ->
            a.copyInto(out, 0)
            b.copyInto(out, a.size)
        }
    }
}
