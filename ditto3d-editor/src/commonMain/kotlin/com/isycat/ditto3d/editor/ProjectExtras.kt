package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ProjectPaint
import com.isycat.ditto3d.core.SavedGeoNode
import com.isycat.ditto3d.core.SavedGeoNodesGraph
import com.isycat.ditto3d.core.SavedModifierSlot
import com.isycat.ditto3d.core.SavedProjectSettings
import com.isycat.ditto3d.core.SceneObjectInfo

private const val PARAM_IDX_2 = 2
private const val PARAM_IDX_3 = 3
private const val PARAM_IDX_4 = 4
private const val PARAM_IDX_5 = 5
private const val PARAM_IDX_6 = 6
private const val PARAM_IDX_7 = 7
private const val BOOL_THRESHOLD = 0.5f

/** [meshes] are the meshes of the project in the order of their ordinals. */
internal fun ObjectModifierItem.toSavedSlot(meshes: List<Long>): SavedModifierSlot = SavedModifierSlot(
    kind = kind.code,
    enabled = enabled,
    collapsed = collapsed,
    params = toKernelParams().toList(),
    target = if (kind == ObjectModifierKind.Shrinkwrap) meshes.indexOf(shrinkwrapTargetId).takeIf { it >= 0 } else null,
)

/** Projects from before December 2026 ([old]) have the id that the target had, and ids counted the meshes from 1. */
internal fun SavedModifierSlot.toModifierItem(uid: Long, meshes: List<Long>, old: Boolean = false): ObjectModifierItem? {
    val modKind = ObjectModifierKind.entries.firstOrNull { it.code == kind } ?: return null
    val item = applySavedParams(ObjectModifierItem(uid = uid, kind = modKind, enabled = enabled, collapsed = collapsed), params)
    if (modKind != ObjectModifierKind.Shrinkwrap) return item
    val ordinal = if (old) item.shrinkwrapTargetId.toInt() - 1 else target ?: -1
    return item.copy(shrinkwrapTargetId = meshes.getOrNull(ordinal) ?: 0L)
}

private fun applySavedParams(base: ObjectModifierItem, p: List<Float>): ObjectModifierItem {
    fun f(index: Int, fallback: Float): Float = p.getOrElse(index) { fallback }
    fun i(index: Int, fallback: Int): Int = p.getOrNull(index)?.toInt() ?: fallback
    fun b(index: Int, fallback: Boolean): Boolean = p.getOrNull(index)?.let { it >= BOOL_THRESHOLD } ?: fallback
    return when (base.kind) {
        ObjectModifierKind.Subdivision -> base.copy(subdivLevels = i(0, base.subdivLevels))
        ObjectModifierKind.Mirror -> base.copy(
            axis = i(0, base.axis),
            mirrorBisect = b(1, base.mirrorBisect),
            weldThreshold = f(PARAM_IDX_2, base.weldThreshold),
        )
        ObjectModifierKind.Solidify -> base.copy(thickness = f(0, base.thickness), offset = f(1, base.offset))
        ObjectModifierKind.Bevel -> base.copy(
            bevelWidth = f(0, base.bevelWidth),
            bevelSegments = i(1, base.bevelSegments),
            bevelProfile = f(PARAM_IDX_2, base.bevelProfile),
            bevelClampOverlap = b(PARAM_IDX_3, base.bevelClampOverlap),
            angleDegrees = f(PARAM_IDX_4, base.angleDegrees),
        )
        ObjectModifierKind.Array -> applyArrayParams(base, p)
        ObjectModifierKind.Displace -> base.copy(displaceStrength = f(0, base.displaceStrength))
        ObjectModifierKind.Smooth -> base.copy(
            smoothFactor = f(0, base.smoothFactor),
            smoothIterations = i(1, base.smoothIterations),
        )
        ObjectModifierKind.Decimate -> base.copy(
            decimateRatio = f(0, base.decimateRatio),
            preserveBoundaries = b(1, base.preserveBoundaries),
        )
        ObjectModifierKind.VoxelRemesh -> base.copy(
            voxelSize = f(0, base.voxelSize),
            voxelSmoothIters = i(1, base.voxelSmoothIters),
        )
        ObjectModifierKind.SmoothByAngle, ObjectModifierKind.EdgeSplit -> base.copy(angleDegrees = f(0, base.angleDegrees))
        ObjectModifierKind.WeightedNormal -> base.copy(keepSharp = b(0, base.keepSharp))
        ObjectModifierKind.SimpleDeform -> base.copy(
            deformMode = i(0, base.deformMode),
            deformFactor = f(1, base.deformFactor),
            axis = i(PARAM_IDX_2, base.axis),
        )
        ObjectModifierKind.Weld -> base.copy(weldThreshold = f(0, base.weldThreshold))
        ObjectModifierKind.Triangulate -> base.copy(triangulateMethod = i(0, base.triangulateMethod))
        ObjectModifierKind.Screw -> base.copy(
            arrayAngleDeg = f(0, base.arrayAngleDeg),
            screwOffset = f(1, base.screwOffset),
            screwSteps = i(PARAM_IDX_2, base.screwSteps),
            axis = i(PARAM_IDX_3, base.axis),
        )
        ObjectModifierKind.Shrinkwrap -> base.copy(
            shrinkwrapTargetId = i(0, base.shrinkwrapTargetId.toInt()).toLong(),
            shrinkwrapOffset = f(1, base.shrinkwrapOffset),
            shrinkwrapMode = i(PARAM_IDX_2, base.shrinkwrapMode),
        )
    }
}

private fun applyArrayParams(base: ObjectModifierItem, p: List<Float>): ObjectModifierItem = base.copy(
    arrayCount = p.getOrNull(0)?.toInt() ?: base.arrayCount,
    arrayOffsetX = p.getOrElse(1) { base.arrayOffsetX },
    arrayOffsetY = p.getOrElse(PARAM_IDX_2) { base.arrayOffsetY },
    arrayOffsetZ = p.getOrElse(PARAM_IDX_3) { base.arrayOffsetZ },
    arrayCircular = p.getOrNull(PARAM_IDX_4)?.let { it >= BOOL_THRESHOLD } ?: base.arrayCircular,
    axis = p.getOrNull(PARAM_IDX_5)?.toInt() ?: base.axis,
    arrayAngleDeg = p.getOrElse(PARAM_IDX_6) { base.arrayAngleDeg },
    arrayRandomize = p.getOrElse(PARAM_IDX_7) { base.arrayRandomize },
)

internal fun GeoNodesGraphState.toSavedGraph(meshIds: List<Long>): SavedGeoNodesGraph = SavedGeoNodesGraph(
    nodes = nodes.map { node ->
        val savedParams = if (node.kind == GeoNodeKind.SceneObject) {
            val meshId = decodeSceneMeshIdParams(node.params)
            val ord = meshIds.indexOf(meshId)
            if (ord >= 0) padGeoParams(ord.toFloat()) else padGeoParams(-1f)
        } else {
            node.params.toList()
        }
        SavedGeoNode(
            id = node.id,
            kind = node.kind.code,
            x = node.x,
            y = node.y,
            in0 = node.in0,
            in1 = node.in1,
            params = savedParams,
        )
    },
    outputNodeId = outputNodeId,
    selectedNodeId = selectedNodeId,
    targetMeshOrdinal = targetMeshId.takeIf { it > 0L }?.let { id -> meshIds.indexOf(id).takeIf { it >= 0 } },
    nextNodeId = nextNodeId,
    outputX = outputX,
    outputY = outputY,
    autoEvaluate = autoEvaluate,
)

internal fun SavedGeoNodesGraph.toGraphState(meshIds: List<Long>): GeoNodesGraphState {
    val restoredNodes = nodes.mapNotNull { saved ->
        val kind = GeoNodeKind.entries.firstOrNull { it.code == saved.kind } ?: return@mapNotNull null
        val restoredParams = if (kind == GeoNodeKind.SceneObject) {
            val ord = saved.params.firstOrNull()?.toInt() ?: -1
            encodeSceneMeshIdParams(meshIds.getOrNull(ord) ?: 0L)
        } else {
            saved.params
        }
        GeoNodeItem(
            id = saved.id,
            kind = kind,
            x = saved.x,
            y = saved.y,
            in0 = saved.in0,
            in1 = saved.in1,
            params = restoredParams,
        )
    }
    val validIds = restoredNodes.mapTo(HashSet()) { it.id }
    val cleanNodes = restoredNodes.map { node ->
        node.copy(
            in0 = node.in0?.takeIf { it in validIds },
            in1 = node.in1?.takeIf { it in validIds },
        )
    }
    val maxId = cleanNodes.maxOfOrNull { it.id } ?: 0
    return GeoNodesGraphState(
        nodes = cleanNodes,
        outputNodeId = outputNodeId?.takeIf { it in validIds },
        selectedNodeId = selectedNodeId?.takeIf { it in validIds },
        targetMeshId = targetMeshOrdinal?.let { meshIds.getOrNull(it) } ?: 0L,
        nextNodeId = maxOf(nextNodeId, maxId + 1),
        outputX = outputX,
        outputY = outputY,
        autoEvaluate = autoEvaluate,
    )
}

private fun SceneEditorDocument.restoreSettings(saved: SavedProjectSettings) {
    state = state.copy(
        projectSettings = saved.project,
        uvPrefs = state.uvPrefs.copy(udimTiles = saved.udimTiles),
        paintBrush = state.paintBrush.copy(seamBlendPx = saved.seamBlendPx),
    )
}

private suspend fun SceneEditorDocument.restoreModifiers(index: ProjectPaint, ids: List<Long>): Map<Long, SceneObjectInfo> {
    val refreshed = HashMap<Long, SceneObjectInfo>()
    // What a mesh is wrapped onto has its own modifiers first.
    val shrinkwrap = ObjectModifierKind.Shrinkwrap.code
    for ((ordinal, slots) in index.modifiers.entries.sortedBy { (_, slots) -> slots.any { it.kind == shrinkwrap } }) {
        val meshId = ids.getOrNull(ordinal) ?: continue
        val items = slots.mapNotNull { slot -> slot.toModifierItem(nextModifierUid++, ids, old = index.objects.isEmpty()) }
        if (items.isEmpty()) continue
        objectModifiers[meshId] = items
        primitives.clearModifiers(meshId)
        for (item in items) {
            primitives.setModifierSlot(meshId, -1, item.kind.code, item.enabled, item.toKernelParams())
        }
        refreshed[meshId] = primitives.objectInfo(meshId, "")
    }
    return refreshed
}

/** Restores what the index has about the meshes [ids]. Returns the objects that look different with it. */
internal suspend fun SceneEditorDocument.restoreProjectExtras(index: ProjectPaint, ids: List<Long>): Map<Long, SceneObjectInfo> {
    // A project that is added to a scene leaves the settings of that scene.
    if (state.order.isEmpty()) restoreSettings(index.settings)
    val refreshed = restoreModifiers(index, ids)
    index.geoGraph?.takeUnless { usesGeoGraph() }?.let { saved ->
        geoGraphState = saved.toGraphState(ids)
        geoGraphDirty = true
    }
    for ((ordinal, data) in index.organic) ids.getOrNull(ordinal)?.let { organicObjectsById = organicObjectsById + (it to data) }
    for ((ordinal, names) in index.faceGroupNames) {
        val meshId = ids.getOrNull(ordinal) ?: continue
        for ((group, name) in names) faceGroupNames[meshId to group] = name
    }
    return refreshed
}
