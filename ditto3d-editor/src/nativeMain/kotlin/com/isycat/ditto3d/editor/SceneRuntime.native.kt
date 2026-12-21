@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import cnames.structs.DmScene
import cnames.structs.DmSkeleton
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneFileReader
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.kernel.cinterop.DmEditOverlayView
import com.isycat.ditto3d.kernel.cinterop.DmRenderView
import com.isycat.ditto3d.kernel.cinterop.DmUvOverlayView
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_edit_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_uv_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_add_bone
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_bone_count
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_compute_envelope_weights
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_compute_heat_weights
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_create
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_eval_world_bones
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_evaluate_and_skin
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_recalculate_roll
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_set_pose_trs
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_subdivide_bone
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_symmetrize_x
import com.isycat.ditto3d.kernel.cinterop.dm_weight_paint_dab
import com.isycat.ditto3d.kernel.cinterop.dm_weight_preview_to_color0
import com.isycat.ditto3d.viewport.NativeMeshDrawRequest
import com.isycat.ditto3d.viewport.NativeViewportBridge
import com.isycat.ditto3d.viewport.NativeViewportOverlays
import com.isycat.ditto3d.viewport.NativeViewportRenderRequest
import com.isycat.ditto3d.viewport.NativeViewportShading
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.ViewportPresentation
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.posix.memcpy
import kotlin.math.cos
import kotlin.math.sin

internal actual class SceneRuntime actual constructor(private val doc: Ditto3dDocument) {
    internal val actor = NativeSceneActor()
    internal val viewport = NativeViewportBridge(
        onKernelError = { msg -> doc.context.scope.launch { doc.announce(msg) } },
    )
    private var idleFlushJob: Job? = null
    internal val rigsByObjectId: MutableMap<Long, CPointer<DmSkeleton>> = LinkedHashMap()
    internal val rig: CPointer<DmSkeleton>?
        get() = Ditto3dHierarchyOps.activeSkeletonId(doc)?.let { rigsByObjectId[it] } ?: rigsByObjectId.values.firstOrNull()

    actual val hasRenderedFrame: Boolean get() = viewport.hasFrame || doc.frameBitmap != null
    actual val viewportPresentation: ViewportPresentation? get() = viewport
    actual val primitives: ScenePrimitives get() = actor
    actual val sceneFiles: SceneFileReader get() = actor
    actual val raycaster: SceneRaycaster get() = actor
    actual val meshExporter: MeshExporter get() = actor

    actual suspend fun exportProject(): ByteArray = doc.paint.exportPaintedScene()

    actual fun updateBrushCursor(cursor: SculptCursorState?) = viewport.updateBrushCursor(cursor)

    actual suspend fun readUvOverlay(meshId: Long): UvOverlaySnapshot = actor.runOnKernel { sc ->
        memScoped {
            val ov = alloc<DmUvOverlayView>()
            if (dm_mesh_sync_uv_overlay(sc, meshId.toULong(), ov.ptr) == 0) {
                return@memScoped UvOverlaySnapshot(FloatArray(0), ByteArray(0), 0)
            }
            val count = ov.edge_count.toInt()
            val pairsPtr = ov.uv_edge_pairs
            val flagsPtr = ov.uv_edge_flags
            if (count <= 0 || pairsPtr == null || flagsPtr == null) {
                return@memScoped UvOverlaySnapshot(FloatArray(0), ByteArray(0), 0)
            }
            val pairs = FloatArray(count * UV_FLOATS_PER_EDGE)
            pairs.usePinned { pin ->
                memcpy(pin.addressOf(0), pairsPtr, (pairs.size.toLong() * Float.SIZE_BYTES).convert())
            }
            val flags = ByteArray(count)
            flags.usePinned { pin ->
                memcpy(pin.addressOf(0), flagsPtr, count.toLong().convert())
            }
            UvOverlaySnapshot(pairs, flags, count)
        }
    }

    actual suspend fun readUvPreview(meshId: Long): Pair<UvOverlaySnapshot, ImageBitmap?> = readUvOverlay(meshId) to null

    actual fun requestFastRender() = scheduleRender(computeSubSelection = false, asyncReadback = true)

    actual fun requestRender() = scheduleRender(computeSubSelection = true, asyncReadback = false)

    internal fun renderImmediately(
        sc: CPointer<DmScene>,
        snap: SceneDocumentState,
        texturesOverride: Map<Long, List<PbrTextureSet>>? = null,
    ) {
        NativeSceneActor.enforceSelectionInvariantSync(sc, snap.selectedMeshIds.toLongArray(), snap.activeFeatureDomain)
        val req = buildRenderRequest(snap, snap.isInMeshSubEdit, texturesOverride)
        viewport.render(sc, req, asyncReadback = true)
    }

    internal fun scheduleIdleFlush() {
        idleFlushJob?.cancel()
        idleFlushJob = doc.context.scope.launch {
            delay(IDLE_FLUSH_DELAY_MS)
            actor.runOnKernel { viewport.flushPending() }
        }
    }

    private fun scheduleRender(computeSubSelection: Boolean, asyncReadback: Boolean) {
        idleFlushJob?.cancel()
        val ticket = actor.nextRevision()
        val snap = doc.state
        val inSubEdit = snap.isInMeshSubEdit
        val req = buildRenderRequest(snap, inSubEdit)
        doc.context.scope.launch {
            val subInfo = actor.runLatest(ticket) { sc ->
                NativeSceneActor.enforceSelectionInvariantSync(sc, snap.selectedMeshIds.toLongArray(), snap.activeFeatureDomain)
                val info = if (computeSubSelection && inSubEdit) collectSubSelection(sc, snap) else SubSelectionCounts() to null
                viewport.render(sc, req, asyncReadback = asyncReadback)
                info
            } ?: return@launch
            if (computeSubSelection) {
                doc.subSelectionCounts = subInfo.first
                doc.subSelectionCentroid = subInfo.second
            }
        }
        if (asyncReadback) {
            idleFlushJob = doc.context.scope.launch {
                delay(IDLE_FLUSH_DELAY_MS)
                actor.runOnKernel { viewport.flushPending() }
            }
        }
    }

    private fun buildRenderRequest(
        snap: SceneDocumentState,
        inSubEdit: Boolean,
        texturesOverride: Map<Long, List<PbrTextureSet>>? = null,
    ): NativeViewportRenderRequest {
        val effectiveEditCtx = snap.editContext
        val selected = snap.selectedIds.ifEmpty { setOfNotNull(snap.activeObjectId) }
        val texMap = texturesOverride ?: doc.texturesByMesh
        val shading = snap.viewportPrefs.shadingFor(snap.macroMode, snap.toolMode)
        val customSolo = doc.customChannelSolo
        val customSoloTex = doc.customSoloTextures
        val meshes = snap.order.mapNotNull { id ->
            val obj = snap.objectsById[id]?.takeIf { it.isMesh } ?: return@mapNotNull null
            if (!snap.isEffectivelyVisible(id)) return@mapNotNull null
            NativeMeshDrawRequest(
                id = obj.id,
                selected = id in selected,
                opacity = if (shading == ShadingMode.XRay) XRAY_OPACITY else 1f,
                materialTextures = resolveMaterialSlots(texMap[id].orEmpty(), customSolo, customSoloTex[id]),
            )
        }
        val effectiveSolo = if (customSolo != null) com.isycat.ditto3d.viewport.PbrChannelSolo.BaseColor else doc.channelSolo
        val style = NativeViewportShading(
            shading = shading,
            showGrid = snap.viewportPrefs.showGridFor(snap.macroMode, snap.toolMode),
            showWireframeOverlay = snap.viewportPrefs.showWireframeOverlay || inSubEdit,
            channelSolo = effectiveSolo,
            showMaterialBumps = true,
            bloom = snap.viewportPrefs.bloom,
            heightDisplacementScale = snap.viewportPrefs.effectiveHeightDisplacementScale,
        )
        val overlays = NativeViewportOverlays(
            editContext = effectiveEditCtx,
            inSubEdit = inSubEdit,
            sculptCursor = null,
            symmetryOverlay = symmetryPlane(snap),
            constructionOverlays = Ditto3dConstructionOps.collectOverlays(snap),
            boneSegments = Ditto3dHierarchyOps.collectBoneOverlays(doc),
        )
        return NativeViewportRenderRequest(
            width = doc.viewportWidthPx(),
            height = doc.viewportHeightPx(),
            camera = doc.camera,
            meshes = meshes,
            style = style,
            sceneOverlays = overlays,
        ).apply {
            measureOverlay = doc.measureSession.toOverlayData()
        }
    }

    private fun collectSubSelection(sc: CPointer<DmScene>, snap: SceneDocumentState): Pair<SubSelectionCounts, Vec3?> {
        val activeDomain = snap.activeFeatureDomain ?: return SubSelectionCounts() to null
        val acc = NativeSubSelectionAcc()
        for (id in snap.selectedMeshIds) {
            if (snap.isEffectivelyVisible(id)) {
                acc.accumulateMesh(sc, id)
            }
        }
        val (rawCounts, centroid) = acc.toResult()
        val counts = when (activeDomain) {
            SelectionDomain.Vertex -> SubSelectionCounts(vertices = rawCounts.vertices)
            SelectionDomain.Edge -> SubSelectionCounts(edges = rawCounts.edges)
            SelectionDomain.Face -> SubSelectionCounts(faces = rawCounts.faces)
        }
        return counts to centroid
    }

    actual val skeletons: SkeletonOperations = object : SkeletonOperations {
        override suspend fun addBone(skeletonId: Long, parent: Int, head: Vec3, tail: Vec3): Int = actor.runOnKernel {
            val target = rigsByObjectId.getOrPut(skeletonId) { requireNotNull(dm_skeleton_create()) }
            dm_skeleton_add_bone(target, parent, head.x, head.y, head.z, tail.x, tail.y, tail.z, 0f).toInt()
        }

        override suspend fun worldBones(skeletonId: Long): List<Pair<Vec3, Vec3>> = actor.runOnKernel {
            val target = rigsByObjectId[skeletonId] ?: return@runOnKernel emptyList()
            val count = dm_skeleton_bone_count(target).toInt()
            if (count <= 0) return@runOnKernel emptyList()
            val heads = FloatArray(count * VEC3_STRIDE)
            val tails = FloatArray(count * VEC3_STRIDE)
            val actual = heads.usePinned { hPin ->
                tails.usePinned { tPin ->
                    dm_skeleton_eval_world_bones(target, hPin.addressOf(0), tPin.addressOf(0), count.toUInt()).toInt()
                }
            }
            List(actual.coerceIn(0, count)) { i ->
                val o = i * VEC3_STRIDE
                Vec3(heads[o], heads[o + 1], heads[o + 2]) to Vec3(tails[o], tails[o + 1], tails[o + 2])
            }
        }

        override suspend fun bindSkin(skeletonId: Long, meshId: Long): Boolean = actor.runOnKernel { sc ->
            val target = rigsByObjectId[skeletonId] ?: return@runOnKernel false
            val id = meshId.toULong()
            val heatOk = dm_skeleton_compute_heat_weights(target, sc, id, HEAT_DIFFUSION_STEPS) != 0
            heatOk && dm_skeleton_evaluate_and_skin(target, sc, id, 1u) != 0
        }

        override suspend fun weightDab(meshId: Long, dab: WeightPaintDabArgs) {
            actor.runOnKernel { sc ->
                val id = meshId.toULong()
                dm_weight_paint_dab(
                    sc,
                    id,
                    dab.cx,
                    dab.cy,
                    dab.cz,
                    dab.nx,
                    dab.ny,
                    dab.nz,
                    dab.group.toUShort(),
                    -1,
                    dab.brushKind.toUInt(),
                    dab.blendMode.toUInt(),
                    0u,
                    dab.targetWeight,
                    dab.radius,
                    dab.strength,
                    if (dab.autoNormalize) 1u else 0u,
                    if (dab.xMirror) 1u else 0u,
                )
                dm_weight_preview_to_color0(sc, id, dab.group.toInt())
            }
        }

        override suspend fun editSkeleton(skeletonId: Long, op: String, meshId: Long, bone: Int) {
            actor.runOnKernel { sc ->
                val target = rigsByObjectId[skeletonId] ?: return@runOnKernel
                when (op) {
                    "subdiv-bone" -> dm_skeleton_subdivide_bone(target, bone.toUShort(), 1u)
                    "sym-x" -> dm_skeleton_symmetrize_x(target)
                    "recalc-roll" -> dm_skeleton_recalculate_roll(target, 0u, 0f, 0f, 0f)
                    "env-weights" -> dm_skeleton_compute_envelope_weights(target, sc, meshId.toULong())
                }
            }
        }

        override suspend fun pose(skeletonId: Long, meshId: Long, bone: Int, angles: Vec3) {
            actor.runOnKernel { sc ->
                val target = rigsByObjectId[skeletonId] ?: return@runOnKernel
                val hx = angles.x * HALF
                val hy = angles.y * HALF
                val hz = angles.z * HALF
                val cx = cos(hx)
                val sx = sin(hx)
                val cy = cos(hy)
                val sy = sin(hy)
                val cz = cos(hz)
                val sz = sin(hz)
                val qx = sx * cy * cz - cx * sy * sz
                val qy = cx * sy * cz + sx * cy * sz
                val qz = cx * cy * sz - sx * sy * cz
                val qw = cx * cy * cz + sx * sy * sz
                dm_skeleton_set_pose_trs(target, bone.toUShort(), 0f, 0f, 0f, qx, qy, qz, qw, 1f, 1f, 1f)
                dm_skeleton_evaluate_and_skin(target, sc, meshId.toULong(), 1u)
            }
        }
    }

    actual fun close() {
        idleFlushJob?.cancel()
        idleFlushJob = null
        viewport.close()
        doc.paint.closeAll()
        for (skel in rigsByObjectId.values) dm_skeleton_destroy(skel)
        rigsByObjectId.clear()
        actor.close()
    }

    private companion object {
        const val UV_FLOATS_PER_EDGE = 4
        const val UV_PREVIEW_PX = 512
        const val VEC3_STRIDE = 3
        const val XRAY_OPACITY = 0.55f
        const val IDLE_FLUSH_DELAY_MS = 18L
        const val HEAT_DIFFUSION_STEPS = 8u
        const val HALF = 0.5f
    }
}

internal val Ditto3dDocument.actor get() = platform.actor
internal val Ditto3dDocument.rig get() = platform.rig

internal class NativeSubSelectionAcc {
    private var vSel = 0
    private var eSel = 0
    private var fSel = 0
    private var sumX = 0.0
    private var sumY = 0.0
    private var sumZ = 0.0
    private var centCount = 0

    fun accumulateMesh(sc: CPointer<DmScene>, id: Long) = memScoped {
        val ov = alloc<DmEditOverlayView>()
        val rv = alloc<DmRenderView>()
        if (dm_mesh_sync_edit_overlay(sc, id.toULong(), ov.ptr) == 0) return@memScoped
        if (dm_mesh_sync_render_view(sc, id.toULong(), rv.ptr) == 0) return@memScoped
        accumulateVerts(ov, rv)
        ov.edge_flags?.let { flags ->
            for (e in 0 until ov.edge_count.toInt()) {
                if ((flags[e].toInt() and 1) != 0) eSel++
            }
        }
        ov.face_select_words?.let { words ->
            for (w in 0 until ov.face_select_word_count.toInt()) {
                fSel += words[w].toLong().countOneBits()
            }
        }
    }

    private fun accumulateVerts(ov: DmEditOverlayView, rv: DmRenderView) {
        val words = ov.vert_select_words ?: return
        val verts = rv.moonshine_vertices
        val vCount = rv.vertex_count.toInt()
        for (w in 0 until ov.vert_select_word_count.toInt()) {
            var bits = words[w].toLong()
            while (bits != 0L) {
                val idx = w * Long.SIZE_BITS + bits.countTrailingZeroBits()
                vSel++
                if (verts != null && idx in 0 until vCount) {
                    val v = verts[idx]
                    sumX += v.px
                    sumY += v.py
                    sumZ += v.pz
                    centCount++
                }
                bits = bits and (bits - 1L)
            }
        }
    }

    fun toResult(): Pair<SubSelectionCounts, Vec3?> {
        val centroid = if (centCount > 0) {
            Vec3((sumX / centCount).toFloat(), (sumY / centCount).toFloat(), (sumZ / centCount).toFloat())
        } else {
            null
        }
        return SubSelectionCounts(vSel, eSel, fSel) to centroid
    }
}

private fun resolveMaterialSlots(
    rawSlots: List<PbrTextureSet>,
    customSolo: String?,
    soloTex: com.isycat.ditto3d.viewport.Texture2D?,
): List<PbrTextureSet> {
    if (customSolo == null || soloTex == null) return rawSlots
    return if (rawSlots.isEmpty()) listOf(PbrTextureSet(baseColor = soloTex)) else rawSlots.map { it.copy(baseColor = soloTex) }
}
