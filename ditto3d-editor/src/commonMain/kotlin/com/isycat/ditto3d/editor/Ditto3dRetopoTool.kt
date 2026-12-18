package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.RetopoRelaxParams
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private const val DEFAULT_RETOPO_OFFSET = 0.002f
private const val DEFAULT_RETOPO_WELD = 0.06f
private const val DEFAULT_RETOPO_RELAX = 0.45f
private const val MAX_RETOPO_OFFSET = 0.05f
private const val MIN_RETOPO_WELD = 0.005f
private const val MAX_RETOPO_WELD = 0.25f
private const val RETOPO_RELAX_ITERS = 3
private const val QUAD_POINT_COUNT = 4

internal data class RetopoSessionState(
    val active: Boolean = false,
    val targetMeshId: Long = 0L,
    val offset: Float = DEFAULT_RETOPO_OFFSET,
    val weldRadius: Float = DEFAULT_RETOPO_WELD,
    val relaxStrength: Float = DEFAULT_RETOPO_RELAX,
    val pendingPoints: List<Vec3> = emptyList(),
)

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

    fun startNewRetopoMesh(doc: Ditto3dDocument, targetId: Long) {
        val targetName = doc.state.objectsById[targetId]?.name ?: "Mesh"
        doc.context.scope.launch {
            val newId = doc.primitives.retopo.createEmptyMesh()
            if (newId <= 0L) return@launch
            val info = doc.primitives.objectInfo(newId, "$targetName Retopo")
            doc.state = doc.state.withAddedObject(info, select = true)
            doc.setSceneToolMode(ModelToolMode.MeshEdit)
            doc.retopoSession = doc.retopoSession.copy(
                active = true,
                targetMeshId = targetId,
                pendingPoints = emptyList(),
            )
            if (targetId > 0L) {
                doc.addObjectModifier(newId, ObjectModifierKind.Shrinkwrap, targetMeshId = targetId)
            }
            doc.requestRender()
        }
    }

    fun handleViewportClick(doc: Ditto3dDocument, normX: Float, normY: Float, shift: Boolean) {
        val activeId = doc.state.activeObjectId ?: return
        val targetId = resolveTargetId(doc, activeId)
        if (targetId <= 0L) return
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        doc.context.scope.launch {
            val hit = doc.raycaster.raycastScene(query) ?: return@launch
            val rawPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
            val session = doc.retopoSession
            val snapped = doc.primitives.retopo.snapPoint(targetId, rawPos, session.offset)?.position ?: rawPos
            val activeInfo = doc.state.objectsById[activeId]
            if (shift && (activeInfo?.triangleCount ?: 0) > 0) {
                doc.primitives.retopo.extrudeEdge(activeId, targetId, snapped, session.weldRadius, session.offset)
                doc.retopoSession = session.copy(targetMeshId = targetId, pendingPoints = emptyList())
                doc.refreshGeometryAfterEdit(activeId, Ditto3dStrings.retopoExtrudedQuad())
            } else {
                val next = session.pendingPoints + snapped
                if (next.size >= QUAD_POINT_COUNT) {
                    doc.primitives.retopo.addQuad(activeId, targetId, next, session.weldRadius, session.offset)
                    doc.retopoSession = session.copy(targetMeshId = targetId, pendingPoints = emptyList())
                    doc.refreshGeometryAfterEdit(activeId, Ditto3dStrings.retopoAddedQuad())
                } else {
                    doc.retopoSession = session.copy(targetMeshId = targetId, pendingPoints = next)
                    doc.announce(Ditto3dStrings.retopoPlacedPoint(count = next.size))
                }
            }
        }
    }

    fun snapOrRelax(doc: Ditto3dDocument, meshId: Long, relax: Boolean) {
        val targetId = resolveTargetId(doc, meshId)
        if (targetId <= 0L) return
        val session = doc.retopoSession
        val selectedOnly = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        doc.context.scope.launch {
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

@Composable
internal fun ObjectRetopoSection(doc: Ditto3dDocument, meshId: Long) {
    val session = doc.retopoSession
    val others = doc.state.order.mapNotNull { doc.state.objectsById[it] }.filter { it.isMesh && it.id != meshId }
    val targetId = Ditto3dRetopoTool.resolveTargetId(doc, meshId)
    val options = listOf(0L) + others.map { it.id }
    val names = others.associate { it.id to it.name }

    InspectorSection(title = Ditto3dStrings.retopoSection(), icon = Icons.Tools) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TippedFieldRow(Ditto3dStrings.retopoTargetLabel(), Ditto3dStrings.retopoTargetTip()) {
                DittoDropdown(
                    selected = targetId.takeIf { it in options } ?: 0L,
                    options = options,
                    label = { id -> if (id == 0L) Ditto3dStrings.modTargetNone() else (names[id] ?: "#$id") },
                    onSelect = { id -> doc.retopoSession = session.copy(targetMeshId = id, pendingPoints = emptyList()) },
                    modifier = Modifier.weight(1f),
                )
            }
            RetopoSliders(doc, session)
            RetopoActions(doc, meshId, targetId, session)
        }
    }
}

@Composable
private fun RetopoSliders(doc: Ditto3dDocument, session: RetopoSessionState) {
    TippedFieldRow(Ditto3dStrings.retopoOffsetLabel(), Ditto3dStrings.retopoOffsetTip()) {
        DittoSliderField(
            value = session.offset,
            range = 0f..MAX_RETOPO_OFFSET,
            onChange = { v -> doc.retopoSession = session.copy(offset = v) },
            decimals = 3,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.retopoWeldLabel(), Ditto3dStrings.retopoWeldTip()) {
        DittoSliderField(
            value = session.weldRadius,
            range = MIN_RETOPO_WELD..MAX_RETOPO_WELD,
            onChange = { v -> doc.retopoSession = session.copy(weldRadius = v) },
            decimals = 3,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RetopoActions(doc: Ditto3dDocument, meshId: Long, targetId: Long, session: RetopoSessionState) {
    val colors = LocalColors.current
    val type = LocalType.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            if (session.active) Ditto3dStrings.retopoDrawActive() else Ditto3dStrings.retopoDrawStart(),
            modifier = Modifier.weight(1f),
        ) {
            val nextActive = !session.active
            if (nextActive) doc.setSceneToolMode(ModelToolMode.MeshEdit)
            doc.retopoSession = session.copy(active = nextActive, targetMeshId = targetId, pendingPoints = emptyList())
        }
        Button(Ditto3dStrings.retopoNewMesh(), modifier = Modifier.weight(1f)) {
            Ditto3dRetopoTool.startNewRetopoMesh(doc, if (targetId > 0L) targetId else meshId)
        }
    }
    if (session.active) {
        Label(Ditto3dStrings.retopoDrawHint(), style = type.small, color = colors.textMuted)
        if (session.pendingPoints.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(
                    Ditto3dStrings.retopoPendingPoints(count = session.pendingPoints.size),
                    style = type.small,
                    color = colors.accent,
                    modifier = Modifier.weight(1f),
                )
                Button(Ditto3dStrings.retopoClearPoints()) {
                    doc.retopoSession = session.copy(pendingPoints = emptyList())
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.retopoSnap(), modifier = Modifier.weight(1f)) {
            Ditto3dRetopoTool.snapOrRelax(doc, meshId, relax = false)
        }
        Button(Ditto3dStrings.retopoRelax(), modifier = Modifier.weight(1f)) {
            Ditto3dRetopoTool.snapOrRelax(doc, meshId, relax = true)
        }
        Button(Ditto3dStrings.retopoAddShrinkwrap(), modifier = Modifier.weight(1f)) {
            doc.addObjectModifier(meshId, ObjectModifierKind.Shrinkwrap, targetMeshId = targetId)
        }
    }
}
