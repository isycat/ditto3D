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
import com.isycat.ditto3d.core.SkeletonClip
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WorldBone
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.kernel.boneRotation
import com.isycat.ditto3d.kernel.cinterop.DmEditOverlayView
import com.isycat.ditto3d.kernel.cinterop.DmRenderView
import com.isycat.ditto3d.kernel.cinterop.DmUvOverlayView
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_edit_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_uv_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_add_bone
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_apply_pose
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_bone_count
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_clip_count
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_compute_envelope_weights
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_compute_heat_weights
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_create
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_duplicate
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_eval_world_bones
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_evaluate_and_skin
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_get_clip_length
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_get_clip_name
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_get_rolls
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_history_position
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_place_bone
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_recalculate_roll
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_retire_bone
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_seek_history
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_set_bone_name
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_set_pose_trs
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_subdivide_bone
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_symmetrize_x
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_transform
import com.isycat.ditto3d.kernel.cinterop.dm_skin_capture_rest_pose
import com.isycat.ditto3d.kernel.cinterop.dm_skin_transform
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
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.posix.memcpy
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

internal actual class SceneRuntime actual constructor(private val doc: Ditto3dDocument) {
    internal val actor = NativeSceneActor()
    internal val viewport = NativeViewportBridge(
        onNotDrawn = { doc.context.scope.launch { doc.noticeFailure(Ditto3dStrings.viewNotDrawn()) } },
    )
    private var idleFlushJob: Job? = null

    /** The middle of what is selected of the meshes, as last read. Only for the kernel's thread. */
    private var chosen: Vec3? = null

    /** Whether that still has to be read for the newest selection. A picture for a camera may replace the one that would do it. */
    @Volatile
    private var chosenIsOld = false

    /** Frees what this document holds, from when it is closed. */
    internal var closing: Job? = null
        private set
    internal val rigsByObjectId: MutableMap<Long, CPointer<DmSkeleton>> = LinkedHashMap()
    internal val rig: CPointer<DmSkeleton>?
        get() = Ditto3dHierarchyOps.activeSkeletonId(doc)?.let { rigsByObjectId[it] } ?: rigsByObjectId.values.firstOrNull()

    actual val hasRenderedFrame: Boolean get() = viewport.hasFrame || doc.frameBitmap != null
    actual val viewportPresentation: ViewportPresentation? get() = viewport
    actual val primitives: ScenePrimitives get() = actor
    actual val sceneFiles: SceneFileReader get() = actor
    actual val raycaster: SceneRaycaster get() = actor
    actual val meshExporter = MeshExporter { meshId, format, skeletonId ->
        actor.exportMesh(meshId, format) { rigsByObjectId[skeletonId] }
    }

    actual suspend fun exportProject(contents: ProjectContents): KernelProject = doc.paint.exportKernelProject(contents)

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
        val req = doc.renderRequest(snap, snap.isInMeshSubEdit, texturesOverride)
        viewport.render(sc, req.copy(handles = snap.handlePlace(doc.handleDrag, chosen, doc.bonesBySkeletonId)), asyncReadback = true)
    }

    /** Shows the previous step's frame if the GPU has finished it. Never waits; kernel thread only. */
    internal fun presentReadyFrame() {
        viewport.presentReadyFrame()
    }

    internal fun scheduleIdleFlush() {
        idleFlushJob?.cancel()
        idleFlushJob = launchIdleFlush()
    }

    /**
     * Shows the last frame of a burst of fast renders. It looks for the finished frame every few
     * milliseconds without waiting on the GPU, and only blocks for it once [IDLE_FLUSH_DELAY_MS] passed.
     */
    private fun launchIdleFlush(): Job = doc.context.scope.launch {
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < IDLE_FLUSH_DELAY_MS - IDLE_POLL_MS) {
            delay(IDLE_POLL_MS)
            actor.runOnKernel { viewport.presentReadyFrame() }
        }
        delay(IDLE_POLL_MS)
        actor.runOnKernel { viewport.flushPending() }
        if (viewport.needsRedraw) requestRender()
    }

    private fun scheduleRender(computeSubSelection: Boolean, asyncReadback: Boolean) {
        idleFlushJob?.cancel()
        val ticket = actor.nextRevision()
        val snap = doc.state
        val inSubEdit = snap.isInMeshSubEdit
        val req = doc.renderRequest(snap, inSubEdit)
        val drag = doc.handleDrag
        val bones = doc.bonesBySkeletonId
        if (computeSubSelection) chosenIsOld = true
        doc.context.scope.launch {
            val subInfo = actor.runLatest(ticket) { sc ->
                NativeSceneActor.enforceSelectionInvariantSync(sc, snap.selectedMeshIds.toLongArray(), snap.activeFeatureDomain)
                val info = if (chosenIsOld) readSelection(sc, snap) else null
                viewport.render(sc, req.copy(handles = snap.handlePlace(drag, chosen, bones)), asyncReadback = asyncReadback)
                info
            } ?: return@launch
            doc.subSelectionCounts = subInfo.first
            doc.subSelectionCentroid = subInfo.second
        }
        if (asyncReadback) idleFlushJob = launchIdleFlush()
    }

    private fun readSelection(sc: CPointer<DmScene>, snap: SceneDocumentState): Pair<SubSelectionCounts, Vec3?> {
        chosenIsOld = false
        val info = if (snap.isInMeshSubEdit) collectSubSelection(sc, snap) else SubSelectionCounts() to null
        chosen = info.second
        return info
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

        override suspend fun adopt(skeletonId: Long, handle: Long) {
            actor.runOnKernel { rigsByObjectId[skeletonId] = checkNotNull(handle.toCPointer()) }
        }

        override suspend fun duplicate(skeletonId: Long, copy: Long) {
            actor.runOnKernel { rigsByObjectId[copy] = checkNotNull(dm_skeleton_duplicate(rigsByObjectId[skeletonId])) }
        }

        override suspend fun worldBones(skeletonId: Long): List<WorldBone> = actor.runOnKernel {
            val target = rigsByObjectId[skeletonId] ?: return@runOnKernel emptyList()
            val count = dm_skeleton_bone_count(target).toInt()
            if (count <= 0) return@runOnKernel emptyList()
            val heads = FloatArray(count * VEC3_STRIDE)
            val tails = FloatArray(count * VEC3_STRIDE)
            val rolls = FloatArray(count)
            rolls.usePinned { dm_skeleton_get_rolls(target, it.addressOf(0), count.toUInt()) }
            val actual = heads.usePinned { hPin ->
                tails.usePinned { tPin ->
                    dm_skeleton_eval_world_bones(target, hPin.addressOf(0), tPin.addressOf(0), count.toUInt()).toInt()
                }
            }
            List(actual.coerceIn(0, count)) { i ->
                val o = i * VEC3_STRIDE
                WorldBone.fromKernel(
                    Vec3(heads[o], heads[o + 1], heads[o + 2]),
                    Vec3(tails[o], tails[o + 1], tails[o + 2]),
                    rolls[i],
                )
            }
        }

        override suspend fun placeBone(skeletonId: Long, bone: Int, place: WorldBone) {
            val (head, tail) = place
            actor.runOnKernel {
                val target = rigsByObjectId[skeletonId] ?: return@runOnKernel
                dm_skeleton_place_bone(target, bone.toUShort(), head.x, head.y, head.z, tail.x, tail.y, tail.z, place.roll)
            }
        }

        override suspend fun transform(skeletonId: Long, matrix: FloatArray) {
            actor.runOnKernel {
                val target = rigsByObjectId[skeletonId] ?: return@runOnKernel
                matrix.usePinned { dm_skeleton_transform(target, it.addressOf(0)) }
            }
        }

        override suspend fun transformSkin(meshId: Long, matrix: FloatArray) {
            actor.runOnKernel { sc -> matrix.usePinned { dm_skin_transform(sc, meshId.toULong(), it.addressOf(0)) } }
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
                    dab.mirrorGroup,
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
                    "skin" -> dm_skeleton_evaluate_and_skin(target, sc, meshId.toULong(), 1u)
                    "rest-mesh" -> dm_skin_capture_rest_pose(sc, meshId.toULong())
                    "apply-pose" -> dm_skeleton_apply_pose(target)
                    "retire-bone" -> dm_skeleton_retire_bone(target, bone.toUShort())
                }
            }
        }

        override suspend fun pose(skeletonId: Long, meshId: Long, bone: Int, angles: Vec3) {
            actor.runOnKernel { sc ->
                val target = rigsByObjectId[skeletonId] ?: return@runOnKernel
                val (qx, qy, qz, qw) = boneRotation(angles.x, angles.y, angles.z)
                dm_skeleton_set_pose_trs(target, bone.toUShort(), 0f, 0f, 0f, qx, qy, qz, qw, 1f, 1f, 1f)
                dm_skeleton_evaluate_and_skin(target, sc, meshId.toULong(), 1u)
            }
        }

        override suspend fun rename(skeletonId: Long, bone: Int, name: String) {
            actor.runOnKernel {
                val target = rigsByObjectId[skeletonId] ?: return@runOnKernel
                // An empty array has no address to pin.
                val utf8 = name.encodeToByteArray().asUByteArray()
                (utf8 + 0u).usePinned { dm_skeleton_set_bone_name(target, bone.toUInt(), it.addressOf(0), utf8.size.toULong()) }
            }
        }

        override suspend fun clips(skeletonId: Long): List<SkeletonClip> = actor.runOnKernel {
            val target = rigsByObjectId[skeletonId] ?: return@runOnKernel emptyList()
            val utf8 = UByteArray(CLIP_NAME_BYTES)
            List(dm_skeleton_clip_count(target).toInt()) { index ->
                val clip = index.toUInt()
                val length = utf8.usePinned { dm_skeleton_get_clip_name(target, clip, it.addressOf(0), CLIP_NAME_BYTES.toUInt()) }.toInt()
                val name = utf8.asByteArray().decodeToString(0, length.coerceAtMost(CLIP_NAME_BYTES)).trimEnd('\u0000')
                SkeletonClip(name, dm_skeleton_get_clip_length(target, clip))
            }
        }

        override suspend fun position(skeletonId: Long): Long = actor.runOnKernel {
            rigsByObjectId[skeletonId]?.let { dm_skeleton_history_position(it).toLong() } ?: 0L
        }

        override suspend fun seek(skeletonId: Long, position: Long) {
            actor.runOnKernel { rigsByObjectId[skeletonId]?.let { dm_skeleton_seek_history(it, position.toULong()) } }
        }
    }

    actual fun close() {
        idleFlushJob?.cancel()
        idleFlushJob = null
        // The kernel may still be painting, remeshing or drawing with all of this.
        closing = actor.closeWhenIdle {
            viewport.close()
            doc.paint.closeAll()
            for (skel in rigsByObjectId.values) dm_skeleton_destroy(skel)
            rigsByObjectId.clear()
        }
    }

    private companion object {
        const val UV_FLOATS_PER_EDGE = 4
        const val UV_PREVIEW_PX = 512
        const val VEC3_STRIDE = 3
        const val CLIP_NAME_BYTES = 256
        const val IDLE_FLUSH_DELAY_MS = 18L
        const val IDLE_POLL_MS = 3L
        const val HEAT_DIFFUSION_STEPS = 8u
    }
}

internal val Ditto3dDocument.actor get() = platform.actor
internal val Ditto3dDocument.rig get() = platform.rig

private const val XRAY_OPACITY = 0.55f

/** What the view shows of the scene as it is in [snap]. */
internal fun Ditto3dDocument.renderRequest(
    snap: SceneDocumentState,
    inSubEdit: Boolean,
    texturesOverride: Map<Long, List<PbrTextureSet>>? = null,
): NativeViewportRenderRequest {
    val effectiveEditCtx = snap.editContext
    val selected = snap.selectedIds.ifEmpty { setOfNotNull(snap.activeObjectId) }
    val texMap = texturesOverride ?: texturesByMesh
    val shading = snap.viewportPrefs.shadingFor(snap.macroMode, snap.toolMode)
    val customSolo = customChannelSolo
    val meshes = snap.order.mapNotNull { id ->
        val obj = snap.objectsById[id]?.takeIf { it.isMesh } ?: return@mapNotNull null
        if (!snap.isEffectivelyVisible(id)) return@mapNotNull null
        NativeMeshDrawRequest(
            id = obj.id,
            selected = id in selected,
            opacity = if (shading == ShadingMode.XRay) XRAY_OPACITY else 1f,
            materialTextures = if (customSolo == null) texMap[id].orEmpty() else soloTextures(id, texMap[id].orEmpty()),
        )
    }
    val effectiveSolo = if (customSolo != null) com.isycat.ditto3d.viewport.PbrChannelSolo.BaseColor else channelSolo
    val style = NativeViewportShading(
        shading = shading,
        showPaint = showsPaint(snap),
        showGrid = drawsGrid(snap),
        grid = gridStyle(),
        gridSpots = gridSpots.of(snap),
        showBackground = snap.showsBackground(),
        wireframe = snap.wireframeShare(),
        channelSolo = effectiveSolo,
        showMaterialBumps = true,
        bloom = snap.viewportPrefs.bloom,
        heightDisplacementScale = snap.projectSettings.shownHeightDepth,
    )
    val overlays = NativeViewportOverlays(
        editContext = effectiveEditCtx,
        inSubEdit = inSubEdit,
        sculptCursor = null,
        symmetryOverlay = symmetryPlane(snap),
        constructionOverlays = Ditto3dConstructionOps.collectOverlays(snap),
        planeCuts = planeCuts(),
        litFaceGroup = faceGroupLight.lit,
    )
    return NativeViewportRenderRequest(
        width = viewportWidthPx(),
        height = viewportHeightPx(),
        camera = camera,
        meshes = meshes,
        style = style,
        sceneOverlays = overlays,
    )
}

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
