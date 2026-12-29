package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Drop
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.core.SceneMeshTools
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch
import toolkit.ui.Icons

private val STRENGTHS = -1.0..2.0
private val STRENGTH_WIDTH = 72.dp

/** The sculpt layers of the active mesh. The one picked records what is sculpted; the eye mutes one without losing it. */
internal fun sculptLayersPanel(doc: Ditto3dDocument): PanelSpec = workspacePanel(
    PanelKey.SculptLayers,
    Ditto3dStrings.sculptSectionLayers(),
    Icons.Layers,
    actions = {
        IconButton(
            DittoIcons.Add,
            Ditto3dStrings.sculptLayerAdd(),
            doc::addSculptLayer,
            enabled = doc.state.activeObject()?.locked == false,
        )
    },
    empty = doc.sculptLayers.isEmpty(),
) { SculptLayerList(doc) }

@Composable
private fun SculptLayerList(doc: Ditto3dDocument) {
    val layers = doc.sculptLayers
    val picked = doc.activeSculptLayerIndex
    ItemList(
        items = layers.map { layer ->
            ListItem(
                key = layer.index,
                name = layer.name,
                icon = Icons.Raise,
                hidden = layer.muted,
                field = {
                    Spacer(Modifier.weight(1f))
                    PercentField(
                        name = Ditto3dStrings.brushStrength(),
                        value = layer.strength,
                        onChange = { doc.setSculptLayerStrength(layer.index, it) },
                        modifier = Modifier.width(STRENGTH_WIDTH),
                        range = STRENGTHS,
                    )
                    if (layer.index == picked) {
                        IconButton(
                            DittoIcons.Delete,
                            Ditto3dStrings.sculptLayerDelete(),
                            { Ditto3dZbrushActions.removeSculptLayer(doc, layer.index) },
                            size = IconSize.Small,
                        )
                    }
                },
            )
        },
        picked = picked,
        onPick = { index -> index?.let { Ditto3dZbrushActions.selectSculptLayer(doc, it) } },
        onHide = { index, _ -> Ditto3dZbrushActions.toggleSculptLayerMute(doc, index) },
        onMove = { index, to -> Ditto3dZbrushActions.moveSculptLayer(doc, index, landingIndex(index, to)) },
        menu = { index -> layers.firstOrNull { it.index == index }?.let { sculptLayerMenu(doc, it) }.orEmpty() },
    )
}

/** Where the layer at [from] stands once it is let go at [to]. */
internal fun landingIndex(from: Int, to: Drop<Int>): Int {
    val gap = if (to.where == Drop.Where.After) to.at + 1 else to.at
    return if (gap > from) gap - 1 else gap
}

private fun sculptLayerMenu(doc: Ditto3dDocument, layer: SculptLayerItem): List<MenuEntry> = listOf(
    MenuItem(if (layer.muted) Ditto3dStrings.sculptLayerUnmute() else Ditto3dStrings.sculptLayerMute()) {
        Ditto3dZbrushActions.toggleSculptLayerMute(doc, layer.index)
    },
    MenuItem(Ditto3dStrings.sculptLayerMergeDown()) { Ditto3dZbrushActions.mergeSculptLayerDown(doc, layer.index) },
    MenuItem(Ditto3dStrings.sculptLayerBakeAll()) { Ditto3dZbrushActions.bakeAllSculptLayers(doc) },
    MenuLine,
    MenuItem(Ditto3dStrings.sculptLayerDelete(), deletes = true) {
        Ditto3dZbrushActions.removeSculptLayer(doc, layer.index)
    },
)

internal object Ditto3dZbrushActions {
    fun selectSculptLayer(doc: Ditto3dDocument, layerIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        if (layerIdx !in doc.sculptLayers.indices) return
        doc.history.sculptLayers.changeNow { shown -> if (shown?.meshId == id) shown.copy(active = layerIdx) else shown }
        doc.context.scope.launch {
            doc.primitives.meshTools.setActiveSculptLayer(id, layerIdx)
        }
    }

    fun toggleSculptLayerMute(doc: Ditto3dDocument, layerIdx: Int) {
        val muted = doc.sculptLayers.firstOrNull { it.index == layerIdx }?.muted?.not() ?: return
        val label = if (muted) Ditto3dStrings.sculptLayerMute() else Ditto3dStrings.sculptLayerUnmute()
        editLayers(doc, label, announce = false) { setSculptLayerMuted(it, layerIdx, muted) }
    }

    fun removeSculptLayer(doc: Ditto3dDocument, layerIdx: Int) {
        if (layerIdx !in doc.sculptLayers.indices) return
        editLayers(doc, Ditto3dStrings.sculptLayerUndoDelete()) { removeSculptLayer(it, layerIdx) }
    }

    fun moveSculptLayer(doc: Ditto3dDocument, fromIdx: Int, toIdx: Int) {
        if (fromIdx !in doc.sculptLayers.indices || toIdx !in doc.sculptLayers.indices || fromIdx == toIdx) return
        editLayers(doc, Ditto3dStrings.sculptLayerUndoReorder()) { moveSculptLayer(it, fromIdx, toIdx) }
    }

    fun mergeSculptLayerDown(doc: Ditto3dDocument, layerIdx: Int) =
        editLayers(doc, Ditto3dStrings.sculptLayerUndoMerge()) { mergeSculptLayer(it, layerIdx) }

    fun bakeAllSculptLayers(doc: Ditto3dDocument) = editLayers(doc, Ditto3dStrings.sculptLayerUndoBake()) { bakeSculptLayers(it) }

    /** Changes the layers of the active mesh and shows them as the kernel then has them. */
    private fun editLayers(doc: Ditto3dDocument, label: String, announce: Boolean = true, change: suspend SceneMeshTools.(Long) -> Unit) {
        val id = doc.state.activeObjectId ?: return
        doc.editGeometry(id, label, announce = announce) {
            meshTools.change(id)
            doc.refreshSculptLayers(id)
        }
    }
}
