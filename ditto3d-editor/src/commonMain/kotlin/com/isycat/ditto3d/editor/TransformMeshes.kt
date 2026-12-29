package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlin.math.PI
import kotlin.math.abs

private const val DEG_TO_RAD_F = (PI / 180.0).toFloat()
private const val EPS_TRANSFORM = 1e-4f
private const val MIN_SCALE_VAL = 0.01f
private const val MOVE_EPS = 1e-5f
private const val MERGE_MOVE = "move"
private const val MERGE_ROTATE = "rotate"
private const val MERGE_SCALE = "scale"

/** The meshes and skeletons that the Transform panel sets: the active one, and all others that are selected with it, without locked ones. */
internal val SceneEditorDocument.transformed: List<SceneObjectInfo>
    get() {
        val active = state.activeObject()?.takeIf { it.isMovable } ?: return emptyList()
        val others = state.selectedIds.mapNotNull(state::objectById).filter { it.isMovable && !it.locked && it.id != active.id }
        return if (active.locked && others.isNotEmpty()) others else others + active
    }

/**
 * Transforms objects, each with all that moves as one with it, as part of a drag in a number field. Such drags are faster than the kernel, so [matrices] is asked for what is
 * still missing once the edits before this one are done. It may find nothing. Edits with the same [step] are one undo step, and those
 * without one if they follow each other soon.
 */
private fun SceneEditorDocument.transformTo(
    ids: List<Long>,
    label: String,
    merge: String,
    step: Any?,
    matrices: (SceneObjectInfo) -> List<FloatArray>,
    settings: (SceneObjectInfo) -> SceneObjectInfo = { it },
) {
    // A skeleton that is selected with its mesh goes once, by what the active one of them is set to.
    val done = HashSet<Long>()
    val rigs = ids.sortedByDescending { it == state.activeObjectId }.mapNotNull { id ->
        if (id in done) null else (id to rigOf(id)).also { done += it.second.all }
    }
    val meshes = rigs.flatMap { it.second.meshes }
    val scope = if (step == null) EditScope(meshes, merge = merge) else EditScope.liveMeshes(meshes, step)
    history.edit(label, scope) {
        for ((id, rig) in rigs) {
            val now = state.objectById(id) ?: continue
            val missing = matrices(now)
            if (missing.isEmpty()) continue
            moveRig(rig, missing, label.takeIf { merge != MERGE_MOVE })
            val set = settings(now)
            val scaledBy = Vec3(set.scale.x / now.scale.x, set.scale.y / now.scale.y, set.scale.z / now.scale.z)
            noteTurnAndScale(rig, set.rotationDeg - now.rotationDeg, scaledBy)
            state = state.withUpdatedObject(id) { it.copy(rotationDeg = set.rotationDeg, scale = set.scale) }
        }
    }
}

/** Sets the turn of objects in degrees, each around its center. [to] gives an object's new one from what it has now. */
internal fun SceneEditorDocument.rotateTo(ids: List<Long>, step: Any?, to: (Vec3) -> Vec3) = transformTo(
    ids,
    Ditto3dStrings.toolRotate(),
    MERGE_ROTATE,
    step,
    matrices = { now ->
        val turn = to(now.rotationDeg) - now.rotationDeg
        listOf(Vec3.UNIT_X to turn.x, Vec3.UNIT_Y to turn.y, Vec3.UNIT_Z to turn.z)
            .filter { (_, degrees) -> abs(degrees) >= EPS_TRANSFORM }
            .map { (axis, degrees) -> rotationAroundPivotMat4(now.boundsWith(bonesBySkeletonId).center, axis, degrees * DEG_TO_RAD_F) }
    },
    settings = { it.copy(rotationDeg = to(it.rotationDeg)) },
)

/** Sets the size of objects, each around its center. [to] gives an object's new one from what it has now. */
internal fun SceneEditorDocument.scaleTo(ids: List<Long>, step: Any?, to: (Vec3) -> Vec3) {
    fun wanted(now: SceneObjectInfo) = to(now.scale).run {
        Vec3(x.coerceAtLeast(MIN_SCALE_VAL), y.coerceAtLeast(MIN_SCALE_VAL), z.coerceAtLeast(MIN_SCALE_VAL))
    }
    transformTo(
        ids,
        Ditto3dStrings.toolScale(),
        MERGE_SCALE,
        step,
        matrices = { now ->
            val next = wanted(now)
            val x = next.x / now.scale.x.coerceAtLeast(MIN_SCALE_VAL)
            val y = next.y / now.scale.y.coerceAtLeast(MIN_SCALE_VAL)
            val z = next.z / now.scale.z.coerceAtLeast(MIN_SCALE_VAL)
            val same = listOf(x, y, z).all { abs(it - 1f) < EPS_TRANSFORM }
            if (same) emptyList() else listOf(scaleAroundPivotMat4(now.boundsWith(bonesBySkeletonId).center, x, y, z))
        },
        settings = { it.copy(scale = wanted(it)) },
    )
}

/** Moves objects. [to] gives an object's new place from where it is now. */
internal fun SceneEditorDocument.translateTo(ids: List<Long>, step: Any?, to: (Vec3) -> Vec3) = transformTo(
    ids,
    Ditto3dStrings.toolMove(),
    MERGE_MOVE,
    step,
    matrices = { now ->
        val way = to(now.location) - now.location
        val same = abs(way.x) < MOVE_EPS && abs(way.y) < MOVE_EPS && abs(way.z) < MOVE_EPS
        if (same) emptyList() else listOf(translationMat4(way.x, way.y, way.z))
    },
)
