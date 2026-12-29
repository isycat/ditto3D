package com.isycat.ditto3d.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ContextMenu
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.InlineEdit
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.ReorderList
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.pressable
import com.isycat.ditto3d.core.AnchorMaskChannel
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshExportFormat
import toolkit.ui.Icons

internal fun paintLayersPanel(doc: Ditto3dDocument): PanelSpec =
    workspacePanel(PanelKey.PaintLayers, Ditto3dStrings.paintSectionLayers(), menu = { layersMenu(doc) }) {
        val chosen = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }
        PaintSetRows(doc)
        LayersToolbar(doc, chosen)
        PaintLayerList(doc)
        if (chosen != null) {
            fun change(opacity: Float = chosen.opacity, blendMode: Int = chosen.blendMode) {
                val now = doc.materialLayers.firstOrNull { it.id == chosen.id } ?: return
                if (opacity != now.opacity || blendMode != now.blendMode) doc.paint.updateLayerProps(chosen.id, opacity, blendMode)
            }
            BlendRow(Ditto3dStrings.paintBlendTip(), PaintBlendMode.fromCode(chosen.blendMode)) { change(blendMode = it.code) }
            ShareRow(Ditto3dStrings.paintOpacity(), Ditto3dStrings.paintOpacityTip(), chosen.opacity) { change(opacity = it) }
            LayerChannels(doc, chosen)
            LayerStrokeRows(doc, chosen, ofMask = false)
            if (chosen.hasMask) {
                MaskEffectRows(doc, chosen)
                LayerStrokeRows(doc, chosen, ofMask = true)
            }
            if (chosen.filters.isNotEmpty()) LayerFilterRows(doc, chosen)
        }
    }

/** Which layers of the mesh are shown, where it has more than one set of them. */
@Composable
private fun PaintSetRows(doc: Ditto3dDocument) {
    val info = doc.state.activeObject() ?: return
    if (info.paintSlots.size > 1) {
        SelectRow(
            Ditto3dStrings.paintSlot(),
            info.paintSlots.mapIndexed { slot, name -> Option(slot, name.ifBlank { "${Ditto3dStrings.paintSlot()} ${slot + 1}" }) },
            doc.paintSet(info.id).slot ?: 0,
            { doc.choosePaintSlot(info.id, it) },
            Ditto3dStrings.paintSlotTip(),
        )
    }
    if (info.looks.size > 1) {
        SelectRow(
            Ditto3dStrings.paintLook(),
            info.looks.map { Option(it.id, it.name) },
            info.look,
            doc::chooseLook,
            Ditto3dStrings.paintLookTip(),
        )
    }
}

@Composable
private fun LayersToolbar(doc: Ditto3dDocument, chosen: MaterialLayerItem?) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
    IconButton(Ditto3dActionIcons.addFill, Ditto3dStrings.paintAddFill(), { doc.paint.addFillLayer() })
    IconButton(Ditto3dActionIcons.addPaint, Ditto3dStrings.paintAddPaint(), { doc.paint.addPaintLayer() })
    MenuButton(Icons.Layers, Ditto3dStrings.paintSmartMaterials()) { smartMaterialMenu(doc) }
    MenuButton(Ditto3dActionIcons.brushMask, Ditto3dStrings.paintToolMask(), enabled = chosen != null) {
        chosen?.let { maskMenu(doc, it.id) }.orEmpty()
    }
    MenuButton(Icons.Filter, Ditto3dStrings.paintLayerFilters(), enabled = chosen != null && !chosen.isGroup) {
        chosen?.let { filterMenu(doc, it) }.orEmpty()
    }
    IconButton(
        Icons.Duplicate,
        Ditto3dStrings.paintLayerDuplicate(),
        { chosen?.let { doc.paint.duplicateActiveLayer(it.id) } },
        enabled = chosen != null,
    )
}

/** A button that opens a menu under itself. */
@Composable
internal fun MenuButton(
    icon: ImageVector,
    name: String,
    size: IconSize = IconSize.Normal,
    enabled: Boolean = true,
    entries: () -> List<MenuEntry>,
) = Box {
    var isOpen by remember { mutableStateOf(false) }
    IconButton(icon, name, { isOpen = !isOpen }, size = size, on = isOpen, enabled = enabled, opensMenu = true)
    if (isOpen) Menu({ isOpen = false }, entries = entries)
}

private fun layersMenu(doc: Ditto3dDocument): List<MenuEntry> = buildList {
    add(MenuItem(Ditto3dStrings.paintAddGroup(), Icons.Directory) { doc.paint.addGroupLayer() })
    if (doc.selectedPaintLayerIds.isNotEmpty()) {
        add(MenuItem(Ditto3dStrings.paintGroupSelected(), Icons.Directory) { doc.paint.groupSelectedLayers() })
    }
    val info = doc.state.activeObject()?.takeIf { it.isMesh }
    if (info != null) {
        add(MenuLine)
        add(MenuItem(Ditto3dStrings.paintLookAdd(), Icons.Plus) { doc.addLook() })
        if (info.looks.size > 1) {
            add(MenuItem(Ditto3dStrings.paintLookRename()) { doc.lookDialogOpen = true })
            add(MenuItem(Ditto3dStrings.paintLookRemove(), Icons.Trash, deletes = true) { doc.removeLook(info.look) })
        }
        if (info.paintSlots.isEmpty() && doc.activeMaterials.size > 1) {
            add(MenuItem(Ditto3dStrings.paintSeparateMaterials()) { doc.separatePaint() })
        }
    }
    add(MenuLine)
    add(MenuItem(Ditto3dStrings.paintImportMaterial(), Icons.File) { doc.paint.pickAndImportMaterialFile() })
    add(MenuLine)
    add(MenuItem(Ditto3dStrings.materialBakeMaps(), Icons.Tools) { doc.bakeMapsDialogOpen = true })
    add(
        MenuItem(Ditto3dStrings.paintExportMaps(), Icons.Link, submenu = {
            PbrExportPreset.entries.map { preset -> MenuItem(preset.label) { Ditto3dSubstanceParity.exportWithPreset(doc, preset) } }
        }),
    )
    add(MenuItem(Ditto3dStrings.paintExport3mf()) { doc.openExportDialog(MeshExportFormat.ThreeMf) })
}

private fun smartMaterialMenu(doc: Ditto3dDocument): List<MenuEntry> = buildList {
    doc.paint.materials.withLibrary().forEach { material ->
        add(
            MenuItem(material.name, picture = {
                MaterialSwatch(material, Ditto.colors.surfaceHighest, Modifier.size(Ditto.sizes.smallIcon))
            }) { doc.paint.addMaterialLayer(material) },
        )
    }
    add(MenuLine)
    add(
        MenuItem(Ditto3dStrings.paintProceduralMaterials(), submenu = {
            SmartMaterialPreset.entries.map { preset -> MenuItem(preset.label) { doc.paint.applySmartMaterial(preset) } }
        }),
    )
    val saved = SmartLibraryStore.library.materials
    if (saved.isNotEmpty()) {
        add(MenuLine)
        saved.forEach { material -> add(MenuItem(material.name, Icons.Directory) { doc.paint.applySmartMaterial(material) }) }
        add(
            MenuItem(Ditto3dStrings.smartDelete(), submenu = {
                saved.map { material -> MenuItem(material.name) { SmartLibraryStore.deleteMaterial(material.name) } }
            }),
        )
    }
    add(MenuLine)
    add(MenuItem(Ditto3dStrings.paintMaterialNew(), Icons.Plus) { doc.paint.createAndEditNewMaterial() })
    add(MenuItem(Ditto3dStrings.paintMaterialLoad(), Icons.Directory) { doc.paint.pickAndImportMaterialFile() })
}

/** The layers with the top one first, each group over what is in it. They are dragged into another order, and into groups. */
@Composable
internal fun PaintLayerList(doc: Ditto3dDocument) {
    val layers = doc.materialLayers
    var folded by remember(doc.state.activeObjectId) { mutableStateOf(emptySet<Int>()) }
    val shown = remember(layers, folded) { layers.topDown(folded) }
    val byId = remember(layers) { layers.associateBy { it.id } }
    val indent = Ditto.sizes.indent
    var renamed by remember(doc.state.activeObjectId) { mutableStateOf<Int?>(null) }
    val keys = remember { FocusRequester() }

    /** The arrows go through the rows and in and out of groups, F2 types a name, and Delete removes the layer. */
    fun hears(event: KeyEvent): Boolean {
        val at = shown.indexOf(doc.activePaintLayerId)
        val layer = byId[shown.getOrNull(at)] ?: return false
        val isOpen = layer.isGroup && layer.id !in folded
        fun step(to: Int, extend: Boolean = false) = shown.getOrNull(to)?.let { selectPaintLayer(doc, shown, it, extend, toggle = false) }
        when (event.key) {
            Key.DirectionUp -> step(at - 1)
            Key.DirectionDown -> step(at + 1)
            Key.MoveHome -> step(0)
            Key.MoveEnd -> step(shown.lastIndex)
            Key.DirectionLeft -> if (isOpen) folded += layer.id else step(shown.indexOf(layer.parentGroupId))
            Key.DirectionRight -> if (isOpen) step(at + 1) else folded -= layer.id
            Key.F2 -> renamed = layer.id
            Key.Delete -> doc.paint.removeLayer(layer.id)
            else -> return false
        }
        return true
    }
    ReorderList(
        rows = shown,
        onMove = { moved, to -> doc.paint.placeLayers(moved, to) },
        modifier = Modifier.hearsKeysFirst(doc) { hears(it) }.focusRequester(keys).focusable(),
        chosen = doc.selectedPaintLayerIds,
        indent = { id -> indent * (byId[id]?.depth ?: 0) },
        intoRows = true,
        refuses = { moved, to -> if (layers.canPlace(moved, to)) null else "" },
        onRest = { folded -= it },
    ) { id ->
        val layer = byId[id] ?: return@ReorderList
        ContextMenu({
            chooseForMenu(doc, id)
            layerMenu(doc, layer)
        }) {
            LayerRow(
                doc,
                layer,
                id in folded,
                onFold = { folded = if (id in folded) folded - id else folded + id },
                name = if (id == renamed) {
                    { modifier ->
                        InlineEdit(
                            layer.name,
                            onName = { doc.paint.renameLayer(id, it) },
                            onEnd = {
                                renamed = null
                                keys.requestFocus()
                            },
                            modifier = modifier,
                        )
                    }
                } else {
                    null
                },
            ) { extend, toggle ->
                keys.requestFocus()
                selectPaintLayer(doc, shown, id, extend, toggle)
            }
        }
    }
}

@Composable
private fun LayerRow(
    doc: Ditto3dDocument,
    layer: MaterialLayerItem,
    isFolded: Boolean,
    onFold: () -> Unit,
    /** The field that its name is typed in, while it is. */
    name: (@Composable (Modifier) -> Unit)?,
    onChoose: (extend: Boolean, toggle: Boolean) -> Unit,
) {
    val colors = Ditto.colors
    val window = LocalWindowInfo.current
    val isChosen = layer.id == doc.activePaintLayerId || layer.id in doc.selectedPaintLayerIds
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(ROW_SHAPE, ground = if (isChosen) colors.secondaryContainer else Color.Transparent) {
                val keys = window.keyboardModifiers
                onChoose(keys.isShiftPressed, keys.isCtrlPressed || keys.isMetaPressed)
            }
            .height(ROW_HEIGHT)
            .padding(end = 8.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        IconButton(
            if (layer.visible) DittoIcons.Visibility else DittoIcons.VisibilityOff,
            if (layer.visible) Ditto3dStrings.actionHide() else Ditto3dStrings.actionShow(),
            { doc.paint.toggleLayerVisible(layer.id) },
            Modifier.padding(end = Ditto.sizes.indent * layer.depth),
            IconSize.Small,
        )
        if (layer.isGroup) {
            IconButton(
                if (isFolded) DittoIcons.KeyboardArrowRight else DittoIcons.KeyboardArrowDown,
                if (isFolded) Ditto.words.unfold(layer.name) else Ditto.words.fold(layer.name),
                onFold,
                size = IconSize.Small,
            )
            Icon(Icons.Directory, null, size = Ditto.sizes.smallIcon)
        } else {
            LayerSwatch(doc, layer)
        }
        if (layer.hasMask) MaskThumbnail(doc, layer, isChosen)
        val ink = when {
            !layer.visible -> colors.onSurfaceVariant
            isChosen -> colors.onSecondaryContainer
            else -> colors.onSurface
        }
        if (name != null) name(Modifier.weight(1f)) else Text(layer.name, Modifier.weight(1f), color = ink)
        if (!layer.anchorName.isNullOrBlank()) Icon(DittoIcons.Link, Ditto3dStrings.maskAnchor(), size = 14.dp)
        Text(layer.kind, style = Ditto.type.caption, color = colors.onSurfaceVariant)
    }
}

private val ROW_HEIGHT = 32.dp
private val ROW_SHAPE = RoundedCornerShape(8.dp)
private val SWATCH = 22.dp
private val SWATCH_SHAPE = RoundedCornerShape(4.dp)
private val MASK_COLOR = Color(0xFFD8D8E0)

@Composable
private fun LayerSwatch(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    val fill = if (layer.kind == "Fill") doc.paint.fillConfigFor(layer.id) else null
    val brush = doc.state.paintBrush
    val color = if (fill != null) shownColor(fill.baseR, fill.baseG, fill.baseB) else shownColor(brush.baseR, brush.baseG, brush.baseB)
    MaterialSwatch(fill?.materialLink?.let(doc.paint.materials::find), color, Modifier.size(SWATCH))
}

/** Stands for the layer's mask. A press paints on it, and it has a line round it meanwhile. */
@Composable
private fun MaskThumbnail(doc: Ditto3dDocument, layer: MaterialLayerItem, isChosen: Boolean) {
    val isPainted = isChosen && doc.state.paintBrush.tool == PaintToolKind.MaskPaint
    Box(
        Modifier
            .size(SWATCH)
            .pressable(SWATCH_SHAPE, ground = MASK_COLOR) {
                doc.activePaintLayerId = layer.id
                doc.paint.updateBrush { it.copy(tool = PaintToolKind.MaskPaint) }
            }
            .border(if (isPainted) 2.dp else 1.dp, if (isPainted) Ditto.colors.primary else Ditto.colors.edge, SWATCH_SHAPE),
    )
}

/** A right press on a layer that isn't among the chosen ones chooses it alone. */
private fun chooseForMenu(doc: Ditto3dDocument, layerId: Int) {
    if (layerId !in doc.selectedPaintLayerIds) doc.selectedPaintLayerIds = setOf(layerId)
    doc.activePaintLayerId = layerId
}

/** Click selects one layer, Ctrl toggles, Shift extends from the active layer in the order [shown]. */
private fun selectPaintLayer(doc: Ditto3dDocument, shown: List<Int>, layerId: Int, extend: Boolean, toggle: Boolean) {
    val from = shown.indexOf(doc.activePaintLayerId)
    val chosen = doc.selectedPaintLayerIds
    doc.selectedPaintLayerIds = when {
        toggle -> if (layerId in chosen) chosen - layerId else chosen + layerId
        extend && from >= 0 -> {
            val to = shown.indexOf(layerId)
            shown.subList(minOf(from, to), maxOf(from, to) + 1).toSet()
        }
        else -> setOf(layerId)
    }
    if (!extend) doc.activePaintLayerId = layerId
}

private fun layerMenu(doc: Ditto3dDocument, layer: MaterialLayerItem): List<MenuEntry> = buildList {
    val isOneOfMany = doc.selectedPaintLayerIds.size > 1
    add(
        MenuItem(if (isOneOfMany) Ditto3dStrings.paintGroupSelected() else Ditto3dStrings.paintGroupLayer(), Icons.Directory) {
            doc.paint.groupSelectedLayers()
        },
    )
    if (layer.isGroup) add(MenuItem(Ditto3dStrings.paintUngroupMenu()) { doc.paint.ungroupLayer(layer.id) })
    val groups = groupMenu(doc, layer)
    if (groups.isNotEmpty()) add(MenuItem(Ditto3dStrings.paintMoveToGroup(), submenu = { groups }))
    if (layer.isGroup) {
        add(MenuItem(Ditto3dStrings.smartSaveMaterial(), Ditto3dActionIcons.save) { doc.smartSave = SmartSave.Material(layer.id) })
    }
    add(MenuLine)
    add(
        MenuItem(if (layer.visible) Ditto3dStrings.actionHide() else Ditto3dStrings.actionShow()) {
            doc.paint.toggleLayerVisible(layer.id)
        },
    )
    add(MenuItem(Ditto3dStrings.paintLayerDuplicate()) { doc.paint.duplicateActiveLayer(layer.id) })
    add(MenuItem(Ditto3dStrings.paintAddAnchor()) { doc.paint.tagAnchorPoint(layer.id, layer.name) })
    add(MenuLine)
    add(MenuItem(Ditto3dStrings.paintToolMask(), submenu = { maskMenu(doc, layer.id) }))
    if (!layer.isGroup) add(MenuItem(Ditto3dStrings.paintLayerFilters(), submenu = { filterMenu(doc, layer) }))
    add(MenuLine)
    add(
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), Icons.Trash, deletes = true) {
            doc.paint.removeLayer(layer.id)
        },
    )
}

private fun groupMenu(doc: Ditto3dDocument, layer: MaterialLayerItem): List<MenuEntry> = buildList {
    if (layer.parentGroupId != 0) add(MenuItem(Ditto3dStrings.paintMoveToRoot()) { doc.paint.moveLayerToGroup(layer.id, 0) })
    doc.materialLayers.filter { it.isGroup && it.id != layer.id }.forEach { group ->
        add(MenuItem(group.name) { doc.paint.moveLayerToGroup(layer.id, group.id) })
    }
}

internal fun anchorMenu(doc: Ditto3dDocument, layerId: Int): List<MenuEntry> =
    doc.materialLayers.mapNotNull { it.anchorName?.takeIf(String::isNotBlank) }.distinct().map { anchor ->
        MenuItem(anchor, submenu = {
            AnchorMaskChannel.entries.map { channel ->
                MenuItem(channel.label) { doc.paint.addAnchorMaskRef(layerId, anchor, channel) }
            }
        })
    }
