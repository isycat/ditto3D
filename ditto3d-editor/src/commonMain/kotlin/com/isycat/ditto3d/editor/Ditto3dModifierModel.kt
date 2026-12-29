package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

internal enum class ObjectModifierKind(val code: Int) {
    Subdivision(MOD_CODE_SUBSURF),
    Mirror(MOD_CODE_MIRROR),
    Solidify(MOD_CODE_SOLIDIFY),
    Bevel(MOD_CODE_BEVEL),
    Array(MOD_CODE_ARRAY),
    Displace(MOD_CODE_DISPLACE),
    Smooth(MOD_CODE_SMOOTH),
    Decimate(MOD_CODE_DECIMATE),
    VoxelRemesh(MOD_CODE_VOXEL_REMESH),
    SmoothByAngle(MOD_CODE_SMOOTH_ANGLE),
    WeightedNormal(MOD_CODE_WEIGHTED_NORMAL),
    SimpleDeform(MOD_CODE_SIMPLE_DEFORM),
    Weld(MOD_CODE_WELD),
    Triangulate(MOD_CODE_TRIANGULATE),
    EdgeSplit(MOD_CODE_EDGE_SPLIT),
    Screw(MOD_CODE_SCREW),
    Shrinkwrap(MOD_CODE_SHRINKWRAP),
}

internal data class ObjectModifierItem(
    val uid: Long,
    val kind: ObjectModifierKind,
    val enabled: Boolean = true,
    val collapsed: Boolean = false,
    val subdivLevels: Int = 1,
    val thickness: Float = DEFAULT_MOD_THICKNESS,
    val offset: Float = 0f,
    val axis: Int = 0,
    val mirrorBisect: Boolean = true,
    val weldThreshold: Float = DEFAULT_WELD_THRESHOLD,
    val bevelWidth: Float = DEFAULT_BEVEL_WIDTH,
    val bevelSegments: Int = DEFAULT_BEVEL_SEGMENTS,
    val bevelProfile: Float = DEFAULT_BEVEL_PROFILE,
    val bevelClampOverlap: Boolean = true,
    val angleDegrees: Float = DEFAULT_ANGLE_DEG,
    val arrayCount: Int = DEFAULT_ARRAY_COUNT,
    val arrayOffsetX: Float = DEFAULT_ARRAY_OFFSET_X,
    val arrayOffsetY: Float = 0f,
    val arrayOffsetZ: Float = 0f,
    val arrayCircular: Boolean = false,
    val arrayAngleDeg: Float = FULL_CIRCLE_DEG,
    val arrayRandomize: Float = 0f,
    val displaceStrength: Float = DEFAULT_DISPLACE_STRENGTH,
    val smoothFactor: Float = DEFAULT_MOD_SMOOTH,
    val smoothIterations: Int = DEFAULT_MOD_ITERS,
    val decimateRatio: Float = DEFAULT_MOD_DECIMATE,
    val preserveBoundaries: Boolean = true,
    val voxelSize: Float = DEFAULT_MOD_VOXEL,
    val voxelSmoothIters: Int = DEFAULT_VOXEL_SMOOTH,
    val keepSharp: Boolean = true,
    val deformMode: Int = 0,
    val deformFactor: Float = DEFAULT_DEFORM_FACTOR,
    val triangulateMethod: Int = DEFAULT_TRIANGULATE_METHOD,
    val screwOffset: Float = 0f,
    val screwSteps: Int = DEFAULT_SCREW_STEPS,
    val shrinkwrapTargetId: Long = 0L,
    val shrinkwrapOffset: Float = DEFAULT_SHRINKWRAP_OFFSET,
    val shrinkwrapMode: Int = 0,
) {
    fun toKernelParams(): FloatArray = when (kind) {
        ObjectModifierKind.Subdivision -> floatArrayOf(subdivLevels.toFloat())
        ObjectModifierKind.Mirror -> floatArrayOf(axis.toFloat(), boolFloat(mirrorBisect), weldThreshold)
        ObjectModifierKind.Solidify -> floatArrayOf(thickness, offset)
        ObjectModifierKind.Bevel -> floatArrayOf(
            bevelWidth,
            bevelSegments.toFloat(),
            bevelProfile,
            boolFloat(bevelClampOverlap),
            angleDegrees,
        )
        ObjectModifierKind.Array -> floatArrayOf(
            arrayCount.toFloat(),
            arrayOffsetX,
            arrayOffsetY,
            arrayOffsetZ,
            boolFloat(arrayCircular),
            axis.toFloat(),
            arrayAngleDeg,
            arrayRandomize,
        )
        ObjectModifierKind.Displace -> floatArrayOf(displaceStrength)
        ObjectModifierKind.Smooth -> floatArrayOf(smoothFactor, smoothIterations.toFloat())
        ObjectModifierKind.Decimate -> floatArrayOf(decimateRatio, boolFloat(preserveBoundaries))
        ObjectModifierKind.VoxelRemesh -> floatArrayOf(voxelSize, voxelSmoothIters.toFloat())
        ObjectModifierKind.SmoothByAngle -> floatArrayOf(angleDegrees)
        ObjectModifierKind.WeightedNormal -> floatArrayOf(boolFloat(keepSharp))
        ObjectModifierKind.SimpleDeform -> floatArrayOf(deformMode.toFloat(), deformFactor, axis.toFloat())
        ObjectModifierKind.Weld -> floatArrayOf(weldThreshold)
        ObjectModifierKind.Triangulate -> floatArrayOf(triangulateMethod.toFloat())
        ObjectModifierKind.EdgeSplit -> floatArrayOf(angleDegrees)
        ObjectModifierKind.Screw -> floatArrayOf(arrayAngleDeg, screwOffset, screwSteps.toFloat(), axis.toFloat())
        ObjectModifierKind.Shrinkwrap -> floatArrayOf(shrinkwrapTargetId.toFloat(), shrinkwrapOffset, shrinkwrapMode.toFloat())
    }
}

private fun boolFloat(v: Boolean): Float = if (v) 1f else 0f

internal fun SceneEditorDocument.addObjectModifier(meshId: Long, kind: ObjectModifierKind, targetMeshId: Long = 0L) {
    val item = newObjectModifier(meshId, kind, targetMeshId)
    editModifiers(EditScope.mesh(meshId), Ditto3dStrings.modAdd(), change = { it + item }) { appendModifier(meshId, item) }
}

/** The axis that a new modifier of this kind works along or round. */
internal val ObjectModifierKind.usualAxis: Int
    get() = when (this) {
        ObjectModifierKind.Array, ObjectModifierKind.SimpleDeform, ObjectModifierKind.Screw -> 1
        else -> 0
    }

internal fun SceneEditorDocument.newObjectModifier(meshId: Long, kind: ObjectModifierKind, targetMeshId: Long): ObjectModifierItem {
    val resolvedTarget = if (kind == ObjectModifierKind.Shrinkwrap) {
        targetMeshId.takeIf { it != 0L && it != meshId }
            ?: state.order.mapNotNull { state.objectsById[it] }.firstOrNull { it.isMesh && it.id != meshId }?.id
            ?: 0L
    } else {
        0L
    }
    return ObjectModifierItem(
        uid = nextModifierUid++,
        kind = kind,
        axis = kind.usualAxis,
        shrinkwrapTargetId = resolvedTarget,
    )
}

internal suspend fun ScenePrimitives.appendModifier(meshId: Long, item: ObjectModifierItem) =
    setModifierSlot(meshId, -1, item.kind.code, item.enabled, item.toKernelParams())

/** Shows a change of the modifiers of a mesh at once, and makes it in the kernel as one undo step. */
internal fun SceneEditorDocument.editModifiers(
    scope: EditScope,
    label: String,
    change: (List<ObjectModifierItem>) -> List<ObjectModifierItem>,
    kernelChange: suspend ScenePrimitives.() -> Unit,
) {
    val meshId = scope.meshes.single()
    val edit = Any()
    val changeAll = { all: Map<Long, List<ObjectModifierItem>> -> all + (meshId to change(all[meshId].orEmpty())) }
    history.modifiers.show(edit, changeAll)
    context.scope.launch {
        try {
            history.run(label, scope) {
                history.modifiers.change(changeAll)
                primitives.kernelChange()
                refreshGeometryAfterEdit(meshId)
            }
        } finally {
            history.modifiers.done(edit)
        }
    }
}

/** What is set in the panel of the modifier is one step. */
internal fun SceneEditorDocument.updateObjectModifier(meshId: Long, uid: Long, transform: (ObjectModifierItem) -> ObjectModifierItem) {
    val current = objectModifiers[meshId] ?: return
    val idx = current.indexOfFirst { it.uid == uid }
    if (idx < 0) return
    val change = { items: List<ObjectModifierItem> -> items.map { if (it.uid == uid) transform(it) else it } }
    val updated = transform(current[idx])
    val open = (editTool as? ModifierEdit)?.takeIf { it.meshId == meshId && it.uid == uid }
    val scope = if (open != null) EditScope.liveMesh(meshId, open) else EditScope.mesh(meshId, merge = uid)
    editModifiers(scope, updated.kind.localizedLabel(), change = change) {
        setModifierSlot(meshId, idx, updated.kind.code, updated.enabled, updated.toKernelParams())
    }
}

internal fun SceneEditorDocument.toggleObjectModifier(meshId: Long, uid: Long) {
    val idx = objectModifiers[meshId].orEmpty().indexOfFirst { it.uid == uid }
    if (idx < 0) return
    val enabled = !objectModifiers.getValue(meshId)[idx].enabled
    val label = if (enabled) Ditto3dStrings.modShow() else Ditto3dStrings.modHide()
    val change = { items: List<ObjectModifierItem> -> items.map { if (it.uid == uid) it.copy(enabled = enabled) else it } }
    editModifiers(EditScope.mesh(meshId), label, change) {
        setModifierEnabled(meshId, idx, enabled)
    }
}

/** Closes the settings of a modifier that goes. */
private fun SceneEditorDocument.endModifierEdit(uid: Long) {
    if ((editTool as? ModifierEdit)?.uid == uid) editTool = null
}

internal fun SceneEditorDocument.removeObjectModifier(meshId: Long, uid: Long) {
    val idx = objectModifiers[meshId].orEmpty().indexOfFirst { it.uid == uid }
    if (idx < 0) return
    endModifierEdit(uid)
    editModifiers(EditScope.mesh(meshId), Ditto3dStrings.modRemove(), change = { items ->
        items.filter { it.uid != uid }
    }) { removeModifier(meshId, idx) }
}

internal fun SceneEditorDocument.moveObjectModifierTo(meshId: Long, fromIndex: Int, toIndex: Int) {
    val current = objectModifiers[meshId].orEmpty()
    if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
    val moved = current.toMutableList().also { it.add(toIndex, it.removeAt(fromIndex)) }
    val label = if (toIndex < fromIndex) Ditto3dStrings.modMoveUp() else Ditto3dStrings.modMoveDown()
    editModifiers(EditScope.mesh(meshId), label, change = { items ->
        items.sortedBy { item -> moved.indexOfFirst { it.uid == item.uid } }
    }) {
        moveModifier(meshId, fromIndex, toIndex)
    }
}

internal fun SceneEditorDocument.applyObjectModifier(meshId: Long, mod: ObjectModifierItem) {
    val idx = objectModifiers[meshId].orEmpty().indexOfFirst { it.uid == mod.uid }
    if (idx < 0) return
    endModifierEdit(mod.uid)
    val change = { items: List<ObjectModifierItem> -> items.filter { it.uid != mod.uid } }
    if (mod.kind == ObjectModifierKind.VoxelRemesh) {
        projectLayers.doc.applyModifiersWithPaint(meshId, mod.kind.localizedLabel(), idx, change)
        return
    }
    editModifiers(EditScope.mesh(meshId), mod.kind.localizedLabel(), change = change) {
        applyModifierAt(meshId, idx)
        announce(mod.kind.localizedLabel())
    }
}

internal fun SceneEditorDocument.applyAllObjectModifiers(meshId: Long) {
    val all = objectModifiers[meshId].orEmpty()
    if (all.isEmpty()) return
    if (all.any { it.enabled && it.kind == ObjectModifierKind.VoxelRemesh }) {
        projectLayers.doc.applyModifiersWithPaint(meshId, Ditto3dStrings.modApplyAll(), index = null, change = { emptyList() })
        return
    }
    editModifiers(EditScope.mesh(meshId), Ditto3dStrings.modApplyAll(), change = { emptyList() }) {
        applyAllModifiers(meshId)
        announce(Ditto3dStrings.modApplyAll())
    }
}

private const val MOD_CODE_SUBSURF = 0
private const val MOD_CODE_MIRROR = 1
private const val MOD_CODE_SOLIDIFY = 2
private const val MOD_CODE_BEVEL = 3
private const val MOD_CODE_ARRAY = 4
private const val MOD_CODE_DISPLACE = 5
private const val MOD_CODE_SMOOTH = 6
private const val MOD_CODE_DECIMATE = 7
private const val MOD_CODE_VOXEL_REMESH = 8
private const val MOD_CODE_SMOOTH_ANGLE = 10
private const val MOD_CODE_WEIGHTED_NORMAL = 11
private const val MOD_CODE_SIMPLE_DEFORM = 13
private const val MOD_CODE_WELD = 17
private const val MOD_CODE_TRIANGULATE = 18
private const val MOD_CODE_EDGE_SPLIT = 19
private const val MOD_CODE_SCREW = 20
private const val MOD_CODE_SHRINKWRAP = 21

internal const val DEFAULT_MOD_THICKNESS = 0.04f
internal const val DEFAULT_WELD_THRESHOLD = 0.005f
internal const val DEFAULT_BEVEL_WIDTH = 0.06f
internal const val DEFAULT_BEVEL_SEGMENTS = 2
internal const val DEFAULT_BEVEL_PROFILE = 0.5f
internal const val DEFAULT_ANGLE_DEG = 30f
internal const val DEFAULT_ARRAY_COUNT = 3
internal const val DEFAULT_ARRAY_OFFSET_X = 2.2f
internal const val FULL_CIRCLE_DEG = 360f
internal const val DEFAULT_DISPLACE_STRENGTH = 0.1f
internal const val DEFAULT_MOD_SMOOTH = 0.5f
internal const val DEFAULT_MOD_ITERS = 3
internal const val DEFAULT_MOD_DECIMATE = 0.5f
internal const val DEFAULT_MOD_VOXEL = 0.08f
internal const val DEFAULT_VOXEL_SMOOTH = 2
internal const val DEFAULT_DEFORM_FACTOR = 0.75f
internal const val DEFAULT_TRIANGULATE_METHOD = 2
internal const val DEFAULT_SCREW_STEPS = 16
internal const val DEFAULT_SHRINKWRAP_OFFSET = 0.002f
