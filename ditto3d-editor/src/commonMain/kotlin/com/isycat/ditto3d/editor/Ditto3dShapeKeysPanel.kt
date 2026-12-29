package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.core.ShapeKeyInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.MenuItem as MeshMenuItem

private val WEIGHT_WIDTH = 72.dp

/** The shape key whose row is chosen, of the mesh [meshId]. */
internal data class PickedShapeKey(val meshId: Long, val index: Int)

/** The mesh whose shapes are mixed: the active one, or else the one that the skeleton moves. */
internal fun SceneEditorDocument.shapeKeyMesh(): Long? {
    val active = state.activeObject()
    if (active?.isMesh == true) return active.id
    val moved = Ditto3dHierarchyOps.boundMeshIds(this, Ditto3dHierarchyOps.activeSkeletonId(this))
    return moved.firstOrNull { state.objectById(it)?.isMesh == true }
}

/** Keeps the list to the mesh whose shapes are mixed, which can change without another object becoming the active one. */
@Composable
internal fun ShapeKeySync(doc: SceneEditorDocument) {
    val meshId = doc.shapeKeyMesh()
    LaunchedEffect(meshId) { doc.listShapeKeys() }
}

/** The shapes of a mesh and how much of each is in it. The eye mutes one without losing its weight. */
internal fun shapeKeysPanel(doc: Ditto3dDocument, meshId: Long): PanelSpec = workspacePanel(
    PanelKey.RigShapeKeys,
    Ditto3dStrings.shapekeysSection(),
    Ditto3dActionIcons.shapeKeys,
    actions = {
        IconButton(
            DittoIcons.Add,
            Ditto3dStrings.shapekeysAddKey(),
            { doc.captureShapeKey(meshId) },
            enabled = doc.state.objectById(meshId)?.locked == false,
        )
    },
    menu = {
        val any = doc.activeShapeKeys.isNotEmpty()
        listOf(
            MenuItem(Ditto3dStrings.shapekeysCaptureBasis()) { doc.setShapeBasis(meshId) },
            MenuItem(Ditto3dStrings.shapekeysBakeMix(), enabled = any) { doc.bakeShapeMix(meshId) },
            MenuItem(Ditto3dStrings.shapekeysResetBasis(), enabled = any) { doc.resetToShapeBasis(meshId) },
        )
    },
    empty = doc.activeShapeKeys.isEmpty(),
) { ShapeKeyList(doc, meshId) }

/** Shapes are made in Edit and Sculpt, and mixed in Rig. */
internal fun shapeKeysSubmenu(doc: Ditto3dDocument): MeshMenuItem {
    val mesh = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked }?.id
    return MeshMenuItem(
        label = Ditto3dStrings.shapekeysSection(),
        enabled = mesh != null,
        children = listOf(
            MeshMenuItem(Ditto3dStrings.shapekeysCaptureBasis(), enabled = mesh != null) { mesh?.let(doc::setShapeBasis) },
            MeshMenuItem(Ditto3dStrings.shapekeysAddKey(), enabled = mesh != null) { mesh?.let(doc::captureShapeKey) },
        ),
    )
}

@Composable
private fun ShapeKeyList(doc: Ditto3dDocument, meshId: Long) {
    val picked = doc.pickedShapeKey?.takeIf { it.meshId == meshId }?.index
    ItemList(
        items = doc.activeShapeKeys.map { key ->
            ListItem(
                key = key.index,
                name = key.name,
                icon = Ditto3dActionIcons.shapeKeys,
                hidden = key.muted,
                field = {
                    Spacer(Modifier.weight(1f))
                    PercentField(
                        name = key.name,
                        value = key.weight,
                        onChange = { doc.setShapeKeyWeight(meshId, key, it) },
                        modifier = Modifier.width(WEIGHT_WIDTH),
                    )
                    if (key.index == picked) {
                        IconButton(
                            DittoIcons.Delete,
                            Ditto3dStrings.shapekeysRemoveTip(),
                            { doc.removeShapeKey(meshId, key) },
                            size = IconSize.Small,
                        )
                    }
                },
            )
        },
        picked = picked,
        onPick = { index -> doc.pickedShapeKey = index?.let { PickedShapeKey(meshId, it) } },
        onHide = { index, _ -> doc.activeShapeKeys.firstOrNull { it.index == index }?.let { doc.setShapeKeyMuted(meshId, it, !it.muted) } },
    )
}

/** Reads the shapes that the panel in Rig shows from the kernel again. */
internal suspend fun SceneEditorDocument.listShapeKeys() {
    val meshId = shapeKeyMesh()
    val keys = meshId?.let { primitives.shapeKeys.list(it) }.orEmpty()
    if (shapeKeyMesh() == meshId) activeShapeKeys = keys
}

/** What the mesh looks like now is what its shapes are measured from. */
internal fun SceneEditorDocument.setShapeBasis(meshId: Long) = editShapes(meshId, Ditto3dStrings.shapekeysCaptureBasis()) {
    primitives.shapeKeys.captureBasis(meshId)
    null
}

/** Keeps what the mesh looks like now as a shape of its own. */
internal fun SceneEditorDocument.captureShapeKey(meshId: Long) = editShapes(meshId, Ditto3dStrings.shapekeysAddKey()) {
    val name = "Key ${primitives.shapeKeys.list(meshId).size + 1}"
    primitives.shapeKeys.addFromCurrent(meshId, name)
    name
}

private fun SceneEditorDocument.bakeShapeMix(meshId: Long) = editShapes(meshId, Ditto3dStrings.shapekeysBakeMix()) {
    val name = "Mix ${primitives.shapeKeys.list(meshId).size + 1}"
    primitives.shapeKeys.bakeMix(meshId, name)
    name
}

private fun SceneEditorDocument.resetToShapeBasis(meshId: Long) = editShapes(meshId, Ditto3dStrings.shapekeysResetBasis()) {
    primitives.shapeKeys.resetToBasis(meshId)
    refreshGeometryAfterEdit(meshId)
    null
}

private fun Ditto3dDocument.removeShapeKey(meshId: Long, key: ShapeKeyInfo) {
    pickedShapeKey = null
    editShapes(meshId, Ditto3dStrings.shapekeysRemoveTip()) {
        primitives.shapeKeys.remove(meshId, key.index)
        refreshGeometryAfterEdit(meshId)
        null
    }
}

/** Does [edit] to the shapes of a mesh as one step, and says the name of the shape that it made, or [label]. */
private fun SceneEditorDocument.editShapes(meshId: Long, label: String, edit: suspend () -> String?) =
    history.edit(label, EditScope.mesh(meshId)) {
        val made = edit()
        listShapeKeys()
        announce(made ?: label)
    }

private fun SceneEditorDocument.setShapeKeyWeight(meshId: Long, key: ShapeKeyInfo, weight: Float) {
    activeShapeKeys = activeShapeKeys.map { if (it.index == key.index) it.copy(weight = weight) else it }
    history.edit(key.name, EditScope.mesh(meshId, merge = "shape key ${key.index}")) {
        primitives.shapeKeys.setWeight(meshId, key.index, weight)
        refreshGeometryAfterEdit(meshId)
    }
}

private fun SceneEditorDocument.setShapeKeyMuted(meshId: Long, key: ShapeKeyInfo, muted: Boolean) {
    activeShapeKeys = activeShapeKeys.map { if (it.index == key.index) it.copy(muted = muted) else it }
    history.edit(Ditto3dStrings.shapekeysMuteTip(), EditScope.mesh(meshId)) {
        primitives.shapeKeys.setMuted(meshId, key.index, muted)
        refreshGeometryAfterEdit(meshId)
    }
}
