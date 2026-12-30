package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.LocalLabelColumn
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.RetopoRelaxParams
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.keepsPointer
import kotlinx.coroutines.launch

private const val DEFAULT_RETOPO_OFFSET = 0.002f
private const val DEFAULT_RETOPO_WELD = 0.06f
private const val DEFAULT_RETOPO_RELAX = 0.45f
private const val MAX_RETOPO_OFFSET = 0.05f
private const val MIN_RETOPO_WELD = 0.005f
private const val MAX_RETOPO_WELD = 0.25f
private const val RETOPO_RELAX_ITERS = 3
private const val QUAD_POINT_COUNT = 4
private val RETOPO_LABELS = 120.dp

internal data class RetopoSessionState(
    /** The mesh that clicks draw on, or 0 while they select as usual. */
    val meshId: Long = 0L,
    val targetMeshId: Long = 0L,
    val offset: Float = DEFAULT_RETOPO_OFFSET,
    val weldRadius: Float = DEFAULT_RETOPO_WELD,
    val relaxStrength: Float = DEFAULT_RETOPO_RELAX,
    val pendingPoints: List<Vec3> = emptyList(),
) {
    val isActive: Boolean get() = meshId != 0L

    fun ended() = copy(meshId = 0L, pendingPoints = emptyList())
}

internal object Ditto3dRetopoTool {
    fun resolveTargetId(doc: Ditto3dDocument, activeId: Long): Long {
        val current = doc.retopoSession.targetMeshId
        if (current != 0L && current != activeId && doc.state.objectsById[current]?.isMesh == true) {
            return current
        }
        return doc.state.order
            .mapNotNull { doc.state.objectsById[it] }
            .firstOrNull { it.isMesh && it.id != activeId }
            ?.id
            ?: 0L
    }

    /** Draws on the active mesh. */
    fun open(doc: Ditto3dDocument) {
        val mesh = doc.state.activeObject()?.takeIf { it.isMesh } ?: return
        doc.setSceneToolMode(ModelToolMode.MeshEdit)
        start(doc, mesh.id, resolveTargetId(doc, mesh.id))
    }

    /** Draws on a new mesh over the active one, or over the reference surface of the one that is drawn on. */
    fun openNew(doc: Ditto3dDocument) {
        val mesh = doc.state.activeObject()?.takeIf { it.isMesh } ?: return
        val reference = doc.retopoSession.takeIf { it.meshId == mesh.id }?.let { resolveTargetId(doc, mesh.id) } ?: 0L
        startNewRetopoMesh(doc, if (reference > 0L) reference else mesh.id)
    }

    fun startNewRetopoMesh(doc: Ditto3dDocument, targetId: Long) {
        val targetName = doc.state.objectsById[targetId]?.name ?: "Mesh"
        doc.history.edit(Ditto3dStrings.retopoSection(), EditScope()) {
            val newId = doc.primitives.retopo.createEmptyMesh()
            if (newId <= 0L) return@edit
            if (targetId > 0L) {
                val follows = doc.newObjectModifier(newId, ObjectModifierKind.Shrinkwrap, targetId)
                doc.history.modifiers.changeNow { it + (newId to listOf(follows)) }
                doc.primitives.appendModifier(newId, follows)
            }
            val info = doc.primitives.objectInfo(newId, "$targetName retopo")
            doc.state = doc.state.withAddedObject(info, select = true)
            doc.setSceneToolMode(ModelToolMode.MeshEdit)
            doc.retopoSession = doc.retopoSession.copy(
                meshId = newId,
                targetMeshId = targetId,
                pendingPoints = emptyList(),
            )
            doc.requestRender()
        }
    }

    fun handleViewportClick(doc: Ditto3dDocument, normX: Float, normY: Float, shift: Boolean) {
        val activeId = doc.retopoSession.meshId
        val targetId = resolveTargetId(doc, activeId)
        if (targetId <= 0L) return
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        doc.context.scope.launch {
            val hit = doc.raycaster.raycastScene(query) ?: return@launch
            val rawPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
            val snapped = doc.primitives.retopo.snapPoint(targetId, rawPos, doc.retopoSession.offset)?.position ?: rawPos
            val session = doc.retopoSession.takeIf { it.meshId == activeId } ?: return@launch
            val activeInfo = doc.state.objectsById[activeId]
            if (shift && (activeInfo?.triangleCount ?: 0) > 0) {
                doc.retopoSession = session.copy(targetMeshId = targetId, pendingPoints = emptyList())
                doc.editGeometry(activeId, Ditto3dStrings.retopoExtrudedQuad()) {
                    retopo.extrudeEdge(activeId, targetId, snapped, session.weldRadius, session.offset)
                }
            } else {
                val next = session.pendingPoints + snapped
                if (next.size >= QUAD_POINT_COUNT) {
                    doc.retopoSession = session.copy(targetMeshId = targetId, pendingPoints = emptyList())
                    doc.editGeometry(activeId, Ditto3dStrings.retopoAddedQuad()) {
                        retopo.addQuad(activeId, targetId, next, session.weldRadius, session.offset)
                    }
                } else {
                    doc.retopoSession = session.copy(targetMeshId = targetId, pendingPoints = next)
                    doc.announce(Ditto3dStrings.retopoPlacedPoint(count = next.size))
                }
            }
        }
    }

    /** Clicks draw on [meshId] from now on, in place of whatever tool was open. */
    fun start(doc: Ditto3dDocument, meshId: Long, targetId: Long) {
        doc.closeOpenTools()
        doc.retopoSession = doc.retopoSession.copy(meshId = meshId, targetMeshId = targetId, pendingPoints = emptyList())
    }

    fun end(doc: Ditto3dDocument) {
        doc.retopoSession = doc.retopoSession.ended()
    }

    fun snapOrRelax(doc: Ditto3dDocument, meshId: Long, relax: Boolean) {
        val targetId = resolveTargetId(doc, meshId)
        if (targetId <= 0L) return
        val session = doc.retopoSession
        val selectedOnly = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        doc.history.edit(if (relax) Ditto3dStrings.retopoRelax() else Ditto3dStrings.retopoSnap(), EditScope.mesh(meshId)) {
            val count = doc.primitives.retopo.snapAndRelax(
                meshId = meshId,
                targetId = targetId,
                params = RetopoRelaxParams(
                    offset = session.offset,
                    relaxStrength = if (relax) session.relaxStrength else 0f,
                    iterations = if (relax) RETOPO_RELAX_ITERS else 0,
                    selectedOnly = selectedOnly,
                ),
            )
            val msg = if (relax) Ditto3dStrings.retopoRelaxedVerts(count) else Ditto3dStrings.retopoSnappedVerts(count)
            doc.refreshGeometryAfterEdit(meshId, msg)
        }
    }
}

/** Quads are drawn over another mesh while this is open. Each is a step of its own, so Done is the only way out. */
@Composable
internal fun RetopologyPanel(doc: Ditto3dDocument, session: RetopoSessionState) = OneOffPanel(
    title = Ditto3dStrings.retopoSection(),
    onMain = { Ditto3dRetopoTool.end(doc) },
    onCancel = null,
    modifier = Modifier.keepsPointer(),
    main = Ditto.words.done,
    icon = Ditto3dActionIcons.retopology,
) {
    CompositionLocalProvider(LocalLabelColumn provides remember { LabelColumn(RETOPO_LABELS) }) { RetopologyRows(doc, session) }
}

@Composable
private fun RetopologyRows(doc: Ditto3dDocument, session: RetopoSessionState) {
    val meshId = session.meshId
    SelectRow(
        name = Ditto3dStrings.retopoTargetLabel(),
        options = listOf(Option(0L, Ditto3dStrings.modTargetNone())) + doc.otherMeshes(meshId),
        chosen = Ditto3dRetopoTool.resolveTargetId(doc, meshId),
        onChoose = { id -> doc.retopoSession = doc.retopoSession.copy(targetMeshId = id, pendingPoints = emptyList()) },
        tip = Ditto3dStrings.retopoTargetTip(),
    )
    RetopoLengths(doc, session)
    PlacedPointsRow(
        name = Ditto3dStrings.retopoPendingPoints(),
        count = "${session.pendingPoints.size} / $QUAD_POINT_COUNT",
        clear = Ditto3dStrings.retopoClearPoints(),
        onClear = { doc.retopoSession = doc.retopoSession.copy(pendingPoints = emptyList()) }.takeIf { session.pendingPoints.isNotEmpty() },
    )
    KeyHintLine(KeyHint(listOf("Shift"), Ditto3dStrings.retopoExtendHint()))
    ButtonsRow {
        Button(Ditto3dStrings.retopoSnap(), { Ditto3dRetopoTool.snapOrRelax(doc, meshId, relax = false) })
        Button(Ditto3dStrings.retopoRelax(), { Ditto3dRetopoTool.snapOrRelax(doc, meshId, relax = true) })
    }
}

@Composable
private fun RetopoLengths(doc: Ditto3dDocument, session: RetopoSessionState) {
    val reading = doc.sceneLength().fineReading
    NumberRow(
        name = Ditto3dStrings.retopoOffsetLabel(),
        value = session.offset,
        range = 0f..MAX_RETOPO_OFFSET,
        onSet = { v -> doc.retopoSession = doc.retopoSession.copy(offset = v) },
        reading = reading,
        tip = Ditto3dStrings.retopoOffsetTip(),
    )
    NumberRow(
        name = Ditto3dStrings.retopoWeldLabel(),
        value = session.weldRadius,
        range = MIN_RETOPO_WELD..MAX_RETOPO_WELD,
        onSet = { v -> doc.retopoSession = doc.retopoSession.copy(weldRadius = v) },
        reading = reading,
        tip = Ditto3dStrings.retopoWeldTip(),
    )
}
