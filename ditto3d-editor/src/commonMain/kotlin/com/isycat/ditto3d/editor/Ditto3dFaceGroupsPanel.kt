package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.InlineEdit
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.formatFixed
import kotlinx.coroutines.launch

private const val DEFAULT_MASK_FEATHER_PX = 1.5f
private const val COLOR_HASH_MULT = 2654435761L
private const val COLOR_BYTE_MASK = 0xFF
private const val COLOR_SHIFT_G = 8
private const val COLOR_SHIFT_B = 16
private const val COLOR_BASE = 0.28f
private const val COLOR_SPAN = 0.65f
private const val COLOR_DIV = 255f
private const val MAX_MASK_FEATHER_PX = 12.0
private val NAME_EDIT_WIDTH = 140.dp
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
    fun refresh(doc: Ditto3dDocument) = doc.refreshFaceGroups()

    fun assignFromSelection(doc: Ditto3dDocument, targetGroupId: Int = 0) {
        val meshId = doc.state.activeObjectId ?: return
        doc.history.edit(Ditto3dStrings.faceGroupsAdd(), EditScope.mesh(meshId)) {
            val (gid, count) = doc.primitives.meshTools.assignFaceGroup(meshId, targetGroupId)
            doc.faceGroups = doc.primitives.listFaceGroups(meshId)
            if (count > 0) doc.announce("Face group #$gid ($count faces)")
            doc.requestRender()
        }
    }

    fun assignFromMask(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val nextId = (doc.faceGroups.maxOfOrNull { it.groupId } ?: 0) + 1
        doc.history.edit(Ditto3dStrings.faceGroupsAdd(), EditScope.mesh(meshId)) {
            val count = doc.primitives.meshTools.faceSetFromMask(meshId, nextId)
            doc.faceGroups = doc.primitives.listFaceGroups(meshId)
            if (count > 0) doc.announce("Face group #$nextId ($count faces)")
            doc.requestRender()
        }
    }

    fun initAutoGroups(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        doc.history.edit(Ditto3dStrings.faceGroupsLooseIslands(), EditScope.mesh(meshId)) {
            doc.primitives.meshTools.initFaceSets(meshId)
            val groups = doc.primitives.listFaceGroups(meshId)
            doc.faceGroups = groups
            doc.announce("Face groups (${groups.size})")
            doc.requestRender()
        }
    }

    fun selectInEdit(doc: Ditto3dDocument, groupId: Int, additive: Boolean = false) {
        val domain = doc.state.activeFeatureDomain ?: return
        val meshId = doc.state.activeObjectId?.takeIf { it in doc.state.selectedIds && doc.state.objectById(it)?.isMesh == true }
            ?: doc.state.selectedMeshIds.firstOrNull()
            ?: return
        doc.context.scope.launch {
            if (doc.state.activeFeatureDomain != domain || meshId !in doc.state.selectedIds) return@launch
            doc.primitives.setMode(meshId, MeshMode.Edit)
            val count = doc.primitives.meshTools.selectFaceGroup(meshId, groupId, additive)
            if (domain != SelectionDomain.Face) {
                doc.primitives.convertSelection(meshId, SelectionDomain.Face, domain)
            }
            doc.enforceKernelSelectionInvariant()
            doc.announce("Selected group #$groupId ($count faces)")
            doc.requestRender()
        }
    }

    fun togglePaintIsolation(doc: Ditto3dDocument, groupId: Int) {
        val next = if (doc.state.paintBrush.activeFaceGroupId == groupId) null else groupId
        doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(activeFaceGroupId = next))
        doc.paint.setPaintFaceGroup(next)
        doc.announce(if (next != null) "Painting isolated to group #$next" else "Painting all face groups")
    }

    fun maskLayerToGroup(doc: Ditto3dDocument, groupId: Int, featherPx: Float) {
        val layerId = doc.activePaintLayerId ?: return
        doc.paint.maskPaintLayerToGroup(layerId, groupId, featherPx)
    }

    /** Makes [groupId] the group that the Face Set brush paints. With null, its next stroke makes a new one. */
    fun pickForBrush(doc: Ditto3dDocument, meshId: Long, groupId: Int?) {
        if (groupId == null) doc.pickedFaceGroups.remove(meshId) else doc.pickedFaceGroups[meshId] = groupId
    }

    fun maskSculptByGroup(doc: Ditto3dDocument, groupId: Int) {
        val meshId = doc.state.activeObjectId ?: return
        doc.editGeometry(meshId, "Mask group #$groupId") { meshTools.maskFaceGroup(meshId, groupId) }
    }
}

internal fun faceGroupsPanel(doc: Ditto3dDocument, mode: ModelToolMode): PanelSpec = workspacePanel(
    if (mode == ModelToolMode.Sculpt) PanelKey.SculptFaceGroups else PanelKey.FaceGroups,
    Ditto3dStrings.faceGroupsSection(),
    Ditto3dActionIcons.faceGroups.takeIf { mode != ModelToolMode.Paint },
    actions = { AddFromMenuButton(Ditto3dStrings.faceGroupsAdd()) { faceGroupsToAdd(doc, mode) } },
    menu = { if (mode == ModelToolMode.Paint) listOf(paintAllGroups(doc)) else emptyList() },
    empty = mode != ModelToolMode.Paint && doc.faceGroups.isEmpty(),
) { FaceGroupsPanelRows(doc, mode) }

private fun faceGroupsToAdd(doc: Ditto3dDocument, mode: ModelToolMode): List<MenuEntry> = listOfNotNull(
    MenuItem(Ditto3dStrings.faceGroupsAddSelection()) { Ditto3dFaceGroupActions.assignFromSelection(doc) }
        .takeIf { mode == ModelToolMode.MeshEdit },
    MenuItem(Ditto3dStrings.faceGroupsAddMask()) { Ditto3dFaceGroupActions.assignFromMask(doc) }
        .takeIf { mode == ModelToolMode.Sculpt },
    MenuItem(Ditto3dStrings.faceGroupsLooseIslands()) { Ditto3dFaceGroupActions.initAutoGroups(doc) },
)

/** Paints every group again after one was picked to be painted alone. */
private fun paintAllGroups(doc: Ditto3dDocument): MenuEntry {
    val alone = doc.state.paintBrush.activeFaceGroupId
    return MenuItem(Ditto3dStrings.faceGroupsAllGroups(), enabled = alone != null) {
        alone?.let { Ditto3dFaceGroupActions.togglePaintIsolation(doc, it) }
    }
}

@Composable
private fun FaceGroupsPanelRows(doc: Ditto3dDocument, mode: ModelToolMode) {
    val meshId = doc.state.activeObjectId ?: return
    var featherPx by remember { mutableFloatStateOf(DEFAULT_MASK_FEATHER_PX) }
    var renamed by remember(meshId) { mutableStateOf<Int?>(null) }

    if (mode == ModelToolMode.Paint) {
        val name = Ditto3dStrings.faceGroupsMaskFeather()
        PropertyRow(name) {
            NumberField(
                value = featherPx.toDouble(),
                onSet = { featherPx = it.toFloat() },
                name = name,
                modifier = Modifier.weight(1f),
                unit = Measure.Pixels,
                onLive = { featherPx = it.toFloat() },
                limits = Limits(0.0, MAX_MASK_FEATHER_PX),
                step = 0.1,
                decimals = 1,
            )
        }
    }

    ItemList(
        items = doc.faceGroups.map { group ->
            faceGroupItem(doc, meshId, group, onRenamed = { renamed = null }.takeIf { renamed == group.groupId }) {
                when (mode) {
                    ModelToolMode.MeshEdit -> Unit
                    ModelToolMode.Sculpt -> MaskGroupButton(it) { Ditto3dFaceGroupActions.maskSculptByGroup(doc, group.groupId) }
                    ModelToolMode.Paint -> MaskGroupButton(it) { Ditto3dFaceGroupActions.maskLayerToGroup(doc, group.groupId, featherPx) }
                }
            }
        },
        picked = when (mode) {
            ModelToolMode.MeshEdit -> null
            ModelToolMode.Sculpt -> doc.pickedFaceGroup(meshId, doc.faceGroups)
            ModelToolMode.Paint -> doc.state.paintBrush.activeFaceGroupId
        },
        onPick = { pressed ->
            when (mode) {
                ModelToolMode.MeshEdit -> pressed?.let { Ditto3dFaceGroupActions.selectInEdit(doc, it) }
                ModelToolMode.Sculpt -> Ditto3dFaceGroupActions.pickForBrush(doc, meshId, pressed)
                ModelToolMode.Paint -> (pressed ?: doc.state.paintBrush.activeFaceGroupId)?.let {
                    Ditto3dFaceGroupActions.togglePaintIsolation(doc, it)
                }
            }
        },
        menu = { groupId -> listOf(MenuItem(Ditto3dStrings.actionRename()) { renamed = groupId }) },
    )
}

@Composable
private fun MaskGroupButton(groupName: String, onClick: () -> Unit) =
    IconButton(Ditto3dActionIcons.brushMask, Ditto3dStrings.faceGroupsMaskGroup(name = groupName), onClick, size = IconSize.Small)

/** A group as a piece of the list; its name is being typed where [onRenamed] waits for the end of that. */
@Composable
private fun faceGroupItem(
    doc: Ditto3dDocument,
    meshId: Long,
    info: FaceGroupInfo,
    onRenamed: (() -> Unit)?,
    button: @Composable (groupName: String) -> Unit,
): ListItem<Int> {
    val nameKey = meshId to info.groupId
    val name = doc.faceGroupNames[nameKey]
        ?: if (info.groupId == 0) Ditto3dStrings.faceGroupsDefault() else "Group ${info.groupId}"
    return ListItem(
        key = info.groupId,
        name = if (onRenamed != null) "" else name,
        modifier = key(info.groupId) { Modifier.lightsFaceGroup(doc.faceGroupLight, meshId, info.groupId) },
        picture = {
            FaceGroupSwatch(info.groupId)
            if (onRenamed != null) {
                InlineEdit(
                    name,
                    onName = { next ->
                        if (next != name) {
                            doc.faceGroupNames[nameKey] = next
                            doc.changedOutsideHistory()
                        }
                    },
                    onEnd = { onRenamed() },
                    modifier = Modifier.width(NAME_EDIT_WIDTH),
                )
            }
        },
        field = {
            Text(
                "${NumberFormatter.count(info.faceCount)} f",
                Modifier.weight(1f),
                Ditto.type.caption.copy(textAlign = TextAlign.End),
                Ditto.colors.onSurfaceVariant,
            )
            button(name)
        },
    )
}

@Composable
private fun FaceGroupSwatch(groupId: Int) {
    val shape = RoundedCornerShape(3.dp)
    Spacer(Modifier.size(12.dp).background(faceGroupColor(groupId), shape).border(1.dp, Ditto.colors.outlineVariant, shape))
}

/** [value], which is not below 0, with its thousands apart and no more than [decimals], none of them a 0 at the end: 1 482.6. */
internal fun groupedDigits(value: Float, decimals: Int): String {
    val (whole, part) = formatFixed(value, decimals).split('.')
    val digits = NumberFormatter.count(whole.toLong())
    return part.trimEnd('0').let { if (it.isEmpty()) digits else "$digits.$it" }
}
