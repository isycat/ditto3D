package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.addFaceGroupMask
import com.isycat.ditto3d.kernel.assignFaceGroupFromSelection
import com.isycat.ditto3d.kernel.faceSetFromMasked
import com.isycat.ditto3d.kernel.faceSetInitLoose
import com.isycat.ditto3d.kernel.listFaceGroups
import com.isycat.ditto3d.kernel.maskByFaceSet
import com.isycat.ditto3d.kernel.selectFaceGroup
import com.isycat.ditto3d.kernel.setActiveFaceGroup
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.FieldRow
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Metrics
import toolkit.ui.TextInput

private const val DEFAULT_MASK_FEATHER_PX = 1.5f
private const val COLOR_HASH_MULT = 2654435761L
private const val COLOR_BYTE_MASK = 0xFF
private const val COLOR_SHIFT_G = 8
private const val COLOR_SHIFT_B = 16
private const val COLOR_BASE = 0.28f
private const val COLOR_SPAN = 0.65f
private const val COLOR_DIV = 255f
private val DEFAULT_FACE_GROUP_COLOR = Color(0xFF8A889B)

internal fun faceGroupColor(groupId: Int): Color {
    if (groupId == 0) return DEFAULT_FACE_GROUP_COLOR
    val h = (groupId.toLong() * COLOR_HASH_MULT) and 0xFFFFFFFFL
    val r = COLOR_BASE + ((h and COLOR_BYTE_MASK.toLong()).toFloat() / COLOR_DIV) * COLOR_SPAN
    val g = COLOR_BASE + (((h ushr COLOR_SHIFT_G) and COLOR_BYTE_MASK.toLong()).toFloat() / COLOR_DIV) * COLOR_SPAN
    val b = COLOR_BASE + (((h ushr COLOR_SHIFT_B) and COLOR_BYTE_MASK.toLong()).toFloat() / COLOR_DIV) * COLOR_SPAN
    return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
}

internal object Ditto3dFaceGroupActions {
    fun refresh(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: run {
            doc.faceGroups = emptyList()
            return
        }
        doc.context.scope.launch {
            val groups = doc.actor.runOnKernel { scene -> scene.listFaceGroups(meshId) }
            if (doc.state.activeObjectId == meshId) doc.faceGroups = groups
        }
    }

    fun assignFromSelection(doc: Ditto3dDocument, targetGroupId: Int = 0) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val (gid, count, groups) = doc.actor.runOnKernel { scene ->
                val (assignedId, cnt) = scene.assignFaceGroupFromSelection(meshId, targetGroupId)
                Triple(assignedId, cnt, scene.listFaceGroups(meshId))
            }
            doc.faceGroups = groups
            if (count > 0) doc.announce("Face Group #$gid ($count faces)")
            doc.requestRender()
        }
    }

    fun assignFromMask(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val nextId = (doc.faceGroups.maxOfOrNull { it.groupId } ?: 0) + 1
        doc.context.scope.launch {
            val (count, groups) = doc.actor.runOnKernel { scene ->
                val cnt = scene.sculpt.faceSetFromMasked(meshId, newId = nextId)
                cnt to scene.listFaceGroups(meshId)
            }
            doc.faceGroups = groups
            if (count > 0) doc.announce("Face Group #$nextId ($count faces)")
            doc.requestRender()
        }
    }

    fun initAutoGroups(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val groups = doc.actor.runOnKernel { scene ->
                scene.sculpt.faceSetInitLoose(meshId)
                scene.listFaceGroups(meshId)
            }
            doc.faceGroups = groups
            doc.announce("Face Groups (${groups.size})")
            doc.requestRender()
        }
    }

    fun selectInEdit(doc: Ditto3dDocument, groupId: Int, additive: Boolean = false) {
        val meshId = doc.state.activeObjectId ?: return
        doc.view.setEditContext(EditContext.Face)
        doc.context.scope.launch {
            val count = doc.actor.runOnKernel { scene ->
                scene.setMode(meshId, MeshMode.Edit)
                scene.selectFaceGroup(meshId, groupId, additive)
            }
            doc.announce("Selected Group #$groupId ($count faces)")
            doc.requestRender()
        }
    }

    fun togglePaintIsolation(doc: Ditto3dDocument, groupId: Int) {
        val next = if (doc.state.paintBrush.activeFaceGroupId == groupId) null else groupId
        doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(activeFaceGroupId = next))
        doc.paint.mutateActiveStack("") { stack -> stack.setActiveFaceGroup(next) }
        doc.announce(if (next != null) "Painting isolated to Group #$next" else "Painting all Face Groups")
    }

    fun maskLayerToGroup(doc: Ditto3dDocument, groupId: Int, featherPx: Float) {
        val layerId = doc.activePaintLayerId ?: return
        val meshId = doc.state.activeObjectId ?: return
        doc.paint.mutateActiveStack("Mask Group #$groupId") { stack ->
            stack.bakeMeshMaps(meshId)
            stack.addFaceGroupMask(layerId, groupId, featherPx)
        }
    }

    fun maskSculptByGroup(doc: Ditto3dDocument, groupId: Int) {
        val meshId = doc.state.activeObjectId ?: return
        doc.actions.runExtendedSculptOp("Mask Group #$groupId") { scene, id ->
            if (id == meshId) scene.sculpt.maskByFaceSet(id, groupId, 1f)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FaceGroupsSection(doc: Ditto3dDocument, mode: ModelToolMode) {
    val meshId = doc.state.activeObjectId ?: return
    val groups = doc.faceGroups
    val isolatedId = doc.state.paintBrush.activeFaceGroupId
    var featherPx by remember { mutableFloatStateOf(DEFAULT_MASK_FEATHER_PX) }

    InspectorSection(title = "Face Groups", icon = Icons.Layers, defaultCollapsed = true) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (mode == ModelToolMode.MeshEdit) {
                Button("+ Selection") { Ditto3dFaceGroupActions.assignFromSelection(doc) }
            } else if (mode == ModelToolMode.Sculpt) {
                Button("+ Mask") { Ditto3dFaceGroupActions.assignFromMask(doc) }
            }
            Button("Loose Islands") { Ditto3dFaceGroupActions.initAutoGroups(doc) }
            if (mode == ModelToolMode.Paint && isolatedId != null) {
                Button("All Groups") { Ditto3dFaceGroupActions.togglePaintIsolation(doc, isolatedId) }
            }
        }
        if (mode == ModelToolMode.Paint) {
            FieldRow("Mask Feather") {
                DpiMatchedSlider(featherPx, 0.0..12.0, { featherPx = it }, Modifier.weight(1f), decimals = 1, suffix = " px")
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (g in groups) {
                FaceGroupRow(
                    doc = doc,
                    meshId = meshId,
                    info = g,
                    mode = mode,
                    isolated = mode == ModelToolMode.Paint && isolatedId == g.groupId,
                    featherPx = featherPx,
                )
            }
        }
    }
}

@Composable
private fun FaceGroupRow(
    doc: Ditto3dDocument,
    meshId: Long,
    info: FaceGroupInfo,
    mode: ModelToolMode,
    isolated: Boolean,
    featherPx: Float,
) {
    val colors = LocalColors.current
    val nameKey = meshId to info.groupId
    val displayName = doc.faceGroupNames[nameKey] ?: if (info.groupId == 0) "Default" else "Group ${info.groupId}"
    val bg = if (isolated) colors.selection else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(Metrics.rowHeight)
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .clickable {
                when (mode) {
                    ModelToolMode.MeshEdit -> Ditto3dFaceGroupActions.selectInEdit(doc, info.groupId)
                    ModelToolMode.Paint -> Ditto3dFaceGroupActions.togglePaintIsolation(doc, info.groupId)
                    ModelToolMode.Sculpt -> Ditto3dFaceGroupActions.maskSculptByGroup(doc, info.groupId)
                }
            }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(11.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(faceGroupColor(info.groupId))
                .border(1.dp, colors.borderStrong, RoundedCornerShape(3.dp)),
        )
        TextInput(
            value = displayName,
            onCommit = { next ->
                val trimmed = next.trim()
                if (trimmed.isNotEmpty()) doc.faceGroupNames[nameKey] = trimmed
            },
            modifier = Modifier.weight(1f),
        )
        Label("${info.faceCount}f", style = LocalType.current.small, color = colors.textMuted)
        if (mode == ModelToolMode.Paint) {
            Button("Mask") { Ditto3dFaceGroupActions.maskLayerToGroup(doc, info.groupId, featherPx) }
        }
    }
}
