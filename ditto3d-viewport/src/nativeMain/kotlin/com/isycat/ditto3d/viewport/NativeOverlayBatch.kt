@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import cnames.structs.DmScene
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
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
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal class NativeOverlayCache {
    var key: Long = Long.MIN_VALUE
    var depthLines: FloatArray = FloatArray(0)
    var depthTris: FloatArray = FloatArray(0)
    var depthPts: FloatArray = FloatArray(0)
    var selPts: FloatArray = FloatArray(0)
    var rebuildCount: Long = 0L

    fun invalidate() {
        key = Long.MIN_VALUE
        depthLines = FloatArray(0)
        depthTris = FloatArray(0)
        depthPts = FloatArray(0)
        selPts = FloatArray(0)
    }
}

/**
 * Builds packed GPU overlay batches directly from native `DmScene` pointers for `dittomesh-gpu`
 * (Vulkan/Metal) in Kotlin/Native: wireframe edges, UV seams, selected faces/edges/vertices,
 * symmetry planes, brush cursor, construction geometry, bones, and measure overlays.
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
    private const val FACE_SEL_ALPHA = 0.50f
    private const val WIRE_DARK_SCALE = 0.5f
    private const val WIRE_SHADED_ALPHA = 0.78f
    private const val WIRE_SHADED_UNSEL_ALPHA = 0.48f
    private const val WIRE_VOID_ALPHA = 0.86f
    private const val WIRE_UNSEL_ALPHA = 0.45f
    private const val SELECTION_MAGENTA_R = 1.0f
    private const val SELECTION_MAGENTA_G = 0.22f
    private const val SELECTION_MAGENTA_B = 0.84f
    private const val SEAM_RED_R = 1.0f
    private const val SEAM_RED_G = 0.22f
    private const val SEAM_RED_B = 0.22f
    private const val UV_CUT_ORANGE_R = 1.0f
    private const val UV_CUT_ORANGE_G = 0.56f
    private const val UV_CUT_ORANGE_B = 0.22f
    private const val POINT_VERTEX_FLOATS = 10
    private const val QUAD_VERTS_PER_POINT = 6
    private const val DEFAULT_BATCH_CAP = 256
    private const val CACHE_SEED = 17L
    private const val CACHE_PRIME = 31L
    private const val FLAG_WIRE = 1L
    private const val FLAG_SOLID = 2L
    private const val FLAG_SUBEDIT = 4L
    private const val BONE_LEN_EPS = 1e-5f
    private const val BONE_ORTHO_THRESH = 0.9f
    private const val BONE_SHOULDER_T = 0.22f
    private const val BONE_SEL_WIDTH_RATIO = 0.135f
    private const val BONE_IDLE_WIDTH_RATIO = 0.095f
    private const val BONE_CHEVRON_T1 = 0.56f
    private const val BONE_CHEVRON_T2 = 0.78f
    private const val BONE_CHEVRON_BACK = 0.10f
    private const val BONE_CHEVRON_WING = 0.55f
    private const val BONE_HEAD_SPHERE_RATIO = 0.72f
    private const val BONE_TAIL_SPHERE_RATIO = 0.44f
    private const val BONE_RING_SEGS = 10
    private const val BONE_OCT_SIDES = 4
    private const val BONE_HEAD_DOT_SEL_PX = 11.5f
    private const val BONE_TAIL_DOT_SEL_PX = 8.5f
    private const val BONE_HEAD_DOT_IDLE_PX = 6.0f
    private const val BONE_TAIL_DOT_IDLE_PX = 4.5f
    private const val BONE_FLOATS_PER_SEG_EST = 512
    private const val BONE_SEL_EDGE_G = 0.80f
    private const val BONE_SEL_EDGE_B = 0.16f
    private const val BONE_SEL_SPINE_G = 0.96f
    private const val BONE_SEL_SPINE_B = 0.74f
    private const val BONE_SEL_HEAD_G = 0.95f
    private const val BONE_SEL_HEAD_B = 0.66f
    private const val BONE_SEL_TAIL_G = 0.60f
    private const val BONE_SEL_TAIL_B = 0.14f
    private const val BONE_IDLE_EDGE_R = 0.46f
    private const val BONE_IDLE_EDGE_G = 0.78f
    private const val BONE_IDLE_EDGE_B = 0.98f
    private const val BONE_IDLE_EDGE_A = 0.74f
    private const val BONE_IDLE_SPINE_R = 0.76f
    private const val BONE_IDLE_SPINE_G = 0.90f
    private const val BONE_IDLE_SPINE_A = 0.84f
    private const val BONE_IDLE_TAIL_R = 0.52f
    private const val BONE_IDLE_TAIL_A = 0.78f
    private val boneTwoPi = (2.0 * PI).toFloat()

    private val boneSelEdgeCol = Rgba(1f, BONE_SEL_EDGE_G, BONE_SEL_EDGE_B, 1f)
    private val boneSelSpineCol = Rgba(1f, BONE_SEL_SPINE_G, BONE_SEL_SPINE_B, 1f)
    private val boneSelHeadCol = Rgba(1f, BONE_SEL_HEAD_G, BONE_SEL_HEAD_B, 1f)
    private val boneSelTailCol = Rgba(1f, BONE_SEL_TAIL_G, BONE_SEL_TAIL_B, 1f)
    private val boneIdleEdgeCol = Rgba(BONE_IDLE_EDGE_R, BONE_IDLE_EDGE_G, BONE_IDLE_EDGE_B, BONE_IDLE_EDGE_A)
    private val boneIdleSpineCol = Rgba(BONE_IDLE_SPINE_R, BONE_IDLE_SPINE_G, 1f, BONE_IDLE_SPINE_A)
    private val boneIdleTailCol = Rgba(BONE_IDLE_TAIL_R, BONE_IDLE_EDGE_G, BONE_IDLE_EDGE_B, BONE_IDLE_TAIL_A)
    private val boneRingAngles = FloatArray(BONE_RING_SEGS) { i -> (i.toFloat() / BONE_RING_SEGS) * boneTwoPi }
    private val boneRingCos = FloatArray(BONE_RING_SEGS) { i -> cos(boneRingAngles[i]) }
    private val boneRingSin = FloatArray(BONE_RING_SEGS) { i -> sin(boneRingAngles[i]) }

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
        val drawWire = style.shading == ShadingMode.Wireframe || style.showWireframeOverlay || scOv.inSubEdit
        val onSolid = style.shading != ShadingMode.Wireframe
        val needStatic = drawWire || scOv.inSubEdit

        val staticKey = if (needStatic) computeStaticKey(scene, req, drawWire, onSolid) else 0L
        val batches = if (!needStatic) {
            StaticBatches(emptyFloats, emptyFloats, emptyFloats, emptyFloats)
        } else {
            resolveStaticBatches(scene, req, cache, staticKey, drawWire)
        }
        val symPlanes = scOv.symmetryOverlay?.let(GpuSymmetryPlaneBatch::buildTriangles) ?: emptyFloats
        val overlayLines = buildDynamicOverlayLines(req)
        val bonePoints = buildBoneJointPoints(scOv.boneSegments)
        val overlayPoints = concat(batches.selPts, bonePoints)
        val boneKey = if (bonePoints.isNotEmpty()) computeBoneOverlayKey(scOv.boneSegments) else 0L
        val gens = computeOverlayGenerations(needStatic, staticKey, batches, boneKey, overlayPoints.isNotEmpty())
        return GpuOverlayVerts(
            depthLineVerts = batches.depthLines,
            overlayLineVerts = overlayLines,
            depthPointVerts = batches.depthPts,
            overlayPointVerts = overlayPoints,
            symPlaneVerts = symPlanes,
            depthTriVerts = batches.depthTris,
            generations = gens,
        )
    }

    private fun computeOverlayGenerations(
        needStatic: Boolean,
        staticKey: Long,
        batches: StaticBatches,
        boneKey: Long,
        hasOverlayPoints: Boolean,
    ): GpuOverlayGenerations {
        val gen = if (!needStatic) 0L else staticKey.takeIf { it != 0L } ?: 1L
        val overlayPtsGen = when {
            !hasOverlayPoints -> 0L
            boneKey != 0L -> (gen * CACHE_PRIME + boneKey).takeIf { it != 0L } ?: 1L
            else -> gen
        }
        return GpuOverlayGenerations(
            depthLines = if (batches.depthLines.isNotEmpty()) gen else 0L,
            depthPoints = if (batches.depthPts.isNotEmpty()) gen else 0L,
            overlayPoints = overlayPtsGen,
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
        val hasExtras = scOv.constructionOverlays.isNotEmpty() || req.measureOverlay != null
        val fgExtras = if (hasExtras) {
            GpuSceneExtrasOverlayBatch.build(scOv.constructionOverlays, emptyList(), req.measureOverlay)
        } else {
            emptyFloats
        }
        val fgBones = buildBoneOverlayLines(scOv.boneSegments)
        return concat(concat(fgCursor, fgExtras), fgBones)
    }

    private fun computeBoneOverlayKey(bones: List<BoneOverlaySegment>): Long {
        var h = CACHE_SEED
        for (bone in bones) {
            h = h * CACHE_PRIME + bone.head.x.toBits().toLong()
            h = h * CACHE_PRIME + bone.head.y.toBits().toLong()
            h = h * CACHE_PRIME + bone.head.z.toBits().toLong()
            h = h * CACHE_PRIME + bone.tail.x.toBits().toLong()
            h = h * CACHE_PRIME + bone.tail.y.toBits().toLong()
            h = h * CACHE_PRIME + bone.tail.z.toBits().toLong()
            h = h * CACHE_PRIME + if (bone.selected) 1L else 0L
        }
        return if (h == 0L) 1L else h
    }

    private fun buildBoneOverlayLines(bones: List<BoneOverlaySegment>): FloatArray {
        if (bones.isEmpty()) return emptyFloats
        val out = FloatBatch(bones.size * BONE_FLOATS_PER_SEG_EST)
        // Draw unselected bones first, then selected bones on top for crisp visual priority.
        for (bone in bones) if (!bone.selected) appendBoneLines(out, bone)
        for (bone in bones) if (bone.selected) appendBoneLines(out, bone)
        return out.toArray()
    }

    private class BoneFrame(val head: Vec3, val dir: Vec3, val u: Vec3, val v: Vec3, val len: Float, val width: Float)

    private fun appendBoneLines(out: FloatBatch, bone: BoneOverlaySegment) {
        val delta = bone.tail - bone.head
        val len = delta.length()
        if (len <= BONE_LEN_EPS) return
        val dir = delta * (1f / len)
        val (u, v) = boneBasis(dir)
        val w = len * if (bone.selected) BONE_SEL_WIDTH_RATIO else BONE_IDLE_WIDTH_RATIO
        val frame = BoneFrame(bone.head, dir, u, v, len, w)
        val shoulder = bone.head + dir * (len * BONE_SHOULDER_T)
        val edgeCol = if (bone.selected) boneSelEdgeCol else boneIdleEdgeCol
        val spineCol = if (bone.selected) boneSelSpineCol else boneIdleSpineCol
        val corners = arrayOf(shoulder + u * w, shoulder + v * w, shoulder - u * w, shoulder - v * w)
        for (i in 0 until BONE_OCT_SIDES) {
            val cur = corners[i]
            val nxt = corners[(i + 1) % BONE_OCT_SIDES]
            pushLine(out, bone.head, cur, edgeCol)
            pushLine(out, cur, bone.tail, edgeCol)
            pushLine(out, cur, nxt, edgeCol)
        }
        pushLine(out, bone.head, bone.tail, spineCol)
        appendDirectionChevron(out, frame, BONE_CHEVRON_T1, spineCol)
        if (bone.selected) {
            appendDirectionChevron(out, frame, BONE_CHEVRON_T2, boneSelHeadCol)
            appendJointSphere(out, bone.head, w * BONE_HEAD_SPHERE_RATIO, frame, boneSelHeadCol)
            appendJointSphere(out, bone.tail, w * BONE_TAIL_SPHERE_RATIO, frame, boneSelTailCol)
        } else {
            appendJointRing(out, bone.head, w * BONE_TAIL_SPHERE_RATIO, u to v, boneIdleSpineCol)
        }
    }

    private fun appendDirectionChevron(out: FloatBatch, f: BoneFrame, tPos: Float, col: Rgba) {
        val tip = f.head + f.dir * (f.len * tPos)
        val back = tip - f.dir * (f.len * BONE_CHEVRON_BACK)
        val wing = f.width * BONE_CHEVRON_WING
        pushLine(out, tip, back + f.u * wing, col)
        pushLine(out, tip, back - f.u * wing, col)
        pushLine(out, tip, back + f.v * wing, col)
        pushLine(out, tip, back - f.v * wing, col)
    }

    private fun appendJointSphere(out: FloatBatch, center: Vec3, radius: Float, f: BoneFrame, col: Rgba) {
        appendJointRing(out, center, radius, f.u to f.v, col)
        appendJointRing(out, center, radius, f.u to f.dir, col)
        appendJointRing(out, center, radius, f.v to f.dir, col)
    }

    private fun appendJointRing(out: FloatBatch, center: Vec3, radius: Float, axes: Pair<Vec3, Vec3>, col: Rgba) {
        val (axA, axB) = axes
        for (i in 0 until BONE_RING_SEGS) {
            val j = (i + 1) % BONE_RING_SEGS
            val p0 = center + axA * (boneRingCos[i] * radius) + axB * (boneRingSin[i] * radius)
            val p1 = center + axA * (boneRingCos[j] * radius) + axB * (boneRingSin[j] * radius)
            pushLine(out, p0, p1, col)
        }
    }

    private fun buildBoneJointPoints(bones: List<BoneOverlaySegment>): FloatArray {
        if (bones.isEmpty()) return emptyFloats
        val out = FloatBatch(bones.size * 2 * QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        for (bone in bones) {
            if (bone.selected) continue
            pushPointQuad(out, bone.head, boneIdleSpineCol, BONE_HEAD_DOT_IDLE_PX)
            pushPointQuad(out, bone.tail, boneIdleTailCol, BONE_TAIL_DOT_IDLE_PX)
        }
        for (bone in bones) {
            if (!bone.selected) continue
            pushPointQuad(out, bone.head, boneSelHeadCol, BONE_HEAD_DOT_SEL_PX)
            pushPointQuad(out, bone.tail, boneSelTailCol, BONE_TAIL_DOT_SEL_PX)
        }
        return out.toArray()
    }

    private fun boneBasis(n: Vec3): Pair<Vec3, Vec3> {
        val ref = if (abs(n.y) < BONE_ORTHO_THRESH) Vec3.UNIT_Y else Vec3.UNIT_X
        val u = ref.cross(n).normalized()
        val v = n.cross(u).normalized()
        return u to v
    }

    private class StaticBatches(val depthLines: FloatArray, val depthTris: FloatArray, val depthPts: FloatArray, val selPts: FloatArray)

    private fun computeStaticKey(scene: CPointer<DmScene>, req: NativeViewportRenderRequest, drawWire: Boolean, onSolid: Boolean): Long {
        val scOv = req.sceneOverlays
        val flags = (if (drawWire) FLAG_WIRE else 0L) +
            (if (onSolid) FLAG_SOLID else 0L) +
            (if (scOv.inSubEdit) FLAG_SUBEDIT else 0L)
        var h = CACHE_SEED * CACHE_PRIME + flags
        h = h * CACHE_PRIME + scOv.editContext.ordinal.toLong()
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
        val (selWire, idleWire) = wireColors(onSolid)
        val pickedCol = Rgba(SELECTION_MAGENTA_R, SELECTION_MAGENTA_G, SELECTION_MAGENTA_B, 1f)
        val palette = WirePalette(
            sel = selWire,
            idle = idleWire,
            picked = pickedCol,
            seam = Rgba(SEAM_RED_R, SEAM_RED_G, SEAM_RED_B, 1f),
            cut = Rgba(UV_CUT_ORANGE_R, UV_CUT_ORANGE_G, UV_CUT_ORANGE_B, 1f),
        )
        val faceFillCol = Rgba(SELECTION_MAGENTA_R, SELECTION_MAGENTA_G, SELECTION_MAGENTA_B, FACE_SEL_ALPHA)
        val idlePtCol = accentRgba(IDLE_VERT_ALPHA)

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
                if (scOv.inSubEdit && mesh.selected) {
                    val t2fCount = alloc<UIntVar>()
                    val t2fPtr = dm_mesh_tri_to_face(scene, mesh.id.toULong(), t2fCount.ptr)
                    appendSelectedFaces(depthTris, views, t2fPtr, t2fCount.value.toInt(), faceFillCol)
                    if (scOv.editContext == EditContext.Vertex) {
                        appendIdleVertexDots(depthPts, verts, views.vCount, idlePtCol)
                    }
                    appendSelectedVertexDots(selPts, views, pickedCol)
                }
            }
        }
        return StaticBatches(depthLines.toArray(), depthTris.toArray(), depthPts.toArray(), selPts.toArray())
    }

    private fun wireColors(onSolidMesh: Boolean): Pair<Rgba, Rgba> {
        val win = Ditto3dTheme.colors.window
        val muted = Ditto3dTheme.colors.textMuted
        return if (onSolidMesh) {
            Rgba(win.red * WIRE_DARK_SCALE, win.green * WIRE_DARK_SCALE, win.blue * WIRE_DARK_SCALE, WIRE_SHADED_ALPHA) to
                Rgba(win.red * WIRE_DARK_SCALE, win.green * WIRE_DARK_SCALE, win.blue * WIRE_DARK_SCALE, WIRE_SHADED_UNSEL_ALPHA)
        } else {
            accentRgba(WIRE_VOID_ALPHA) to Rgba(muted.red, muted.green, muted.blue, WIRE_UNSEL_ALPHA)
        }
    }

    private fun appendEdges(out: FloatBatch, views: NativeMeshViews, selected: Boolean, showSelectedEdges: Boolean, palette: WirePalette) {
        val pairs = views.ov.edge_pairs ?: return
        val flags = views.ov.edge_flags ?: return
        val baseCol = if (selected) palette.sel else palette.idle
        val highlightSelected = showSelectedEdges && selected
        val edgeCount = views.ov.edge_count.toInt()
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
            pushLine(out, posOf(views.verts, a), posOf(views.verts, b), col)
        }
    }

    private fun appendSelectedFaces(out: FloatBatch, views: NativeMeshViews, t2fPtr: CPointer<UIntVar>?, t2fCount: Int, col: Rgba) {
        val words = views.ov.face_select_words ?: return
        val wordCount = views.ov.face_select_word_count.toInt()
        if (wordCount <= 0) return
        val tris = views.rv.tri_indices ?: return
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
                pushVertex(out, posOf(views.verts, i0), col)
                pushVertex(out, posOf(views.verts, i1), col)
                pushVertex(out, posOf(views.verts, i2), col)
            }
        }
    }

    private fun appendIdleVertexDots(out: FloatBatch, verts: CPointer<DmMoonshineVertex48>, vCount: Int, col: Rgba) {
        val step = ((vCount + MAX_IDLE_VERTEX_MARKERS - 1) / MAX_IDLE_VERTEX_MARKERS).coerceAtLeast(1)
        var i = 0
        while (i < vCount) {
            pushPointQuad(out, posOf(verts, i), col, IDLE_DOT_SIZE_PX)
            i += step
        }
    }

    private fun appendSelectedVertexDots(out: FloatBatch, views: NativeMeshViews, col: Rgba) {
        val words = views.ov.vert_select_words ?: return
        val wordCount = views.ov.vert_select_word_count.toInt()
        for (wIdx in 0 until wordCount) {
            var bits = words[wIdx].toLong()
            while (bits != 0L) {
                val vIdx = wIdx * Long.SIZE_BITS + bits.countTrailingZeroBits()
                if (vIdx in 0 until views.vCount) {
                    pushPointQuad(out, posOf(views.verts, vIdx), col, SEL_DOT_SIZE_PX)
                }
                bits = bits and (bits - 1L)
            }
        }
    }

    private fun posOf(verts: CPointer<DmMoonshineVertex48>, idx: Int): Vec3 {
        val v = verts[idx]
        return Vec3(v.px, v.py, v.pz)
    }

    private fun pushPointQuad(out: FloatBatch, p: Vec3, col: Rgba, sizePx: Float) {
        out.ensure(QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        for (i in 0 until QUAD_VERTS_PER_POINT) {
            out.put(p.x)
            out.put(p.y)
            out.put(p.z)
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
