package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.viewport.ViewportDragEvent
import kotlin.math.round

private const val BONE_POSE_DEG_PER_PX = 0.45f
private const val BONE_POSE_FINE_SCALE = 0.25f
private const val BONE_POSE_SNAP_DEG = 15f
private const val BONE_POSE_MAX_DEG = 180f
private const val NORM_EPS = 1e-5f

private class BonePoseDragState(
    val skelId: Long,
    val boneId: Int,
    val boneName: String,
    val startAngles: Vec3,
    var accumAngles: Vec3 = startAngles,
    var appliedAngles: Vec3 = startAngles,
    var didDrag: Boolean = false,
)

/** Turning a bone by dragging it in the viewport. */
internal class BonePoseDrag(private val doc: Ditto3dDocument) {
    private var state: BonePoseDragState? = null

    val isActive: Boolean get() = state != null

    /** Selects the bone at a place in the view, if there is one, so that dragging turns it. */
    fun begin(normX: Float, normY: Float) {
        val hitIdx = Ditto3dRigWeightOps.findBoneAtRay(doc, normX, normY)
        if (hitIdx < 0) return
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bone = doc.skeletonBones.getOrNull(hitIdx) ?: return
        Ditto3dRigWeightOps.selectBone(doc, hitIdx)
        val pose = doc.bonePoses.of(skelId, bone.id)
        val start = Vec3(pose.pitchDeg, pose.yawDeg, pose.rollDeg)
        state = BonePoseDragState(skelId = skelId, boneId = bone.id, boneName = bone.name, startAngles = start)
    }

    fun drag(event: ViewportDragEvent) {
        val drag = state ?: return
        val scale = BONE_POSE_DEG_PER_PX * if (event.shift) BONE_POSE_FINE_SCALE else 1f
        val dxDeg = event.dxPx * scale
        val dyDeg = event.dyPx * scale
        val viewDir = doc.camera.facing()
        val viewRight = Vec3.UNIT_Y.cross(viewDir).normalized().takeIf { it.length() > NORM_EPS } ?: Vec3.UNIT_X
        val rotDelta = viewDir * (-dxDeg) + viewRight * dyDeg
        val raw = Vec3(
            clampPoseDeg(drag.accumAngles.x + rotDelta.x),
            clampPoseDeg(drag.accumAngles.y + rotDelta.y),
            clampPoseDeg(drag.accumAngles.z + rotDelta.z),
        )
        drag.accumAngles = raw
        val next = if (event.ctrl) {
            Vec3(snapPoseDeg(raw.x), snapPoseDeg(raw.y), snapPoseDeg(raw.z))
        } else {
            raw
        }
        drag.appliedAngles = next
        if (!drag.didDrag) doc.beginBonePose(drag.skelId)
        drag.didDrag = true
        doc.liveHeadsUp = angleChange(next - drag.startAngles)
        doc.poseBoneCoalesced(drag.skelId, drag.boneId, next, fastRender = true)
    }

    fun finish(commit: Boolean, wasDrag: Boolean) {
        val drag = state ?: return
        state = null
        doc.liveHeadsUp = ""
        if (!commit) {
            if (drag.didDrag) {
                doc.poseBoneCoalesced(drag.skelId, drag.boneId, drag.startAngles, fastRender = false)
                doc.endBonePose(cancelled = true)
            }
            doc.announce("Cancelled pose (${drag.boneName})")
            return
        }
        if (wasDrag && drag.didDrag) {
            doc.poseBoneCoalesced(drag.skelId, drag.boneId, drag.appliedAngles, fastRender = false)
            doc.endBonePose()
            doc.announce("Posed ${drag.boneName}")
        } else {
            doc.announce("Selected ${drag.boneName}")
        }
    }
}

private fun clampPoseDeg(deg: Float): Float = deg.coerceIn(
    -BONE_POSE_MAX_DEG,
    BONE_POSE_MAX_DEG,
)

private fun snapPoseDeg(deg: Float): Float {
    val step = BONE_POSE_SNAP_DEG
    return clampPoseDeg(round(deg / step) * step)
}
