package com.isycat.ditto3d.editor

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

internal fun ObjectModifierKind.localizedLabel(): String = when (this) {
    ObjectModifierKind.Subdivision -> Ditto3dStrings.modKindSubdivision()
    ObjectModifierKind.Mirror -> Ditto3dStrings.modKindMirror()
    ObjectModifierKind.Solidify -> Ditto3dStrings.modKindSolidify()
    ObjectModifierKind.Bevel -> Ditto3dStrings.modKindBevel()
    ObjectModifierKind.Array -> Ditto3dStrings.modKindArray()
    ObjectModifierKind.Displace -> Ditto3dStrings.modKindDisplace()
    ObjectModifierKind.Smooth -> Ditto3dStrings.modKindSmooth()
    ObjectModifierKind.Decimate -> Ditto3dStrings.modKindDecimate()
    ObjectModifierKind.VoxelRemesh -> Ditto3dStrings.modKindVoxelRemesh()
    ObjectModifierKind.SmoothByAngle -> Ditto3dStrings.modKindSmoothAngle()
    ObjectModifierKind.WeightedNormal -> Ditto3dStrings.modKindWeightedNormal()
    ObjectModifierKind.SimpleDeform -> Ditto3dStrings.modKindSimpleDeform()
    ObjectModifierKind.Weld -> Ditto3dStrings.modKindWeld()
    ObjectModifierKind.Triangulate -> Ditto3dStrings.modKindTriangulate()
    ObjectModifierKind.EdgeSplit -> Ditto3dStrings.modKindEdgeSplit()
    ObjectModifierKind.Screw -> Ditto3dStrings.modKindScrew()
    ObjectModifierKind.Shrinkwrap -> Ditto3dStrings.modKindShrinkwrap()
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
    val defaultAxis = when (kind) {
        ObjectModifierKind.Array, ObjectModifierKind.SimpleDeform, ObjectModifierKind.Screw -> 1
        else -> 0
    }
    val resolvedTarget = if (kind == ObjectModifierKind.Shrinkwrap) {
        targetMeshId.takeIf { it != 0L && it != meshId }
            ?: state.order.mapNotNull { state.objectsById[it] }.firstOrNull { it.isMesh && it.id != meshId }?.id
            ?: 0L
    } else {
        0L
    }
    val item = ObjectModifierItem(
        uid = nextModifierUid++,
        kind = kind,
        axis = defaultAxis,
        shrinkwrapTargetId = resolvedTarget,
    )
    val current = objectModifiers[meshId].orEmpty()
    objectModifiers[meshId] = current + item
    context.scope.launch {
        primitives.setModifierSlot(meshId, -1, item.kind.code, item.enabled, item.toKernelParams())
        refreshGeometryAfterEdit(meshId)
    }
}

internal fun SceneEditorDocument.updateObjectModifier(
    meshId: Long,
    uid: Long,
    syncKernel: Boolean = true,
    transform: (ObjectModifierItem) -> ObjectModifierItem,
) {
    val current = objectModifiers[meshId] ?: return
    val idx = current.indexOfFirst { it.uid == uid }
    if (idx < 0) return
    val updated = transform(current[idx])
    objectModifiers[meshId] = current.toMutableList().also { it[idx] = updated }
    if (!syncKernel) return
    context.scope.launch {
        primitives.setModifierSlot(meshId, idx, updated.kind.code, updated.enabled, updated.toKernelParams())
        refreshGeometryAfterEdit(meshId)
    }
}

internal fun SceneEditorDocument.toggleObjectModifier(meshId: Long, uid: Long) {
    val current = objectModifiers[meshId] ?: return
    val idx = current.indexOfFirst { it.uid == uid }
    if (idx < 0) return
    val nextEnabled = !current[idx].enabled
    objectModifiers[meshId] = current.toMutableList().also { it[idx] = current[idx].copy(enabled = nextEnabled) }
    context.scope.launch {
        primitives.setModifierEnabled(meshId, idx, nextEnabled)
        refreshGeometryAfterEdit(meshId)
    }
}

internal fun SceneEditorDocument.removeObjectModifier(meshId: Long, uid: Long) {
    val current = objectModifiers[meshId] ?: return
    val idx = current.indexOfFirst { it.uid == uid }
    if (idx < 0) return
    objectModifiers[meshId] = current.toMutableList().also { it.removeAt(idx) }
    context.scope.launch {
        primitives.removeModifier(meshId, idx)
        refreshGeometryAfterEdit(meshId)
    }
}

internal fun SceneEditorDocument.moveObjectModifierTo(meshId: Long, fromIndex: Int, toIndex: Int) {
    val current = objectModifiers[meshId]?.toMutableList() ?: return
    if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
    val moved = current.removeAt(fromIndex)
    current.add(toIndex, moved)
    objectModifiers[meshId] = current
    context.scope.launch {
        primitives.moveModifier(meshId, fromIndex, toIndex)
        refreshGeometryAfterEdit(meshId)
    }
}

internal fun SceneEditorDocument.moveObjectModifier(meshId: Long, uid: Long, delta: Int) {
    val current = objectModifiers[meshId] ?: return
    val idx = current.indexOfFirst { it.uid == uid }
    if (idx >= 0) moveObjectModifierTo(meshId, idx, idx + delta)
}

internal fun SceneEditorDocument.applyObjectModifier(meshId: Long, mod: ObjectModifierItem) {
    val current = objectModifiers[meshId] ?: return
    val idx = current.indexOfFirst { it.uid == mod.uid }
    if (idx < 0) return
    objectModifiers[meshId] = current.toMutableList().also { it.removeAt(idx) }
    editGeometry(meshId, mod.kind.localizedLabel()) {
        applyModifierAt(meshId, idx)
    }
}

internal fun SceneEditorDocument.applyAllObjectModifiers(meshId: Long) {
    if (objectModifiers[meshId].isNullOrEmpty()) return
    objectModifiers[meshId] = emptyList()
    editGeometry(meshId, Ditto3dStrings.modApplyAll()) {
        applyAllModifiers(meshId)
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
