package com.isycat.ditto3d.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.redoPaint
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.ditto3d.kernel.undoPaint
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.toViewportImageBitmap
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.SearchField
import toolkit.ui.model.Edit
import toolkit.ui.rememberHover

private val SHELF_WIDTH = 312.dp
private val SHELF_MAX_HEIGHT = 420.dp
private val SHELF_CORNER = 10.dp
private val SHELF_GAP = 10.dp
private val CARD_CORNER = 7.dp
private val SWATCH_HEIGHT = 54.dp
private const val GRID_COLUMNS = 3

/**
 * Substance Painter-grade material selector row + floating beside-panel **Material Shelf** popup:
 * - Shows a live PBR preview swatch + material name (never an unthemed grey/blue fixed dropdown).
 * - Opens a searchable visual thumbnail grid of all `.dittomat` library materials + Uniform Color,
 *   plus `+ New Material` and `Save Current` creation actions in `dittoCAD`'s `#1D1C28` / `#BCB1F1` palette.
 */
@Composable
internal fun MaterialShelfFieldRow(
    selectedName: String?,
    uniformColor: Color,
    onSelect: (String?) -> Unit,
    onEditMaterial: () -> Unit,
    onNewMaterial: () -> Unit,
    onSaveCurrent: () -> Unit,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    var shelfOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(5.dp)

    val activeMat = remember(selectedName, DittoMatRegistry.library.size) {
        selectedName?.let { name -> DittoMatRegistry.library.firstOrNull { it.name.equals(name, ignoreCase = true) } }
    }
    val previewBmp = rememberMaterialThumbnail(activeMat)

    TippedFieldRow(
        Ditto3dStrings.paintMaterial(),
        "Procedural or uniform OpenPBR material preset from the Material Shelf.",
    ) {
        Box(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .clip(shape)
                        .background(colors.field)
                        .border(
                            1.dp,
                            if (shelfOpen) {
                                colors.accent
                            } else if (hover.hovered) {
                                colors.borderStrong
                            } else {
                                colors.border
                            },
                            shape,
                        )
                        .hoverable(hover.source)
                        .clickable(hover.source, indication = null) { shelfOpen = !shelfOpen }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(uniformColor)
                            .border(1.dp, colors.borderStrong, RoundedCornerShape(3.dp)),
                    ) {
                        if (previewBmp != null) {
                            Image(
                                bitmap = previewBmp,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.Medium,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Label(
                        text = selectedName ?: Ditto3dStrings.paintUniformColor(),
                        style = type.small,
                        color = colors.text,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    Icon(Icons.ChevronDown, size = 12.dp, tint = colors.textMuted)
                }
                IconButton(
                    icon = Icons.Layers,
                    tooltip = Ditto3dStrings.paintEditMaterial(),
                    size = 24.dp,
                    iconSize = 14.dp,
                    onClick = onEditMaterial,
                )
            }

            if (shelfOpen) {
                MaterialShelfPopup(
                    selectedName = selectedName,
                    uniformColor = uniformColor,
                    onSelect = { chosen ->
                        onSelect(chosen)
                        shelfOpen = false
                    },
                    onNewMaterial = {
                        shelfOpen = false
                        onNewMaterial()
                    },
                    onSaveCurrent = {
                        shelfOpen = false
                        onSaveCurrent()
                    },
                    onDismiss = { shelfOpen = false },
                )
            }
        }
    }
}

@Composable
private fun MaterialShelfPopup(
    selectedName: String?,
    uniformColor: Color,
    onSelect: (String?) -> Unit,
    onNewMaterial: () -> Unit,
    onSaveCurrent: () -> Unit,
    onDismiss: () -> Unit,
) {
    val gapPx = with(LocalDensity.current) { SHELF_GAP.roundToPx() }
    val provider = remember(gapPx) { BesideInspectorShelfProvider(gapPx) }
    var query by remember { mutableStateOf("") }

    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
        onPreviewKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                onDismiss()
                true
            } else {
                false
            }
        },
    ) {
        Ditto3dTheme {
            val colors = LocalColors.current
            val type = LocalType.current
            val shape = RoundedCornerShape(SHELF_CORNER)
            val materials = DittoMatRegistry.library.filter {
                query.isBlank() || it.name.contains(query, ignoreCase = true)
            }

            Column(
                modifier = Modifier
                    .width(SHELF_WIDTH)
                    .heightIn(max = SHELF_MAX_HEIGHT)
                    .shadow(14.dp, shape)
                    .clip(shape)
                    .background(colors.panelRaised)
                    .border(1.dp, colors.borderStrong, shape)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Label(Ditto3dStrings.materialShelfTitle(), style = type.heading, color = colors.text)
                    IconButton(Icons.Close, null, size = 20.dp, iconSize = 12.dp, onClick = onDismiss)
                }

                SearchField(
                    query = query,
                    onQuery = { query = it },
                    placeholder = Ditto3dStrings.materialShelfSearch(),
                    modifier = Modifier.fillMaxWidth(),
                )

                HintedScrollColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    val cards: List<DittoMatData?> = buildList {
                        if (query.isBlank() || Ditto3dStrings.paintUniformColor().contains(query, ignoreCase = true)) {
                            add(null)
                        }
                        addAll(materials)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (row in cards.chunked(GRID_COLUMNS)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (item in row) {
                                    MaterialShelfCard(
                                        material = item,
                                        uniformColor = uniformColor,
                                        selected = if (item ==
                                            null
                                        ) {
                                            selectedName == null
                                        } else {
                                            item.name.equals(selectedName, ignoreCase = true)
                                        },
                                        onClick = { onSelect(item?.name) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(GRID_COLUMNS - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(Ditto3dStrings.materialShelfSave(), modifier = Modifier.weight(1f), onClick = onSaveCurrent)
                    Button(Ditto3dStrings.materialShelfNew(), primary = true, modifier = Modifier.weight(1f), onClick = onNewMaterial)
                }
            }
        }
    }
}

@Composable
private fun MaterialShelfCard(
    material: DittoMatData?,
    uniformColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(CARD_CORNER)
    val bmp = rememberMaterialThumbnail(material)
    val borderColor = when {
        selected -> colors.accent
        hover.hovered -> colors.borderStrong
        else -> colors.border
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) colors.selection else colors.panel)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(SWATCH_HEIGHT)
                .clip(RoundedCornerShape(4.dp))
                .background(uniformColor),
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Medium,
                    modifier = Modifier.fillMaxWidth().height(SWATCH_HEIGHT),
                )
            }
        }
        Label(
            text = material?.name ?: Ditto3dStrings.paintUniformColor(),
            style = type.small,
            color = if (selected) colors.accent else colors.text,
            maxLines = 1,
        )
    }
}

@Composable
private fun rememberMaterialThumbnail(material: DittoMatData?): ImageBitmap? = remember(material?.name, material?.layers) {
    if (material == null) return@remember null
    val tex = DittoMatRegistry.cachedTextures(material).baseColor ?: return@remember null
    tex.pixels.toViewportImageBitmap(tex.width, tex.height)
}

private class BesideInspectorShelfProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val leftX = anchorBounds.left - popupContentSize.width - gapPx
        val x = if (leftX >= gapPx) {
            leftX
        } else {
            (anchorBounds.right + gapPx).coerceAtMost((windowSize.width - popupContentSize.width - gapPx).coerceAtLeast(0))
        }
        val y = anchorBounds.top.coerceIn(gapPx, (windowSize.height - popupContentSize.height - gapPx).coerceAtLeast(0))
        return IntOffset(x, y)
    }
}

internal data class MatSwatchSpec(
    val baseR: Float,
    val baseG: Float,
    val baseB: Float,
    val metallic: Float,
    val roughness: Float,
    val height: Float,
)

internal fun Ditto3dPaintController.registerCustomChannel(name: String) {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return
    if (trimmed !in customChannels) customChannels.add(trimmed)
    mutateActiveStack("") { stack -> stack.registerCustomChannel(trimmed) }
}

internal fun Ditto3dPaintController.renameCustomChannel(oldName: String, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty() || trimmed == oldName) return
    val idx = customChannels.indexOf(oldName)
    if (idx < 0) return
    customChannels[idx] = trimmed
    mutateActiveStack("") { stack -> stack.registerCustomChannel(trimmed) }
}

internal fun Ditto3dPaintController.removeCustomChannel(name: String) {
    customChannels.remove(name)
}

internal fun Ditto3dPaintController.saveCurrentAsMaterial(spec: MatSwatchSpec): DittoMatData {
    val idx = DittoMatRegistry.library.size + 1
    val name = "Custom Material $idx"
    val created = DittoMatData(
        name = name,
        layers = listOf(
            MatLayer(
                id = "custom-base-$idx",
                name = "Base Fill",
                kind = MatLayerKind.Fill,
                baseR = spec.baseR,
                baseG = spec.baseG,
                baseB = spec.baseB,
                metallic = spec.metallic,
                roughness = spec.roughness,
                height = spec.height,
            ),
        ),
    )
    DittoMatRegistry.register(created)
    invalidateMaterialCache(name)
    return created
}

internal fun Ditto3dPaintController.createAndEditNewMaterial() {
    val b = doc.state.paintBrush
    val created = saveCurrentAsMaterial(MatSwatchSpec(b.baseR, b.baseG, b.baseB, b.metallic, b.roughness, b.height))
    loadPresetIntoBrush(created)
    doc.studio.openActiveMaterialInEditor()
}

internal fun mapMaterialLayers(stack: com.isycat.ditto3d.kernel.DittoSceneMaterialStack): List<MaterialLayerItem> =
    stack.listLayers().map { info ->
        MaterialLayerItem(
            id = info.id,
            name = info.name,
            kind = if (info.kind == Ditto3dPaintController.KIND_PAINT) "Paint" else "Fill",
            visible = info.visible,
            opacity = info.opacity,
            blendMode = info.blendMode,
            channelMask = info.channelMask,
            hasMask = info.hasMask,
        )
    }

internal fun Ditto3dPaintController.recordPaintEdit(meshId: Long, label: String) {
    doc.undo.record(
        object : Edit {
            override val name: String = label
            override fun apply() {
                doc.context.scope.launch {
                    val (layers, tex) = doc.actor.runOnKernel { scene ->
                        val stack = ensureStackSync(scene, meshId)
                        stack.redoPaint()
                        stack.evaluateDirty()
                        mapMaterialLayers(stack) to packStackTextures(meshId, stack)
                    }
                    if (doc.state.activeObjectId == meshId) doc.materialLayers = layers
                    doc.attachMeshTexture(meshId, tex)
                    doc.studio.refreshUvPreview()
                }
            }

            override fun revert() {
                doc.context.scope.launch {
                    val (layers, tex) = doc.actor.runOnKernel { scene ->
                        val stack = ensureStackSync(scene, meshId)
                        stack.undoPaint()
                        stack.evaluateDirty()
                        mapMaterialLayers(stack) to packStackTextures(meshId, stack)
                    }
                    if (doc.state.activeObjectId == meshId) doc.materialLayers = layers
                    doc.attachMeshTexture(meshId, tex)
                    doc.studio.refreshUvPreview()
                }
            }
        },
    )
}
