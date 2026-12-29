package com.isycat.dittomat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Chip
import com.isycat.compose.ditto.ColourField
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Paint
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.EmptyMessage
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private val ROUGHNESS = LayerNumber(0.02, 1.0)
private val HEIGHT = LayerNumber(-1.0, 1.0)
private val EMISSIVE = LayerNumber(0.0, 2.0)
private val PATTERN_SCALE = LayerNumber(1.0, 32.0, shown = 1.0, decimals = 1, step = 0.1)

internal fun layerStackPanel(doc: DittoMatDocument): PanelSpec = matPanel(MatPanel.Layers, DittoMatStrings.matLayersTitle()) {
    LayerStackActions(doc)
    if (doc.data.layers.isEmpty()) {
        EmptyMessage(DittoMatStrings.matLayerEmpty(), Modifier.fillMaxWidth().padding(16.dp))
    } else {
        LayerList(doc)
    }
}

/** The panels for the chosen layer, under the material's own. */
internal fun layerPanels(doc: DittoMatDocument): List<PanelSpec> {
    val settings = materialSettingsPanel(doc)
    val layer = doc.selectedLayer() ?: return listOf(settings, nothingChosenPanel(DittoMatStrings.matSelectLayer()))
    val hasPattern = layer.kind == MatLayerKind.Generator || layer.kind == MatLayerKind.Mask
    return listOfNotNull(
        settings,
        matPanel(MatPanel.Surface, DittoMatStrings.matSectionSurface(), Icons.Layers) { SurfaceRows(doc, layer) },
        matPanel(MatPanel.Mask, DittoMatStrings.matSectionMask(), Icons.Filter) { MaskRows(doc, layer) },
        matPanel(MatPanel.Pattern, DittoMatStrings.matSectionGenerator(), Icons.Spline) { PatternRows(doc, layer) }.takeIf { hasPattern },
        matPanel(MatPanel.Custom, DittoMatStrings.matSectionCustom(), Icons.Material) { CustomChannelRows(doc, layer) },
    )
}

@Composable
private fun LayerStackActions(doc: DittoMatDocument) {
    val hasSelected = doc.selectedLayer() != null
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        IconButton(Icons.Plus, DittoMatStrings.matAddFill(), { doc.addLayer(MatLayerKind.Fill) })
        IconButton(Icons.Paint, DittoMatStrings.matAddPaint(), { doc.addLayer(MatLayerKind.Paint) })
        IconButton(Icons.Spline, DittoMatStrings.matAddGenerator(), { doc.addLayer(MatLayerKind.Generator) })
        IconButton(Icons.Filter, DittoMatStrings.matAddAdjustment(), { doc.addLayer(MatLayerKind.Adjustment) })
        IconButton(Icons.Layers, DittoMatStrings.matAddSmartGroup(), { doc.addLayer(MatLayerKind.SmartGroup) })
        Spacer(Modifier.weight(1f))
        IconButton(Icons.Duplicate, DittoMatStrings.matDuplicateLayer(), doc::duplicateSelectedLayer, enabled = hasSelected)
        IconButton(Icons.Trash, DittoMatStrings.matDeleteLayer(), doc::removeSelectedLayer, enabled = hasSelected)
    }
}

/** The layers from the top one down, with those of a group under it. The order of the stack is changed by dragging. */
@Composable
private fun LayerList(doc: DittoMatDocument) {
    var folded by remember(doc) { mutableStateOf(emptySet<String>()) }
    val layers = doc.data.layers
    val chosen = setOfNotNull(doc.selectedLayerId)
    Tree(
        items = remember(layers, folded) { layers.treeItems(folded) },
        chosen = chosen,
        // One layer is edited at a time: whichever comes to be chosen besides takes its place.
        onChoose = { ids -> doc.selectedLayerId = (ids - chosen).firstOrNull() ?: ids.singleOrNull() },
        onOpen = { id, open -> folded = if (open) folded - id else folded + id },
        onRename = doc::renameLayer,
        onHide = { ids, hidden -> ids.forEach { doc.setLayerVisible(it, !hidden) } },
        onMove = { moved, to -> doc.moveLayer(moved.single(), to) },
        refuses = { moved, to -> if (doc.data.layers.reordered(moved.single(), to) == null) "" else null },
        intoRows = false,
        menu = { layerMenu(doc) },
    )
}

private fun List<MatLayer>.treeItems(folded: Set<String>): List<TreeItem<String>> = asReversed().flatMap { layer ->
    val isOpen = layer.id !in folded
    listOf(layer.treeItem(0, isOpen.takeIf { layer.children.isNotEmpty() })) +
        if (isOpen) layer.children.asReversed().map { it.treeItem(1, null) } else emptyList()
}

private fun MatLayer.treeItem(level: Int, open: Boolean?) = TreeItem(
    key = id,
    name = name,
    level = level,
    icon = SWATCH,
    color = baseColor,
    detail = kind.label(),
    open = open,
    hidden = !visible,
)

/** For the chosen layer, which the right press on it chose. */
private fun layerMenu(doc: DittoMatDocument): List<MenuEntry> = listOf(
    MenuItem(DittoMatStrings.matDuplicateLayer(), Icons.Duplicate) { doc.duplicateSelectedLayer() },
    MenuLine,
    MenuItem(DittoMatStrings.matDeleteLayer(), Icons.Trash, deletes = true) { doc.removeSelectedLayer() },
)

/** Drawn in the layer's own colour. */
private val SWATCH: ImageVector = ImageVector.Builder("Swatch", 16.dp, 16.dp, 16f, 16f).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(4f, 0f)
        horizontalLineTo(12f)
        arcTo(4f, 4f, 0f, false, true, 16f, 4f)
        verticalLineTo(12f)
        arcTo(4f, 4f, 0f, false, true, 12f, 16f)
        horizontalLineTo(4f)
        arcTo(4f, 4f, 0f, false, true, 0f, 12f)
        verticalLineTo(4f)
        arcTo(4f, 4f, 0f, false, true, 4f, 0f)
        close()
    }
}.build()

private val MatLayer.baseColor: Color get() = Color(baseR.coerceIn(0f, 1f), baseG.coerceIn(0f, 1f), baseB.coerceIn(0f, 1f))

@Composable
private fun ColumnScope.SurfaceRows(doc: DittoMatDocument, layer: MatLayer) {
    ChoiceRow(DittoMatStrings.matFieldBlend(), MatBlendMode.entries, layer.blendMode, { it.label() }) { mode ->
        doc.updateSelectedLayer { it.copy(blendMode = mode) }
    }
    LayerNumberRow(doc, DittoMatStrings.matFieldOpacity(), layer.opacity, SHARE, "opacity") { copy(opacity = it) }
    Label(DittoMatStrings.matFieldChannels(), style = LocalType.current.small, color = LocalColors.current.textSecondary)
    ActiveChannels(doc, layer)
    val base = DittoMatStrings.matChannelBase()
    PropertyRow(base) {
        val setColor = { color: Color ->
            doc.updateSelectedLayer("baseColor") { it.copy(baseR = color.red, baseG = color.green, baseB = color.blue) }
        }
        ColourField(
            paint = Paint.Solid(layer.baseColor),
            onSet = {
                setColor(it)
                doc.finishEdit()
            },
            name = base,
            modifier = Modifier.weight(1f),
            onLive = setColor,
            filled = true,
        )
    }
    LayerNumberRow(doc, DittoMatStrings.matFieldRoughness(), layer.roughness, ROUGHNESS, "roughness") { copy(roughness = it) }
    LayerNumberRow(doc, DittoMatStrings.matFieldMetallic(), layer.metallic, SHARE, "metallic") { copy(metallic = it) }
    LayerNumberRow(doc, DittoMatStrings.matFieldHeight(), layer.height, HEIGHT, "height") { copy(height = it) }
    LayerNumberRow(doc, DittoMatStrings.matFieldEmissive(), layer.emissive, EMISSIVE, "emissive") { copy(emissive = it) }
}

/** Which channels of the material the layer changes. */
@Composable
private fun ActiveChannels(doc: DittoMatDocument, layer: MatLayer) {
    val colors = LocalColors.current

    @Composable
    fun channel(name: String, on: Boolean, dot: Color, set: MatLayer.(Boolean) -> MatLayer) =
        Chip(name, on, { next -> doc.updateSelectedLayer { it.set(next) } }, dot = dot)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        channel(DittoMatStrings.matChannelBase(), layer.enableBaseColor, colors.accent) { copy(enableBaseColor = it) }
        channel(DittoMatStrings.matChannelRoughness(), layer.enableRoughness, colors.axisY) { copy(enableRoughness = it) }
        channel(DittoMatStrings.matChannelMetallic(), layer.enableMetallic, colors.axisZ) { copy(enableMetallic = it) }
        channel(DittoMatStrings.matFieldHeight(), layer.enableHeight, colors.warning) { copy(enableHeight = it) }
        channel(DittoMatStrings.matChannelEmissive(), layer.enableEmissive, colors.axisX) { copy(enableEmissive = it) }
    }
}

@Composable
private fun LayerNumberRow(
    doc: DittoMatDocument,
    name: String,
    value: Float,
    number: LayerNumber,
    setting: String,
    set: MatLayer.(Float) -> MatLayer,
) {
    PropertyRow(name) {
        LayerNumberField(name, value, number, doc::finishEdit, Modifier.weight(1f)) { v -> doc.updateSelectedLayer(setting) { it.set(v) } }
    }
}

@Composable
private fun MaskRows(doc: DittoMatDocument, layer: MatLayer) {
    ChoiceRow(DittoMatStrings.matFieldMask(), MatMaskKind.entries, layer.maskKind, { it.label() }) { kind ->
        doc.updateSelectedLayer { it.copy(maskKind = kind) }
    }
    if (layer.maskKind == MatMaskKind.None) return
    LayerNumberRow(doc, DittoMatStrings.matFieldBalance(), layer.maskBalance, SHARE, "maskBalance") { copy(maskBalance = it) }
    LayerNumberRow(doc, DittoMatStrings.matFieldContrast(), layer.maskContrast, SHARE, "maskContrast") { copy(maskContrast = it) }
    SwitchRow(DittoMatStrings.matFieldInvert(), layer.maskInvert, { invert -> doc.updateSelectedLayer { it.copy(maskInvert = invert) } })
}

@Composable
private fun PatternRows(doc: DittoMatDocument, layer: MatLayer) {
    ChoiceRow(DittoMatStrings.matFieldPattern(), MatGeneratorKind.entries, layer.generator, { it.label() }) { pattern ->
        doc.updateSelectedLayer { it.copy(generator = pattern) }
    }
    LayerNumberRow(doc, DittoMatStrings.matFieldScale(), layer.scale, PATTERN_SCALE, "scale") { copy(scale = it) }
}

/** The material's own channels: their names, how much of each the layer gives, and one of them shown alone. */
@Composable
private fun CustomChannelRows(doc: DittoMatDocument, layer: MatLayer) {
    for (channel in doc.data.customChannels) {
        val name = channel.name
        val shownAlone = doc.customSoloChannel == name
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Field(name, { doc.renameCustomChannel(name, it) }, DittoMatStrings.matFieldName(), Modifier.weight(1f))
            LayerNumberField(
                name,
                layer.customValues[name] ?: channel.defaultValue,
                SHARE,
                doc::finishEdit,
                Modifier.weight(1f),
            ) { v -> doc.updateSelectedLayer("custom-$name") { it.copy(customValues = it.customValues + (name to v)) } }
            IconButton(Icons.Eye, name, { doc.setCustomSolo(name.takeUnless { shownAlone }) }, size = IconSize.Small, on = shownAlone)
            IconButton(Icons.Trash, DittoMatStrings.matDeleteCustom(), { doc.removeCustomChannel(name) }, size = IconSize.Small)
        }
    }
    AddCustomChannel(doc)
}

@Composable
private fun AddCustomChannel(doc: DittoMatDocument) {
    var typed by remember { mutableStateOf("") }
    val add = DittoMatStrings.matAddCustom()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Field("", doc::addCustomChannel, add, Modifier.weight(1f), DittoMatStrings.matCustomPlaceholder(), onDraft = {
            typed = it.orEmpty()
        })
        IconButton(Icons.Plus, add, {
            doc.addCustomChannel(typed.ifBlank { "Custom ${doc.data.customChannels.size + 1}" })
        }, size = IconSize.Small)
    }
}

private fun MatLayerKind.label(): String = when (this) {
    MatLayerKind.Fill -> DittoMatStrings.matAddFill()
    MatLayerKind.Paint -> DittoMatStrings.matAddPaint()
    MatLayerKind.Adjustment -> DittoMatStrings.matAddAdjustment()
    MatLayerKind.Mask -> DittoMatStrings.matSectionMask()
    MatLayerKind.Generator -> DittoMatStrings.matAddGenerator()
    MatLayerKind.SmartGroup -> DittoMatStrings.matAddSmartGroup()
}
