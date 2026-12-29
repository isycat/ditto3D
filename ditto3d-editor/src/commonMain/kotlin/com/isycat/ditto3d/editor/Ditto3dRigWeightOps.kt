package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WorldBone
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.viewport.SculptCursorState
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

private const val BONE_PICK_ANGULAR_TOL = 0.045f
private const val BONE_PICK_LEN_RATIO = 0.16f
private const val BONE_PICK_MIN_DIST = 0.03f
private const val BONE_PICK_MAX_DIST = 0.85f
private const val BONE_PICK_MIN_DEPTH = 0.05f

/** How near a click has to come to a bone to take its skeleton: nearer than in Rig mode, so that one beside it still deselects. */
private const val SKELETON_PICK = 0.5f
private const val BONE_CHILD_LEN = 0.45f
private const val BONE_STEP_Y = 0.6f
private const val MIN_VEC_EPS = 1e-6f
private const val MIN_BONE_LEN = 1e-4f
private const val ROLL_NOISE_DEG = 1e-3f
private const val MAX_GAME_INFLUENCES = 4

private val MIRROR_SUFFIX_PAIRS = listOf(
    ".L" to ".R",
    ".R" to ".L",
    "_L" to "_R",
    "_R" to "_L",
    ".l" to ".r",
    ".r" to ".l",
    "_l" to "_r",
    "_r" to "_l",
)

private fun mirrorBoneNameOf(name: String): String? {
    for ((from, to) in MIRROR_SUFFIX_PAIRS) {
        if (name.endsWith(from)) return name.removeSuffix(from) + to
    }
    return null
}

/** Bone hierarchy editing, rename, rest-transform editing and mirror-bone lookup for Rig mode. */
internal object Ditto3dRigBoneOps {
    fun findMirrorBone(bones: List<SkeletonBoneItem>, boneIndex: Int): SkeletonBoneItem? {
        val current = bones.getOrNull(boneIndex) ?: return null
        val mirrorName = mirrorBoneNameOf(current.name) ?: return null
        return bones.firstOrNull { it.name == mirrorName }
    }

    fun renameBone(doc: Ditto3dDocument, boneIndex: Int, newName: String) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || boneIndex !in bones.indices) return
        val updated = bones.mapIndexed { idx, bone ->
            if (idx == boneIndex) bone.copy(name = trimmed) else bone
        }
        doc.history.edit(Ditto3dStrings.actionRename(), EditScope()) {
            doc.platform.skeletons.rename(skelId, bones[boneIndex].id, trimmed)
            doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to updated)
            doc.announce("Renamed bone to $trimmed")
        }
    }

    fun updateBoneRest(doc: Ditto3dDocument, boneIndex: Int, head: Vec3, tail: Vec3, rollDeg: Float) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        val bone = bones.getOrNull(boneIndex) ?: return
        if ((tail - head).length() < MIN_BONE_LEN) return
        val meshes = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        doc.history.edit(Ditto3dStrings.rigEditBone(), EditScope(meshes, merge = "bone $skelId ${bone.id}")) {
            doc.platform.skeletons.placeBone(skelId, bone.id, WorldBone(head, tail, rollDeg))
            syncWorldBonesImmediate(doc, skelId, fastRender = false)
            doc.skinPosedMeshes(skelId, meshes)
        }
    }

    fun deleteBone(doc: Ditto3dDocument, boneIndex: Int) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        val removed = bones.getOrNull(boneIndex) ?: return
        val reparented = bones
            .filterIndexed { idx, _ -> idx != boneIndex }
            .map { b -> if (b.parentId == removed.id) b.copy(parentId = removed.parentId) else b }
        val meshes = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        doc.history.edit(Ditto3dStrings.objectDelete(removed.name), EditScope(meshes)) {
            doc.bonePoses.delete(skelId, removed.id)
            doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to reparented)
            doc.selectedBoneIndex = if (reparented.isEmpty()) 0 else boneIndex.coerceAtMost(reparented.lastIndex)
            // The kernel keeps the number of the bone. Whatever the bone moved follows its parent from now on.
            doc.platform.skeletons.editSkeleton(skelId, "retire-bone", 0L, removed.id)
            for (mid in meshes) doc.platform.skeletons.editSkeleton(skelId, "skin", mid, 0)
            syncWorldBonesImmediate(doc, skelId, fastRender = false)
            doc.showPosed(meshes)
            if (doc.rigSubMode == RigSubMode.WeightPaint) {
                if (reparented.isNotEmpty()) doc.syncWeightHeatmap() else doc.clearWeightHeatmap()
            }
            doc.announce("Deleted ${removed.name}")
            doc.requestRender()
        }
    }

    fun resetPose(doc: Ditto3dDocument, boneIndex: Int? = null) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        val toReset = if (boneIndex != null) listOfNotNull(bones.getOrNull(boneIndex)) else bones
        if (toReset.isEmpty()) return
        val meshes = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        val label = if (boneIndex != null) "Reset pose (${toReset.first().name})" else "Reset all pose"
        doc.history.edit(label, EditScope(meshes)) {
            for (b in toReset) {
                doc.bonePoses.record(skelId, b.id, Vec3.ZERO)
                for (mid in meshes.ifEmpty { listOf(0L) }) {
                    doc.platform.skeletons.pose(skelId, mid, b.id, Vec3.ZERO)
                }
            }
            syncWorldBonesImmediate(doc, skelId, fastRender = false)
            doc.announce(label)
        }
    }

    fun applyPose(doc: Ditto3dDocument) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        if (bones.isEmpty()) return
        val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        doc.history.edit(Ditto3dStrings.rigApplyPose(), EditScope(meshIds)) {
            // The meshes and the bones stay as they are posed, and that becomes their rest. The weights stay too.
            for (mid in meshIds) doc.platform.skeletons.editSkeleton(skelId, "rest-mesh", mid, 0)
            doc.platform.skeletons.editSkeleton(skelId, "apply-pose", 0L, 0)
            for (b in bones) doc.bonePoses.record(skelId, b.id, Vec3.ZERO)
            syncWorldBonesImmediate(doc, skelId, fastRender = false)
            val count = meshIds.size
            val suffix = if (count > 0) " ($count mesh${if (count == 1) "" else "es"})" else ""
            doc.announce("Applied pose$suffix")
        }
    }
}

private class WeightDabQuerySpec(
    val boundIds: Set<Long>,
    val activeBone: SkeletonBoneItem,
    val mirrorBone: SkeletonBoneItem?,
    val effOp: WeightBrushOp,
    val wb: WeightBrushState,
    val query: RayQuery,
)

internal class PendingWeightDab(val normX: Float, val normY: Float, val invert: Boolean)

internal class PendingBonePose(val skelId: Long, val boneId: Int, val angles: Vec3, val fastRender: Boolean)

internal class BonePoseEnd(val meshes: List<Long>, val cancelled: Boolean)

/** Per-document in-flight state for coalesced weight-paint strokes and live bone-pose drags. */
internal class RigGestureState {
    var weightDabInFlight = false
    var pendingWeightDab: PendingWeightDab? = null
    var weightStrokeActive = false
    var weightStrokeEnds = false
    var weightStrokeCancelled = false
    var poseInFlight = false
    var pendingPose: PendingBonePose? = null
    var poseDrags = false
    var poseEnd: BonePoseEnd? = null
    val isStrokeActive: Boolean get() = weightDabInFlight || pendingWeightDab != null
}

/**
 * Interactive Rigging & Weight Painting operations:
 * - Perspective-scaled 3D ray-segment bone picking
 * - Coalesced live posed 3D bone head/tail sync (`dm_skeleton_eval_world_bones`) & DQS skinning
 * - Multi-mesh Group Weight Paint heatmap (`COLOR0`) & coalesced zero-lag `dm_weight_paint_dab` brushing
 */
internal object Ditto3dRigWeightOps {

    fun setSubMode(doc: Ditto3dDocument, mode: RigSubMode) {
        if (doc.rigSubMode == mode) return
        doc.rigSubMode = mode
        if (mode == RigSubMode.WeightPaint) {
            syncWeightHeatmap(doc)
        } else {
            doc.sculptCursor = null
            clearWeightHeatmap(doc)
        }
    }

    fun selectBone(doc: Ditto3dDocument, boneIndex: Int) {
        val bones = doc.skeletonBones
        if (bones.isEmpty()) return
        val clamped = boneIndex.coerceIn(0, bones.lastIndex)
        doc.selectedBoneIndex = clamped
        if (doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint) {
            syncWeightHeatmap(doc)
        } else {
            doc.requestRender()
        }
    }

    fun findBoneAtRay(doc: Ditto3dDocument, normX: Float, normY: Float): Int {
        if (doc.state.bonesShare() == 0f) return -1
        val bones = doc.skeletonBones
        if (bones.isEmpty()) return -1
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        var bestIdx = -1
        var bestScore = 1f
        for ((idx, bone) in bones.withIndex()) {
            val score = missedBy(ray, bone)
            if (score < bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }
        return bestIdx
    }

    /** How far [ray] passes from a bone: below 1 it still hits it, and at 0 it goes through its middle. */
    fun missedBy(ray: Ray3, bone: SkeletonBoneItem): Float {
        val (dist, depth) = rayToSegmentHit(ray.origin, ray.direction, bone.head, bone.tail)
        val boneLen = (bone.tail - bone.head).length()
        val tol = max(depth * BONE_PICK_ANGULAR_TOL, boneLen * BONE_PICK_LEN_RATIO).coerceIn(BONE_PICK_MIN_DIST, BONE_PICK_MAX_DIST)
        return dist / tol
    }

    fun pickBoneAtRay(doc: Ditto3dDocument, normX: Float, normY: Float): Boolean {
        val bestIdx = findBoneAtRay(doc, normX, normY)
        if (bestIdx < 0) return false
        val bone = doc.skeletonBones.getOrNull(bestIdx) ?: return false
        selectBone(doc, bestIdx)
        val label = if (doc.rigSubMode == RigSubMode.WeightPaint) "Weight paint: ${bone.name}" else "Selected ${bone.name}"
        doc.announce(label)
        return true
    }

    fun addChildBone(doc: Ditto3dDocument, explicitParentIndex: Int? = null) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: Ditto3dHierarchyOps.addSkeletonObject(doc)
        val existing = doc.bonesBySkeletonId[skelId].orEmpty()
        val parentIdxInList = explicitParentIndex ?: doc.selectedBoneIndex
        val parent = existing.getOrNull(parentIdxInList.coerceIn(0, (existing.size - 1).coerceAtLeast(0)))
        val skelOrigin = doc.state.objectById(skelId)?.location ?: Vec3.ZERO
        val head = parent?.tail ?: skelOrigin
        val dir = parent?.let { (it.tail - it.head).normalized().takeIf { d -> d.length() > MIN_VEC_EPS } } ?: Vec3.UNIT_Y
        val tail = head + dir * BONE_CHILD_LEN
        val parentId = parent?.id ?: -1
        doc.history.edit(Ditto3dStrings.rigAddBone(), EditScope()) {
            val boneId = doc.platform.skeletons.addBone(skelId, parentId, head, tail)
            val item = SkeletonBoneItem(boneId, "Bone ${boneId + 1}", parentId, head, tail)
            doc.platform.skeletons.rename(skelId, boneId, item.name)
            val next = doc.bonesBySkeletonId[skelId].orEmpty() + item
            doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to next)
            doc.selectedBoneIndex = next.lastIndex
            doc.announce("Added ${item.name}")
            if (doc.rigSubMode == RigSubMode.WeightPaint) syncWeightHeatmap(doc) else doc.requestRender()
        }
    }

    private fun syncWeightHeatmap(doc: Ditto3dDocument) = doc.syncWeightHeatmap()
    private fun clearWeightHeatmap(doc: Ditto3dDocument) = doc.clearWeightHeatmap()

    fun paintWeightAtScreen(doc: Ditto3dDocument, normX: Float, normY: Float, invert: Boolean) {
        val g = doc.rigGesture
        g.pendingWeightDab = PendingWeightDab(normX, normY, invert)
        if (g.weightStrokeCancelled) return
        g.weightStrokeEnds = false
        if (!g.weightStrokeActive) beginWeightStroke(doc) else drainPendingWeightDab(doc)
    }

    private fun beginWeightStroke(doc: Ditto3dDocument) {
        val g = doc.rigGesture
        val meshes = doc.rigMeshIds()
        g.weightStrokeActive = true
        g.weightDabInFlight = true
        doc.context.scope.launch {
            try {
                doc.history.beginGesture(EditScope(meshes), opensEdit = true)
            } finally {
                g.weightDabInFlight = false
                drainPendingWeightDab(doc)
                recordWeightStroke(doc)
            }
        }
    }

    fun endWeightStroke(doc: Ditto3dDocument, cancelled: Boolean = false) {
        val g = doc.rigGesture
        if (!g.weightStrokeActive) return
        g.weightStrokeEnds = true
        if (cancelled) {
            g.weightStrokeCancelled = true
            g.pendingWeightDab = null
        }
        recordWeightStroke(doc)
    }

    private fun recordWeightStroke(doc: Ditto3dDocument) {
        val g = doc.rigGesture
        if (!g.weightStrokeActive) return
        val waits = g.weightDabInFlight || (g.pendingWeightDab != null && !g.weightStrokeCancelled)
        if (!g.weightStrokeEnds || waits) return
        val cancelled = g.weightStrokeCancelled
        g.weightStrokeActive = false
        g.weightStrokeCancelled = false
        doc.context.scope.launch {
            doc.history.endGesture(Ditto3dStrings.rigPaintWeights(), cancelled)
            if (cancelled) syncWeightHeatmap(doc)
        }
        if (g.pendingWeightDab != null) beginWeightStroke(doc)
    }

    private fun drainPendingWeightDab(doc: Ditto3dDocument) {
        val g = doc.rigGesture
        val req = g.pendingWeightDab.takeIf { !g.weightDabInFlight && !g.weightStrokeCancelled } ?: return
        g.pendingWeightDab = null
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val boundIds = doc.rigMeshIds(skelId).toSet()
        val bones = doc.skeletonBones
        val activeBone = bones.getOrNull(doc.selectedBoneIndex).takeIf { boundIds.isNotEmpty() } ?: return
        val wb = doc.weightBrush
        val effOp = if (req.invert && wb.op == WeightBrushOp.Add) WeightBrushOp.Subtract else wb.op
        val mirrorBone = if (wb.xMirror) Ditto3dRigBoneOps.findMirrorBone(bones, doc.selectedBoneIndex) else null
        val ray = doc.camera.screenRay(req.normX, req.normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        val spec = WeightDabQuerySpec(boundIds, activeBone, mirrorBone, effOp, wb, query)
        g.weightDabInFlight = true
        doc.context.scope.launch {
            try {
                applyWeightDabQuery(doc, spec)
            } finally {
                g.weightDabInFlight = false
                if (g.pendingWeightDab != null) drainPendingWeightDab(doc)
                recordWeightStroke(doc)
            }
        }
    }

    private suspend fun applyWeightDabQuery(doc: Ditto3dDocument, spec: WeightDabQuerySpec) {
        val singleId = spec.boundIds.singleOrNull()
        val (meshId, h) = if (singleId != null) {
            doc.input.raycastMesh(singleId, spec.query)?.let { singleId to it }
        } else {
            doc.raycaster.raycastScene(spec.query)?.takeIf { it.meshId in spec.boundIds }?.let { it.meshId to it.hit }
        } ?: return
        val pArgs = buildDabArgs(
            pos = Vec3(h.posX, h.posY, h.posZ),
            norm = Vec3(h.normX, h.normY, h.normZ),
            group = spec.activeBone.id.toShort(),
            mirrorGroup = spec.mirrorBone?.id ?: -1,
            op = spec.effOp,
            wb = spec.wb,
            xMirror = spec.wb.xMirror,
        )
        doc.platform.skeletons.weightDab(meshId, pArgs)
        doc.holdMesh(spec.boundIds)
        doc.sculptCursor = SculptCursorState(
            center = Vec3(h.posX, h.posY, h.posZ),
            normal = Vec3(h.normX, h.normY, h.normZ),
            radius = spec.wb.radius,
            stroking = true,
        )
        doc.requestFastRender()
    }

    private fun buildDabArgs(
        pos: Vec3,
        norm: Vec3,
        group: Short,
        mirrorGroup: Int = -1,
        op: WeightBrushOp,
        wb: WeightBrushState,
        xMirror: Boolean = false,
    ): WeightPaintDabArgs = WeightPaintDabArgs(
        cx = pos.x,
        cy = pos.y,
        cz = pos.z,
        nx = norm.x,
        ny = norm.y,
        nz = norm.z,
        group = group,
        brushKind = op.brushKindCode,
        blendMode = op.blendModeCode,
        targetWeight = if (op == WeightBrushOp.Subtract) 1.0f else wb.targetWeight,
        radius = wb.radius,
        strength = wb.strength,
        autoNormalize = wb.autoNormalize,
        xMirror = xMirror,
        mirrorGroup = mirrorGroup,
    )

    fun runWeightTool(doc: Ditto3dDocument, tool: String) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val targets = doc.rigMeshIds(skelId)
        if (targets.isEmpty()) return doc.notice(Ditto3dStrings.offNoMesh())
        val activeBone = doc.skeletonBones.getOrNull(doc.selectedBoneIndex)
        doc.history.edit(Ditto3dStrings.rigPaintWeights(), EditScope(targets)) {
            doc.holdMesh(targets, skelId)
            val label = executeWeightTool(doc, tool, targets, activeBone)
            if (doc.rigSubMode == RigSubMode.WeightPaint) doc.syncWeightHeatmap()
            doc.announce(label)
            doc.requestRender()
        }
    }

    private suspend fun executeWeightTool(doc: Ditto3dDocument, tool: String, targets: List<Long>, activeBone: SkeletonBoneItem?): String {
        val boneId = activeBone?.id ?: 0
        val boneName = activeBone?.name ?: "Bone"
        val wb = doc.weightBrush
        return when (tool) {
            "normalize" -> {
                for (mid in targets) doc.weightNormalizeAll(mid)
                "Normalized all weights"
            }
            "smooth" -> {
                for (mid in targets) doc.weightSmooth(mid, boneId.toShort())
                "Smoothed weights ($boneName)"
            }
            "limit4" -> {
                for (mid in targets) doc.weightLimitTotal(mid, MAX_GAME_INFLUENCES)
                "Limited to $MAX_GAME_INFLUENCES influences"
            }
            "mirror" -> {
                val dstId = Ditto3dRigBoneOps.findMirrorBone(doc.skeletonBones, doc.selectedBoneIndex)?.id ?: boneId
                for (mid in targets) doc.primitives.production.weightMirrorGroup(mid, boneId, dstId, wb.autoNormalize)
                "Mirrored weights ($boneName)"
            }
            "clear" -> {
                for (mid in targets) doc.weightClearGroup(mid, boneId.toShort(), wb.autoNormalize)
                "Cleared weights ($boneName)"
            }
            else -> ""
        }
    }

    internal fun rayToSegmentDistance(rayOrigin: Vec3, rayDir: Vec3, a: Vec3, b: Vec3): Float =
        rayToSegmentHit(rayOrigin, rayDir, a, b).first

    private fun rayToSegmentHit(rayOrigin: Vec3, rayDir: Vec3, a: Vec3, b: Vec3): Pair<Float, Float> {
        val u = rayDir.normalized()
        val v = b - a
        val w0 = rayOrigin - a
        val aDot = u.dot(u)
        val bDot = u.dot(v)
        val cDot = v.dot(v)
        val dDot = u.dot(w0)
        val eDot = v.dot(w0)
        val denom = aDot * cDot - bDot * bDot
        val sc: Float
        val tc: Float
        if (denom < MIN_VEC_EPS) {
            sc = 0f
            tc = if (cDot > MIN_VEC_EPS) (eDot / cDot).coerceIn(0f, 1f) else 0f
        } else {
            val rawTc = ((aDot * eDot - bDot * dDot) / denom).coerceIn(0f, 1f)
            tc = rawTc
            sc = ((bDot * tc - dDot) / aDot).coerceAtLeast(0f)
        }
        val pRay = rayOrigin + u * sc
        val pSeg = a + v * tc
        val depth = sc.coerceAtLeast(BONE_PICK_MIN_DEPTH)
        return (pRay - pSeg).length() to depth
    }
}

/** The skeleton with the bone that is seen at [ray] in Edit mode. */
internal fun SceneEditorDocument.skeletonAtRay(ray: Ray3): Long? {
    val inEdit = state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit
    if (!inEdit || state.bonesShare() == 0f) return null
    return bonesBySkeletonId.filterKeys(state::isEffectivelyVisible)
        .mapNotNull { (id, bones) -> bones.minOfOrNull { Ditto3dRigWeightOps.missedBy(ray, it) }?.let { id to it } }
        .filter { (_, missed) -> missed < SKELETON_PICK }
        .minByOrNull { (_, missed) -> missed }?.first
}

fun Ditto3dStudioActions.addSkeletonBone() {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: Ditto3dHierarchyOps.addSkeletonObject(doc)
    val existingBones = doc.bonesBySkeletonId[skelId].orEmpty()
    val skelOrigin = doc.state.objectById(skelId)?.location ?: Vec3.ZERO
    doc.history.edit(Ditto3dStrings.rigAddBone(), EditScope()) {
        val parentIdx = existingBones.lastOrNull()?.id ?: -1
        val yBase = existingBones.size * BONE_STEP_Y
        val head = Vec3(skelOrigin.x, skelOrigin.y + yBase, skelOrigin.z)
        val tail = Vec3(skelOrigin.x, skelOrigin.y + yBase + BONE_STEP_Y, skelOrigin.z)
        val boneId = doc.platform.skeletons.addBone(skelId, parentIdx, head, tail)
        val nextItem = SkeletonBoneItem(boneId, "Bone ${boneId + 1}", parentIdx, head, tail)
        doc.platform.skeletons.rename(skelId, boneId, nextItem.name)
        val next = existingBones + nextItem
        doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to next)
        doc.selectedBoneIndex = next.lastIndex
        doc.announce("Add bone ${boneId + 1}")
        doc.requestRender()
    }
}

fun Ditto3dStudioActions.bindSkinWeights() {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return doc.notice("Add a skeleton first")
    val bones = doc.bonesBySkeletonId[skelId].orEmpty()
    if (bones.isEmpty()) return doc.notice("Add a bone first")
    val meshIds = doc.rigMeshIds(skelId)
    if (meshIds.isEmpty()) return doc.notice(Ditto3dStrings.offNoMesh())
    doc.history.edit(Ditto3dStrings.rigBindSkin(), EditScope(meshIds)) {
        doc.holdMesh(meshIds, skelId)
        val boundCount = meshIds.count { doc.platform.skeletons.bindSkin(skelId, it) }
        if (boundCount > 0) {
            val boneWord = if (bones.size == 1) "bone" else "bones"
            val targetWord = if (boundCount == 1) "mesh" else "$boundCount meshes"
            doc.announce("Bound ${bones.size} $boneWord to $targetWord")
            if (doc.rigSubMode == RigSubMode.WeightPaint) doc.syncWeightHeatmap()
        } else {
            doc.notice("Add a bone first")
        }
        doc.requestRender()
    }
}

private suspend fun Ditto3dDocument.runEnvelopeBind(
    skeleton: Long,
    existing: List<SkeletonBoneItem>,
    activeBoneId: Int,
    targets: List<Long>,
) {
    if (existing.isEmpty()) {
        notice("Add a bone first")
        return
    }
    if (targets.isEmpty()) {
        notice(Ditto3dStrings.offNoMesh())
        return
    }
    holdMesh(targets, skeleton)
    for (mesh in targets) platform.skeletons.editSkeleton(skeleton, "env-weights", mesh, activeBoneId)
    val boneWord = if (existing.size == 1) "bone" else "bones"
    val targetWord = if (targets.size == 1) "mesh" else "${targets.size} meshes"
    announce("Bound ${existing.size} $boneWord (envelope) to $targetWord")
    if (rigSubMode == RigSubMode.WeightPaint) syncWeightHeatmap()
}

internal suspend fun Ditto3dDocument.runRigMenuAction(op: String, meshes: List<Long>) {
    val skeleton = Ditto3dHierarchyOps.activeSkeletonId(this) ?: return
    val existing = bonesBySkeletonId[skeleton].orEmpty()
    val activeBone = existing.getOrNull(selectedBoneIndex)
    val activeBoneId = activeBone?.id ?: 0
    when (op) {
        "env-weights" -> runEnvelopeBind(skeleton, existing, activeBoneId, meshes)
        "subdiv-bone" -> if (activeBone != null) {
            platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
            syncBonesAfterSubdivide(skeleton, activeBone)
            announce("Subdivided ${activeBone.name}")
        }
        "sym-x" -> if (existing.isNotEmpty()) {
            val bonesBefore = platform.skeletons.worldBones(skeleton).size
            platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
            syncBonesAfterSymmetrize(skeleton, existing, bonesBefore)
            announce("Symmetrized skeleton X")
        }
        "recalc-roll" -> if (existing.isNotEmpty()) {
            platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
            announce("Recalculated bone roll")
        }
        else -> platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
    }
    if (bonesBySkeletonId[skeleton] != null) syncWorldBonesImmediate(this, skeleton, fastRender = false)
}

private suspend fun Ditto3dDocument.syncBonesAfterSubdivide(skelId: Long, parent: SkeletonBoneItem) {
    val existing = bonesBySkeletonId[skelId].orEmpty()
    val posed = platform.skeletons.worldBones(skelId)
    val newId = posed.lastIndex
    if (newId < 0 || existing.any { it.id == newId }) return
    val newSeg = posed[newId]
    val parentSeg = posed.getOrNull(parent.id)
    val updated = existing.map { bone ->
        when {
            bone.id == parent.id && parentSeg != null -> bone.copy(head = parentSeg.head, tail = parentSeg.tail)
            bone.parentId == parent.id -> bone.copy(parentId = newId)
            else -> bone
        }
    } + SkeletonBoneItem(newId, "${parent.name}.001", parent.id, newSeg.head, newSeg.tail)
    bonesBySkeletonId = bonesBySkeletonId + (skelId to updated)
}

private suspend fun Ditto3dDocument.syncBonesAfterSymmetrize(skelId: Long, prev: List<SkeletonBoneItem>, bonesBefore: Int) {
    val posed = platform.skeletons.worldBones(skelId)
    if (posed.size <= bonesBefore) return
    val existingNames = prev.mapTo(HashSet()) { it.name }
    val mirrorCandidates = prev.sortedBy { it.id }.mapNotNull { bone ->
        mirrorBoneNameOf(bone.name)?.takeIf { it !in existingNames }?.let { bone to it }
    }
    val added = mutableListOf<SkeletonBoneItem>()
    val mapOldToNew = HashMap<Int, Int>()
    for ((offset, pair) in mirrorCandidates.withIndex()) {
        val newId = bonesBefore + offset
        val seg = posed.getOrNull(newId) ?: continue
        val (src, newName) = pair
        val parentMirror = mapOldToNew[src.parentId] ?: src.parentId
        added.add(SkeletonBoneItem(newId, newName, parentMirror, seg.head, seg.tail))
        mapOldToNew[src.id] = newId
    }
    if (added.isNotEmpty()) {
        bonesBySkeletonId = bonesBySkeletonId + (skelId to (prev + added))
    }
}

/** Takes over the roll that the kernel has, unless it differs by no more than the conversion to degrees makes. */
private fun BonePoses.showRoll(skelId: Long, boneId: Int, rollDeg: Float) {
    val shown = of(skelId, boneId)
    if (abs(shown.restRollDeg - rollDeg) <= ROLL_NOISE_DEG) return
    byBone[skelId to boneId] = shown.copy(restRollDeg = rollDeg)
}

/** Shows the bones of a skeleton where the kernel has moved them. */
internal suspend fun SceneEditorDocument.showMovedBones(skelId: Long) = syncWorldBonesImmediate(this, skelId, fastRender = false)

private suspend fun syncWorldBonesImmediate(doc: SceneEditorDocument, skelId: Long, fastRender: Boolean) {
    val existing = doc.bonesBySkeletonId[skelId].orEmpty()
    val posed = doc.skeletons.worldBones(skelId)
    if (posed.isEmpty()) return
    val byId = existing.associateBy { it.id }
    val updated = buildList {
        for (prev in existing) {
            val seg = posed.getOrNull(prev.id)
            if (seg != null) add(prev.copy(head = seg.head, tail = seg.tail)) else add(prev)
            if (seg != null) doc.bonePoses.showRoll(skelId, prev.id, seg.rollDeg)
        }
        for ((idx, seg) in posed.withIndex()) {
            if (idx !in byId && !doc.bonePoses.isDeleted(skelId, idx)) {
                val fallbackParent = lastOrNull()?.id ?: -1
                add(SkeletonBoneItem(idx, "Bone ${idx + 1}", fallbackParent, seg.head, seg.tail))
            }
        }
    }
    doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to updated)
    if (fastRender) doc.requestFastRender() else doc.requestRender()
}

internal fun Ditto3dDocument.poseBoneCoalesced(skelId: Long, boneId: Int, angles: Vec3, fastRender: Boolean) {
    rigGesture.pendingPose = PendingBonePose(skelId, boneId, angles, fastRender)
    drainPendingBonePose()
}

/** Starts a drag of a bone, which is one undo step up to [endBonePose]. */
internal fun Ditto3dDocument.beginBonePose(skelId: Long) {
    val g = rigGesture
    g.poseDrags = true
    g.poseInFlight = true
    context.scope.launch {
        try {
            history.beginGesture(EditScope(Ditto3dHierarchyOps.boundMeshIds(this@beginBonePose, skelId)), opensEdit = true)
        } finally {
            afterBonePose()
        }
    }
}

internal fun Ditto3dDocument.endBonePose(cancelled: Boolean = false) {
    val g = rigGesture
    val meshes = Ditto3dHierarchyOps.boundMeshIds(this, Ditto3dHierarchyOps.activeSkeletonId(this))
    g.poseEnd = BonePoseEnd(meshes, cancelled)
    if (!g.poseInFlight) afterBonePose()
}

private fun Ditto3dDocument.afterBonePose() {
    val g = rigGesture
    g.poseInFlight = false
    val end = g.poseEnd
    if (g.pendingPose != null) {
        drainPendingBonePose()
    } else if (end != null) {
        g.poseEnd = null
        g.poseDrags = false
        context.scope.launch {
            history.endGesture(Ditto3dStrings.rigPoseBone(), end.cancelled) { showPosed(end.meshes) }
        }
    }
}

private fun Ditto3dDocument.drainPendingBonePose() {
    val g = rigGesture
    if (g.poseInFlight) return
    val next = g.pendingPose ?: return
    g.pendingPose = null
    g.poseInFlight = true
    val meshes = Ditto3dHierarchyOps.boundMeshIds(this, next.skelId)
    val inDrag = g.poseDrags
    context.scope.launch {
        try {
            if (inDrag) {
                applyBonePose(next, meshes)
            } else {
                val scope = EditScope(meshes, merge = Triple("pose", next.skelId, next.boneId))
                history.run(Ditto3dStrings.rigPoseBone(), scope) {
                    applyBonePose(next, meshes)
                    showPosed(meshes)
                }
            }
        } finally {
            afterBonePose()
        }
    }
}

/** Bends the skin again after a change of a bone's rest, which shows only while some bone is posed. */
private suspend fun Ditto3dDocument.skinPosedMeshes(skelId: Long, meshes: List<Long>) {
    val poses = bonePoses.ofSkeletons(setOf(skelId)).filterValues { it.pitchDeg != 0f || it.yawDeg != 0f || it.rollDeg != 0f }
    val (key, pose) = poses.entries.firstOrNull() ?: return
    for (mesh in meshes) platform.skeletons.pose(skelId, mesh, key.second, Vec3(pose.pitchDeg, pose.yawDeg, pose.rollDeg))
    showPosed(meshes)
}

/** The place and size of the meshes in the panels, which a drag leaves alone until it ends. */
private suspend fun Ditto3dDocument.showPosed(meshes: List<Long>) {
    for (mesh in meshes) refreshGeometryAfterEdit(mesh)
}

private suspend fun Ditto3dDocument.applyBonePose(pose: PendingBonePose, meshes: List<Long>) {
    bonePoses.record(pose.skelId, pose.boneId, pose.angles)
    for (mesh in meshes.ifEmpty { listOf(0L) }) {
        platform.skeletons.pose(pose.skelId, mesh, pose.boneId, pose.angles)
    }
    syncWorldBonesImmediate(this, pose.skelId, fastRender = pose.fastRender)
}

internal fun Ditto3dDocument.poseBoneEuler(boneId: Int, pitchDeg: Float, yawDeg: Float, rollDeg: Float) {
    val skeleton = Ditto3dHierarchyOps.activeSkeletonId(this) ?: return
    if (boneId < 0) return
    poseBoneCoalesced(skeleton, boneId, Vec3(pitchDeg, yawDeg, rollDeg), fastRender = false)
}
