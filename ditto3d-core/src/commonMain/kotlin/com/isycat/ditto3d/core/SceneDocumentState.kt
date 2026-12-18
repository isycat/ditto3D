package com.isycat.ditto3d.core

/**
 * Immutable scene state indexed by object ID so single-object reads and updates stay O(1)
 * regardless of total document size.
 */
data class SceneDocumentState(
    val objectsById: Map<Long, SceneObjectInfo> = emptyMap(),
    val order: List<Long> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val activeObjectId: Long? = null,
    val isolatedIds: Set<Long> = emptySet(),
    val macroMode: MacroMode = MacroMode.Model,
    val toolMode: ModelToolMode = ModelToolMode.MeshEdit,
    val activeMaterialName: String = "Studio Clay",
    val editContext: EditContext = EditContext.Scene,
    val gizmoMode: GizmoMode = GizmoMode.Select,
    val selectTool: SelectToolKind = SelectToolKind.Box,
    val sceneSymmetry: SymmetrySettings = SymmetrySettings(),
    val proportionalEdit: ProportionalEditState = ProportionalEditState(),
    val snapSettings: SnapSettings = SnapSettings(),
    val activeTool: ActiveToolState = ActiveToolState(),
    val camera: OrbitCamera = OrbitCamera(),
    val viewportPrefs: ViewportPreferencesState = ViewportPreferencesState(),
    val brushPrefs: BrushPreferencesState = BrushPreferencesState(),
    val paintBrush: PaintBrushState = PaintBrushState(),
    val projectSettings: ProjectSettingsState = ProjectSettingsState(),
    val uvPrefs: UvPreferencesState = UvPreferencesState(),
    val interchangePrefs: InterchangePreferencesState = InterchangePreferencesState(),
    val selectionGroups: SelectionGroupsState = SelectionGroupsState(),
    val selectionHistory: SelectionHistory = SelectionHistory(),
    val stats: SceneStats = SceneStats(0, 0, 0, 0),
    val revision: Long = 0L,
) {
    fun objectById(id: Long): SceneObjectInfo? = objectsById[id]

    fun activeObject(): SceneObjectInfo? = activeObjectId?.let(objectsById::get)

    fun withAddedObject(info: SceneObjectInfo, select: Boolean = true): SceneDocumentState {
        val nextObjects = objectsById + (info.id to info)
        val nextOrder = if (info.id in objectsById) order else order + info.id
        val delta = statsDelta(objectsById[info.id], info)
        val nextSelected = if (select) setOf(info.id) else selectedIds
        return copy(
            objectsById = nextObjects,
            order = nextOrder,
            selectedIds = nextSelected,
            activeObjectId = if (select) info.id else activeObjectId,
            selectionHistory = if (select) selectionHistory.record(nextSelected) else selectionHistory,
            stats = stats.applyDelta(delta),
            revision = revision + 1L,
        )
    }

    fun withUpdatedObject(id: Long, transform: (SceneObjectInfo) -> SceneObjectInfo): SceneDocumentState {
        val existing = objectsById[id] ?: return this
        val updated = transform(existing)
        if (updated == existing) return this
        val delta = statsDelta(existing, updated)
        return copy(
            objectsById = objectsById + (id to updated),
            stats = stats.applyDelta(delta),
            revision = revision + 1L,
        )
    }

    fun withRemovedObject(id: Long): SceneDocumentState {
        val existing = objectsById[id] ?: return this
        val nextObjects = objectsById - id
        val nextOrder = order.filterNot { it == id }
        val nextSelected = selectedIds - id
        val nextActive = if (activeObjectId == id) nextSelected.firstOrNull() else activeObjectId
        val delta = statsDelta(existing, null)
        return copy(
            objectsById = nextObjects,
            order = nextOrder,
            selectedIds = nextSelected,
            activeObjectId = nextActive,
            selectionHistory = selectionHistory.record(nextSelected),
            stats = stats.applyDelta(delta),
            revision = revision + 1L,
        )
    }

    fun withSelection(ids: Set<Long>, activeId: Long? = ids.firstOrNull()): SceneDocumentState {
        val valid = ids.filter { it in objectsById }.toSet()
        val resolvedActive = activeId?.takeIf { it in valid } ?: valid.firstOrNull()
        return copy(
            selectedIds = valid,
            activeObjectId = resolvedActive,
            selectionHistory = selectionHistory.record(valid),
        )
    }

    fun withSelectionBack(): SceneDocumentState {
        val prev = selectionHistory.back()
        return copy(
            selectedIds = prev.current,
            activeObjectId = prev.current.firstOrNull(),
            selectionHistory = prev,
        )
    }

    fun withSelectionForward(): SceneDocumentState {
        val next = selectionHistory.forward()
        return copy(
            selectedIds = next.current,
            activeObjectId = next.current.firstOrNull(),
            selectionHistory = next,
        )
    }

    private data class StatsDelta(val objects: Int, val verts: Int, val tris: Int, val edges: Int)

    private fun statsDelta(before: SceneObjectInfo?, after: SceneObjectInfo?): StatsDelta = StatsDelta(
        objects = (if (after != null) 1 else 0) - (if (before != null) 1 else 0),
        verts = (after?.vertexCount ?: 0) - (before?.vertexCount ?: 0),
        tris = (after?.triangleCount ?: 0) - (before?.triangleCount ?: 0),
        edges = (after?.edgeCount ?: 0) - (before?.edgeCount ?: 0),
    )

    private fun SceneStats.applyDelta(d: StatsDelta): SceneStats = SceneStats(
        objectCount = objectCount + d.objects,
        totalVertices = totalVertices + d.verts,
        totalTriangles = totalTriangles + d.tris,
        totalEdges = totalEdges + d.edges,
    )
}
