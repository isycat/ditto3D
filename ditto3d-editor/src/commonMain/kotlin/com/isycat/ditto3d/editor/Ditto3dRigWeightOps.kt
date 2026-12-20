package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.viewport.SculptCursorState
import kotlinx.coroutines.launch
import kotlin.math.max

private const val BONE_PICK_ANGULAR_TOL = 0.045f
private const val BONE_PICK_LEN_RATIO = 0.16f
private const val BONE_PICK_MIN_DIST = 0.03f
private const val BONE_PICK_MAX_DIST = 0.85f
private const val BONE_PICK_MIN_DEPTH = 0.05f
private const val BONE_CHILD_LEN = 0.45f
private const val BONE_STEP_Y = 0.6f
private const val MIN_VEC_EPS = 1e-6f
private const val MIN_BONE_LEN = 1e-4f
private const val CLEAR_RADIUS_MULT = 20f
private const val CLEAR_MIN_RADIUS = 100f
private const val CLEAR_PASSES = 2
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

internal data class BonePoseState(val pitchDeg: Float = 0f, val yawDeg: Float = 0f, val rollDeg: Float = 0f, val restRollDeg: Float = 0f)

private fun mirrorBoneNameOf(name: String): String? {
    for ((from, to) in MIRROR_SUFFIX_PAIRS) {
        if (name.endsWith(from)) return name.removeSuffix(from) + to
    }
    return null
}

/**
 * Bone hierarchy editing, rename, rest-transform editing, mirror-bone lookup,
 * and persistent per-bone pose Euler state for Rig mode.
 */
internal object Ditto3dRigBoneOps {
    private val stateByBone = mutableStateMapOf<Pair<Long, Int>, BonePoseState>()
    private val deletedIdsBySkeleton = LinkedHashMap<Long, MutableSet<Int>>()

    fun boneState(skelId: Long?, boneId: Int): BonePoseState = skelId?.let { stateByBone[it to boneId] } ?: BonePoseState()

    fun isDeleted(skelId: Long, boneId: Int): Boolean = deletedIdsBySkeleton[skelId]?.contains(boneId) == true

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
        doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to updated)
        doc.announce("Renamed bone to $trimmed")
    }

    fun updateBoneRest(doc: Ditto3dDocument, boneIndex: Int, head: Vec3, tail: Vec3, rollDeg: Float) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        val bone = bones.getOrNull(boneIndex) ?: return
        if ((tail - head).length() < MIN_BONE_LEN) return
        val updated = bones.mapIndexed { idx, item ->
            if (idx == boneIndex) item.copy(head = head, tail = tail) else item
        }
        val prev = boneState(skelId, bone.id)
        stateByBone[skelId to bone.id] = prev.copy(restRollDeg = rollDeg)
        doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to updated)
        doc.requestRender()
    }

    fun deleteBone(doc: Ditto3dDocument, boneIndex: Int) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        val removed = bones.getOrNull(boneIndex) ?: return
        val reparented = bones
            .filterIndexed { idx, _ -> idx != boneIndex }
            .map { b -> if (b.parentId == removed.id) b.copy(parentId = removed.parentId) else b }
        deletedIdsBySkeleton.getOrPut(skelId) { LinkedHashSet() }.add(removed.id)
        stateByBone.remove(skelId to removed.id)
        doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to reparented)
        doc.selectedBoneIndex = if (reparented.isEmpty()) 0 else boneIndex.coerceAtMost(reparented.lastIndex)
        val targets = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).ifEmpty { listOf(0L) }
        doc.context.scope.launch {
            for (mid in targets) {
                doc.platform.skeletons.pose(skelId, mid, removed.id, Vec3.ZERO)
            }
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
        val targets = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).ifEmpty { listOf(0L) }
        for (b in toReset) {
            stateByBone[skelId to b.id] = boneState(skelId, b.id).copy(pitchDeg = 0f, yawDeg = 0f, rollDeg = 0f)
        }
        doc.context.scope.launch {
            for (b in toReset) {
                for (mid in targets) {
                    doc.platform.skeletons.pose(skelId, mid, b.id, Vec3.ZERO)
                }
            }
            Ditto3dRigWeightOps.refreshWorldBones(doc, skelId)
            val label = if (boneIndex != null) "Reset Pose (${toReset.first().name})" else "Reset All Pose"
            doc.announce(label)
        }
    }

    fun applyPose(doc: Ditto3dDocument) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bones = doc.bonesBySkeletonId[skelId].orEmpty()
        if (bones.isEmpty()) return
        val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        for (b in bones) {
            stateByBone[skelId to b.id] = boneState(skelId, b.id).copy(pitchDeg = 0f, yawDeg = 0f, rollDeg = 0f)
        }
        doc.context.scope.launch {
            val bound = meshIds.count { doc.platform.skeletons.bindSkin(skelId, it) }
            for (b in bones) {
                for (mid in meshIds.ifEmpty { listOf(0L) }) {
                    doc.platform.skeletons.pose(skelId, mid, b.id, Vec3.ZERO)
                }
            }
            Ditto3dRigWeightOps.refreshWorldBones(doc, skelId)
            val suffix = if (bound > 0) " ($bound mesh${if (bound == 1) "" else "es"})" else ""
            doc.announce("Applied Pose$suffix")
        }
    }

    internal fun recordPose(skelId: Long, boneId: Int, angles: Vec3) {
        val prev = boneState(skelId, boneId)
        stateByBone[skelId to boneId] = prev.copy(pitchDeg = angles.x, yawDeg = angles.y, rollDeg = angles.z)
    }

    fun stepSelectedBone(doc: Ditto3dDocument, delta: Int) {
        val bones = doc.skeletonBones
        if (bones.isEmpty()) return
        val count = bones.size
        val next = ((doc.selectedBoneIndex + delta) % count + count) % count
        Ditto3dRigWeightOps.selectBone(doc, next)
        val bone = bones[next]
        val prefix = if (doc.rigSubMode == RigSubMode.WeightPaint) "Weight Paint" else "Bone"
        doc.announce("$prefix: ${bone.name} (${next + 1}/$count)")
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

private data class PendingWeightDab(val doc: Ditto3dDocument, val normX: Float, val normY: Float, val invert: Boolean)

private data class PendingBonePose(val doc: Ditto3dDocument, val skelId: Long, val boneId: Int, val angles: Vec3, val fastRender: Boolean)

/**
 * Interactive Rigging & Weight Painting operations:
 * - Perspective-scaled 3D ray-segment bone picking
 * - Coalesced live posed 3D bone head/tail sync (`dm_skeleton_eval_world_bones`) & DQS skinning
 * - Multi-mesh Group Weight Paint heatmap (`COLOR0`) & coalesced zero-lag `dm_weight_paint_dab` brushing
 */
internal object Ditto3dRigWeightOps {
    private var weightDabInFlight = false
    private var pendingWeightDab: PendingWeightDab? = null
    internal val isStrokeActive: Boolean get() = weightDabInFlight || pendingWeightDab != null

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
        val bones = doc.skeletonBones
        if (bones.isEmpty()) return -1
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        var bestIdx = -1
        var bestScore = 1f
        for ((idx, bone) in bones.withIndex()) {
            val (dist, depth) = rayToSegmentHit(ray.origin, ray.direction, bone.head, bone.tail)
            val boneLen = (bone.tail - bone.head).length()
            val tol = max(depth * BONE_PICK_ANGULAR_TOL, boneLen * BONE_PICK_LEN_RATIO)
                .coerceIn(BONE_PICK_MIN_DIST, BONE_PICK_MAX_DIST)
            val score = dist / tol
            if (score < bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }
        return bestIdx
    }

    fun pickBoneAtRay(doc: Ditto3dDocument, normX: Float, normY: Float): Boolean {
        val bestIdx = findBoneAtRay(doc, normX, normY)
        if (bestIdx < 0) return false
        val bone = doc.skeletonBones.getOrNull(bestIdx) ?: return false
        selectBone(doc, bestIdx)
        val label = if (doc.rigSubMode == RigSubMode.WeightPaint) "Weight Paint: ${bone.name}" else "Selected ${bone.name}"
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
        doc.context.scope.launch {
            val boneId = doc.platform.skeletons.addBone(skelId, parentId, head, tail)
            val item = SkeletonBoneItem(boneId, "Bone ${boneId + 1}", parentId, head, tail)
            val next = existing + item
            doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to next)
            doc.selectedBoneIndex = next.lastIndex
            doc.announce("Added ${item.name}")
            if (doc.rigSubMode == RigSubMode.WeightPaint) syncWeightHeatmap(doc) else doc.requestRender()
        }
    }

    fun refreshWorldBones(doc: Ditto3dDocument, skelId: Long) {
        doc.context.scope.launch {
            syncWorldBonesImmediate(doc, skelId, fastRender = false)
        }
    }

    private fun syncWeightHeatmap(doc: Ditto3dDocument) = doc.syncWeightHeatmap()
    private fun clearWeightHeatmap(doc: Ditto3dDocument) = doc.clearWeightHeatmap()

    fun paintWeightAtScreen(doc: Ditto3dDocument, normX: Float, normY: Float, invert: Boolean) {
        pendingWeightDab = PendingWeightDab(doc, normX, normY, invert)
        drainPendingWeightDab()
    }

    fun endWeightStroke() {
        pendingWeightDab = null
    }

    private fun drainPendingWeightDab() {
        if (weightDabInFlight) return
        val req = pendingWeightDab ?: return
        pendingWeightDab = null
        val doc = req.doc
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val boundIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).toSet()
        val bones = doc.skeletonBones
        val activeBone = bones.getOrNull(doc.selectedBoneIndex) ?: return
        if (boundIds.isEmpty()) return
        val wb = doc.weightBrush
        val effOp = if (req.invert && wb.op == WeightBrushOp.Add) WeightBrushOp.Subtract else wb.op
        val mirrorBone = if (wb.xMirror) Ditto3dRigBoneOps.findMirrorBone(bones, doc.selectedBoneIndex) else null
        val ray = doc.camera.screenRay(req.normX, req.normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        val spec = WeightDabQuerySpec(boundIds, activeBone, mirrorBone, effOp, wb, query)
        weightDabInFlight = true
        doc.context.scope.launch {
            try {
                applyWeightDabQuery(doc, spec)
            } finally {
                weightDabInFlight = false
                if (pendingWeightDab != null) drainPendingWeightDab()
            }
        }
    }

    private suspend fun applyWeightDabQuery(doc: Ditto3dDocument, spec: WeightDabQuerySpec) {
        val hit = doc.raycaster.raycastScene(spec.query)?.takeIf { it.meshId in spec.boundIds } ?: return
        val h = hit.hit
        val mirrorBone = spec.mirrorBone
        if (mirrorBone != null) {
            // Mirror onto paired .L/.R bone first so preview color0 ends on the active bone.
            val mArgs = buildDabArgs(
                pos = Vec3(-h.posX, h.posY, h.posZ),
                norm = Vec3(-h.normX, h.normY, h.normZ),
                group = mirrorBone.id.toShort(),
                op = spec.effOp,
                wb = spec.wb,
            )
            doc.platform.skeletons.weightDab(hit.meshId, mArgs)
        }
        val pArgs = buildDabArgs(
            pos = Vec3(h.posX, h.posY, h.posZ),
            norm = Vec3(h.normX, h.normY, h.normZ),
            group = spec.activeBone.id.toShort(),
            op = spec.effOp,
            wb = spec.wb,
            xMirror = spec.wb.xMirror && mirrorBone == null,
        )
        doc.platform.skeletons.weightDab(hit.meshId, pArgs)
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
    )

    fun runWeightTool(doc: Ditto3dDocument, tool: String) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val targets = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        if (targets.isEmpty()) return doc.announce("Attach Skeleton to a Mesh or Group First")
        val activeBone = doc.skeletonBones.getOrNull(doc.selectedBoneIndex)
        doc.context.scope.launch {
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
                "Normalized All Weights"
            }
            "smooth" -> {
                for (mid in targets) doc.weightSmooth(mid, boneId.toShort())
                "Smoothed Weights ($boneName)"
            }
            "limit4" -> {
                for (mid in targets) doc.weightLimitTotal(mid, MAX_GAME_INFLUENCES)
                "Limited to $MAX_GAME_INFLUENCES Influences"
            }
            "mirror" -> {
                val dstId = Ditto3dRigBoneOps.findMirrorBone(doc.skeletonBones, doc.selectedBoneIndex)?.id ?: boneId
                for (mid in targets) doc.primitives.production.weightMirrorGroup(mid, boneId, dstId, wb.autoNormalize)
                "Mirrored Weights ($boneName)"
            }
            "clear" -> {
                for (mid in targets) clearBoneWeightsOnMesh(doc, mid, boneId.toShort(), wb.autoNormalize)
                "Cleared Weights ($boneName)"
            }
            else -> ""
        }
    }

    private suspend fun clearBoneWeightsOnMesh(doc: Ditto3dDocument, meshId: Long, group: Short, autoNormalize: Boolean) {
        val bounds = doc.state.objectById(meshId)?.bounds
        val c = bounds?.center ?: Vec3.ZERO
        val extent = bounds?.let { (it.max - it.min).length() } ?: 1f
        val clearRadius = (extent * CLEAR_RADIUS_MULT).coerceAtLeast(CLEAR_MIN_RADIUS)
        val args = WeightPaintDabArgs(
            cx = c.x,
            cy = c.y,
            cz = c.z,
            nx = 0f,
            ny = 1f,
            nz = 0f,
            group = group,
            brushKind = WeightBrushOp.Subtract.brushKindCode,
            blendMode = WeightBrushOp.Subtract.blendModeCode,
            targetWeight = 1f,
            radius = clearRadius,
            strength = 1f,
            autoNormalize = autoNormalize,
            xMirror = false,
        )
        repeat(CLEAR_PASSES) {
            doc.platform.skeletons.weightDab(meshId, args)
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

fun Ditto3dStudioActions.addSkeletonBone() {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: Ditto3dHierarchyOps.addSkeletonObject(doc)
    val existingBones = doc.bonesBySkeletonId[skelId].orEmpty()
    val skelOrigin = doc.state.objectById(skelId)?.location ?: Vec3.ZERO
    doc.context.scope.launch {
        val parentIdx = existingBones.lastOrNull()?.id ?: -1
        val yBase = existingBones.size * BONE_STEP_Y
        val head = Vec3(skelOrigin.x, skelOrigin.y + yBase, skelOrigin.z)
        val tail = Vec3(skelOrigin.x, skelOrigin.y + yBase + BONE_STEP_Y, skelOrigin.z)
        val boneId = doc.platform.skeletons.addBone(skelId, parentIdx, head, tail)
        val nextItem = SkeletonBoneItem(boneId, "Bone ${boneId + 1}", parentIdx, head, tail)
        val next = existingBones + nextItem
        doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to next)
        doc.selectedBoneIndex = next.lastIndex
        doc.announce("Add Bone ${boneId + 1}")
        doc.requestRender()
    }
}

fun Ditto3dStudioActions.bindSkinWeights() {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return doc.announce("Add a Skeleton First")
    val bones = doc.bonesBySkeletonId[skelId].orEmpty()
    if (bones.isEmpty()) return doc.announce("Add a Bone First")
    val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
    if (meshIds.isEmpty()) return doc.announce("Attach Skeleton to a Mesh or Group First")
    doc.context.scope.launch {
        val boundCount = meshIds.count { doc.platform.skeletons.bindSkin(skelId, it) }
        if (boundCount > 0) {
            val boneWord = if (bones.size == 1) "bone" else "bones"
            val targetWord = if (boundCount == 1) "mesh" else "$boundCount meshes"
            doc.announce("Bound ${bones.size} $boneWord to $targetWord")
            if (doc.rigSubMode == RigSubMode.WeightPaint) doc.syncWeightHeatmap()
        } else {
            doc.announce("Add a Bone First")
        }
        doc.requestRender()
    }
}

private suspend fun Ditto3dDocument.runEnvelopeBind(skeleton: Long, existing: List<SkeletonBoneItem>, activeBoneId: Int) {
    if (existing.isEmpty()) {
        announce("Add a Bone First")
        return
    }
    val targets = Ditto3dHierarchyOps.boundMeshIds(this, skeleton)
    if (targets.isEmpty()) {
        announce("Attach Skeleton to a Mesh or Group First")
        return
    }
    for (mesh in targets) platform.skeletons.editSkeleton(skeleton, "env-weights", mesh, activeBoneId)
    val boneWord = if (existing.size == 1) "bone" else "bones"
    val targetWord = if (targets.size == 1) "mesh" else "${targets.size} meshes"
    announce("Bound ${existing.size} $boneWord (Envelope) to $targetWord")
    if (rigSubMode == RigSubMode.WeightPaint) syncWeightHeatmap()
}

internal suspend fun Ditto3dDocument.runRigMenuAction(op: String) {
    val skeleton = Ditto3dHierarchyOps.activeSkeletonId(this) ?: return
    val existing = bonesBySkeletonId[skeleton].orEmpty()
    val activeBone = existing.getOrNull(selectedBoneIndex)
    val activeBoneId = activeBone?.id ?: 0
    when (op) {
        "env-weights" -> runEnvelopeBind(skeleton, existing, activeBoneId)
        "subdiv-bone" -> if (activeBone != null) {
            platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
            syncBonesAfterSubdivide(skeleton, activeBone)
            announce("Subdivided ${activeBone.name}")
        }
        "sym-x" -> if (existing.isNotEmpty()) {
            platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
            syncBonesAfterSymmetrize(skeleton, existing)
            announce("Symmetrized Skeleton X")
        }
        "recalc-roll" -> if (existing.isNotEmpty()) {
            platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
            announce("Recalculated Bone Roll")
        }
        else -> platform.skeletons.editSkeleton(skeleton, op, 0, activeBoneId)
    }
    Ditto3dRigWeightOps.refreshWorldBones(this, skeleton)
}

private suspend fun Ditto3dDocument.syncBonesAfterSubdivide(skelId: Long, parent: SkeletonBoneItem) {
    val existing = bonesBySkeletonId[skelId].orEmpty()
    val posed = platform.skeletons.worldBones(skelId)
    if (posed.size <= existing.size) return
    val newId = posed.lastIndex
    val newSeg = posed[newId]
    val parentSeg = posed.getOrNull(parent.id)
    val updated = existing.map { bone ->
        when {
            bone.id == parent.id && parentSeg != null -> bone.copy(head = parentSeg.first, tail = parentSeg.second)
            bone.parentId == parent.id -> bone.copy(parentId = newId)
            else -> bone
        }
    } + SkeletonBoneItem(newId, "${parent.name}.001", parent.id, newSeg.first, newSeg.second)
    bonesBySkeletonId = bonesBySkeletonId + (skelId to updated)
}

private suspend fun Ditto3dDocument.syncBonesAfterSymmetrize(skelId: Long, prev: List<SkeletonBoneItem>) {
    val posed = platform.skeletons.worldBones(skelId)
    if (posed.size <= prev.size) return
    val existingNames = prev.mapTo(HashSet()) { it.name }
    val mirrorCandidates = prev.mapNotNull { bone ->
        mirrorBoneNameOf(bone.name)?.takeIf { it !in existingNames }?.let { bone to it }
    }
    val added = mutableListOf<SkeletonBoneItem>()
    val mapOldToNew = HashMap<Int, Int>()
    for ((offset, pair) in mirrorCandidates.withIndex()) {
        val newId = prev.size + offset
        val seg = posed.getOrNull(newId) ?: continue
        val (src, newName) = pair
        val parentMirror = mapOldToNew[src.parentId] ?: src.parentId
        added.add(SkeletonBoneItem(newId, newName, parentMirror, seg.first, seg.second))
        mapOldToNew[src.id] = newId
    }
    if (added.isNotEmpty()) {
        bonesBySkeletonId = bonesBySkeletonId + (skelId to (prev + added))
    }
}

private suspend fun syncWorldBonesImmediate(doc: Ditto3dDocument, skelId: Long, fastRender: Boolean) {
    val existing = doc.bonesBySkeletonId[skelId].orEmpty()
    val posed = doc.platform.skeletons.worldBones(skelId)
    if (posed.isEmpty()) return
    val byId = existing.associateBy { it.id }
    val updated = buildList {
        for (prev in existing) {
            val seg = posed.getOrNull(prev.id)
            if (seg != null) add(prev.copy(head = seg.first, tail = seg.second)) else add(prev)
        }
        for ((idx, seg) in posed.withIndex()) {
            if (idx !in byId && !Ditto3dRigBoneOps.isDeleted(skelId, idx)) {
                val fallbackParent = lastOrNull()?.id ?: -1
                add(SkeletonBoneItem(idx, "Bone ${idx + 1}", fallbackParent, seg.first, seg.second))
            }
        }
    }
    doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to updated)
    if (fastRender) doc.requestFastRender() else doc.requestRender()
}

private var poseInFlight = false
private var pendingPose: PendingBonePose? = null

internal fun Ditto3dDocument.poseBoneCoalesced(skelId: Long, boneId: Int, angles: Vec3, fastRender: Boolean) {
    Ditto3dRigBoneOps.recordPose(skelId, boneId, angles)
    pendingPose = PendingBonePose(this, skelId, boneId, angles, fastRender)
    drainPendingBonePose()
}

private fun drainPendingBonePose() {
    if (poseInFlight) return
    val next = pendingPose ?: return
    pendingPose = null
    poseInFlight = true
    val targets = Ditto3dHierarchyOps.boundMeshIds(next.doc, next.skelId).ifEmpty { listOf(0L) }
    next.doc.context.scope.launch {
        try {
            for (mesh in targets) {
                next.doc.platform.skeletons.pose(next.skelId, mesh, next.boneId, next.angles)
            }
            syncWorldBonesImmediate(next.doc, next.skelId, fastRender = next.fastRender)
        } finally {
            poseInFlight = false
            if (pendingPose != null) drainPendingBonePose()
        }
    }
}

internal fun Ditto3dDocument.poseBoneEuler(boneIndex: Int, pitchDeg: Float, yawDeg: Float, rollDeg: Float) {
    val skeleton = Ditto3dHierarchyOps.activeSkeletonId(this) ?: return
    if (boneIndex < 0) return
    poseBoneCoalesced(skeleton, boneIndex, Vec3(pitchDeg, yawDeg, rollDeg), fastRender = false)
}
