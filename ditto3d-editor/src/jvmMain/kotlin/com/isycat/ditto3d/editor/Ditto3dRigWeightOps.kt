package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.kernel.evalWorldBones
import com.isycat.ditto3d.kernel.setWeightPreview
import com.isycat.ditto3d.kernel.weightPaintDab
import com.isycat.ditto3d.viewport.SculptCursorState
import kotlinx.coroutines.launch

internal enum class RigSubMode(val label: String) {
    Skeleton("Skeleton"),
    WeightPaint("Weight Paint"),
}

internal enum class WeightBrushOp(val label: String, val brushKindCode: Int, val blendModeCode: Int) {
    Add("Add", brushKindCode = 0, blendModeCode = 1),
    Subtract("Subtract", brushKindCode = 0, blendModeCode = 2),
    Set("Set", brushKindCode = 0, blendModeCode = 0),
    Smooth("Smooth", brushKindCode = 1, blendModeCode = 0),
}

internal data class WeightBrushState(
    val op: WeightBrushOp = WeightBrushOp.Add,
    val targetWeight: Float = 1.0f,
    val radius: Float = 0.35f,
    val strength: Float = 0.50f,
    val autoNormalize: Boolean = true,
    val xMirror: Boolean = false,
)

private const val BONE_PICK_MAX_DIST = 0.22f
private const val BONE_CHILD_LEN = 0.45f
private const val MIN_VEC_EPS = 1e-6f

/**
 * Interactive Rigging & Weight Painting operations:
 * - 3D ray-segment bone picking
 * - Live posed 3D bone head/tail sync (`dm_skeleton_eval_world_bones`)
 * - Multi-mesh Group Weight Paint heatmap (`COLOR0`) & interactive `dm_weight_paint_dab` brushing
 */
internal object Ditto3dRigWeightOps {
    fun setSubMode(doc: Ditto3dDocument, mode: RigSubMode) {
        if (doc.rigSubMode == mode) return
        doc.rigSubMode = mode
        if (mode == RigSubMode.WeightPaint) {
            syncWeightHeatmap(doc)
        } else {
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

    fun pickBoneAtRay(doc: Ditto3dDocument, normX: Float, normY: Float): Boolean {
        val bones = doc.skeletonBones
        if (bones.isEmpty()) return false
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        var bestIdx = -1
        var bestDist = BONE_PICK_MAX_DIST
        for ((idx, bone) in bones.withIndex()) {
            val dist = rayToSegmentDistance(ray.origin, ray.direction, bone.head, bone.tail)
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = idx
            }
        }
        if (bestIdx < 0) return false
        selectBone(doc, bestIdx)
        doc.announce("Selected ${bones[bestIdx].name}")
        return true
    }

    fun addChildBone(doc: Ditto3dDocument) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: Ditto3dHierarchyOps.addSkeletonObject(doc)
        val existing = doc.bonesBySkeletonId[skelId].orEmpty()
        val parent = existing.getOrNull(doc.selectedBoneIndex.coerceIn(0, (existing.size - 1).coerceAtLeast(0)))
        val skelOrigin = doc.state.objectById(skelId)?.location ?: Vec3.ZERO
        val head = parent?.tail ?: skelOrigin
        val dir = parent?.let { (it.tail - it.head).normalized().takeIf { d -> d.length() > MIN_VEC_EPS } } ?: Vec3.UNIT_Y
        val tail = head + dir * BONE_CHILD_LEN
        val parentIdx = parent?.id ?: -1
        doc.context.scope.launch {
            val boneId = doc.actor.runOnKernel { scene ->
                val rig = doc.rigsByObjectId.getOrPut(skelId) { scene.studio.createRig() }
                rig.addBone(parentIdx, floatArrayOf(head.x, head.y, head.z), floatArrayOf(tail.x, tail.y, tail.z)).toInt()
            }
            val item = SkeletonBoneItem(boneId, "Bone ${boneId + 1}", parentIdx, head, tail)
            val next = existing + item
            doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to next)
            doc.selectedBoneIndex = next.lastIndex
            doc.announce("Add ${item.name}")
            doc.requestRender()
        }
    }

    fun refreshWorldBones(doc: Ditto3dDocument, skelId: Long) {
        val rig = doc.rigsByObjectId[skelId] ?: return
        val existing = doc.bonesBySkeletonId[skelId].orEmpty()
        doc.context.scope.launch {
            val posed = doc.actor.runOnKernel { rig.evalWorldBones() }
            if (posed.isEmpty()) return@launch
            val updated = posed.mapIndexed { idx, (h, t) ->
                val prev = existing.getOrNull(idx)
                SkeletonBoneItem(
                    id = idx,
                    name = prev?.name ?: "Bone ${idx + 1}",
                    parentId = prev?.parentId ?: (idx - 1),
                    head = Vec3(h[0], h[1], h[2]),
                    tail = Vec3(t[0], t[1], t[2]),
                )
            }
            doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to updated)
            doc.requestRender()
        }
    }

    fun syncWeightHeatmap(doc: Ditto3dDocument) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        val boneId = doc.skeletonBones.getOrNull(doc.selectedBoneIndex)?.id ?: return
        if (meshIds.isEmpty()) return
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                for (mid in meshIds) {
                    scene.setWeightPreview(mid, boneId)
                }
            }
            doc.requestRender()
        }
    }

    fun clearWeightHeatmap(doc: Ditto3dDocument) {
        val allMeshes = doc.state.order.filter { doc.state.objectById(it)?.isMesh == true }
        if (allMeshes.isEmpty()) return
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                for (mid in allMeshes) {
                    scene.setWeightPreview(mid, -1)
                }
            }
            doc.requestRender()
        }
    }

    fun paintWeightAtScreen(doc: Ditto3dDocument, normX: Float, normY: Float, invert: Boolean) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val boundIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).toSet()
        val boneId = doc.skeletonBones.getOrNull(doc.selectedBoneIndex)?.id ?: return
        if (boundIds.isEmpty()) return
        val wb = doc.weightBrush
        val effOp = if (invert && wb.op == WeightBrushOp.Add) WeightBrushOp.Subtract else wb.op
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                val res = scene.views.raycastScene(query)?.takeIf { it.meshId in boundIds } ?: return@runOnKernel null
                val h = res.hit
                val target = if (effOp == WeightBrushOp.Subtract) 1.0f else wb.targetWeight
                scene.weightPaintDab(
                    res.meshId,
                    WeightPaintDabArgs(
                        cx = h.posX,
                        cy = h.posY,
                        cz = h.posZ,
                        nx = h.normX,
                        ny = h.normY,
                        nz = h.normZ,
                        group = boneId.toShort(),
                        brushKind = effOp.brushKindCode,
                        blendMode = effOp.blendModeCode,
                        targetWeight = target,
                        radius = wb.radius,
                        strength = wb.strength,
                        autoNormalize = wb.autoNormalize,
                        xMirror = wb.xMirror,
                    ),
                )
                scene.setWeightPreview(res.meshId, boneId)
                res
            } ?: return@launch
            doc.sculptCursor = SculptCursorState(
                center = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ),
                normal = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ),
                radius = wb.radius,
                stroking = true,
            )
            doc.requestRender()
        }
    }

    internal fun rayToSegmentDistance(rayOrigin: Vec3, rayDir: Vec3, a: Vec3, b: Vec3): Float {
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
        return (pRay - pSeg).length()
    }
}
