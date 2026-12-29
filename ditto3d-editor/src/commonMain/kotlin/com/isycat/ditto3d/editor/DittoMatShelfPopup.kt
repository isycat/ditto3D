package com.isycat.ditto3d.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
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
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.Pick
import com.isycat.compose.ditto.PickerGrid
import com.isycat.compose.ditto.Popover
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReferenceField
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.toViewportImageBitmap
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import com.isycat.dittomat.SubstanceMaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val LIBRARY_WIDTH = 312.dp
private val LIBRARY_GAP = 10.dp
private val PANEL_SIDE = 12.dp
private const val LIBRARY_COLUMNS = 3
private val SWATCH_CORNER = 4.dp

/** The material that [link] names, or [color] on its own, chosen from the library beside the panel. [onPick] gets null for the color. */
@Composable
internal fun MaterialRow(
    doc: Ditto3dDocument,
    link: MaterialLink?,
    color: Color,
    canBePlain: Boolean = true,
    onPick: (DittoMatData?) -> Unit,
) {
    val material = link?.let(doc.paint.materials::find)
    val isMissing = link != null && material == null
    var isOpen by remember { mutableStateOf(false) }
    val name = Ditto3dStrings.paintMaterial()
    // Around the whole row, so that the library stands clear of the panel and its other values stay in sight.
    Box {
        PropertyRow(name, tip = if (isMissing) Ditto3dStrings.paintMaterialMissingTip() else Ditto3dStrings.paintMaterialTip()) {
            ReferenceField(
                value = when {
                    link == null -> Ditto3dStrings.paintUniformColor()
                    material == null -> Ditto3dStrings.paintMaterialMissing(link.name)
                    else -> material.name
                },
                onOpen = { isOpen = !isOpen },
                name = name,
                picture = { MaterialSwatch(material, color, Modifier.fillMaxSize()) },
                modifier = Modifier.weight(1f),
                open = isOpen,
                warns = isMissing,
            )
        }
        if (isOpen) {
            MaterialLibrary(doc, link, material, color, canBePlain, { isOpen = false }) {
                isOpen = false
                onPick(it)
            }
        }
    }
}

@Composable
private fun MaterialLibrary(
    doc: Ditto3dDocument,
    link: MaterialLink?,
    material: DittoMatData?,
    color: Color,
    canBePlain: Boolean,
    onClose: () -> Unit,
    onPick: (DittoMatData?) -> Unit,
) {
    val gap = with(LocalDensity.current) { (PANEL_SIDE + LIBRARY_GAP).roundToPx() }
    val materials = doc.paint.materials.withLibrary()
    Popup(remember(gap) { BesideInspectorShelfProvider(gap) }, onClose, PopupProperties(focusable = true)) {
        Ditto3dTheme {
            Popover(Modifier.width(LIBRARY_WIDTH)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(Ditto3dStrings.materialShelfTitle(), Modifier.weight(1f), Ditto.type.heading)
                    IconButton(DittoIcons.Close, Ditto.words.close, onClose, size = IconSize.Small)
                }
                PickerGrid<String?>(
                    all = buildList {
                        if (canBePlain) {
                            add(Pick(null, Ditto3dStrings.paintUniformColor()) { MaterialSwatch(null, color, Modifier.fillMaxSize()) })
                        }
                        materials.forEach { add(Pick(it.id, it.name) { MaterialSwatch(it, color, Modifier.fillMaxSize()) }) }
                    },
                    // What the scene misses is none of these, and not the plain color either.
                    chosen = if (link == null) null else material?.id ?: MISSING,
                    onPick = { id -> onPick(materials.firstOrNull { it.id == id }) },
                    search = Ditto3dStrings.materialShelfSearch(),
                    columns = LIBRARY_COLUMNS,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    Button(
                        Ditto3dStrings.materialShelfSave(),
                        {
                            onClose()
                            doc.saveMaterialDialogOpen = true
                        },
                    )
                    Button(
                        Ditto3dStrings.materialShelfNew(),
                        {
                            onClose()
                            doc.paint.createAndEditNewMaterial()
                        },
                        kind = ButtonKind.Main,
                    )
                }
            }
        }
    }
}

private const val MISSING = ""

/** What can be chosen: the scene's own materials, and those of the library that it has no version of. */
internal fun SceneMaterials.withLibrary(): List<DittoMatData> = available + DittoMatRegistry.library.filter { it.id !in this }

/** What [material] looks like, or [color] while that isn't known. */
@Composable
internal fun MaterialSwatch(material: DittoMatData?, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(SWATCH_CORNER)
    Box(modifier.clip(shape).background(color).border(1.dp, Ditto.colors.edge, shape)) {
        val picture = materialPicture(material)
        if (picture != null) {
            Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
        }
    }
}

/** The picture of a material, made beside the interface so that a whole library opens at once. */
@Composable
private fun materialPicture(material: DittoMatData?): ImageBitmap? {
    if (material == null) return null
    val picture by produceState(pictures[material], material) {
        value = pictures[material] ?: withContext(Dispatchers.Default) {
            SubstanceMaps.prepare(material, PICTURE_SIZE)
            val base = DittoMatEvaluator.evaluate(material, PICTURE_SIZE).baseColor
            base?.let { it.pixels.toViewportImageBitmap(it.width, it.height) }
        }?.also { made ->
            if (pictures.size >= MAX_PICTURES) pictures.remove(pictures.keys.first())
            pictures[material] = made
        }
    }
    return picture
}

private const val PICTURE_SIZE = 128
private const val MAX_PICTURES = 256
private val pictures = LinkedHashMap<DittoMatData, ImageBitmap>()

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
    editActive(LayerEdit.CustomChannel(trimmed))
}

internal fun Ditto3dPaintController.renameCustomChannel(oldName: String, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty() || trimmed == oldName) return
    val idx = customChannels.indexOf(oldName)
    if (idx < 0) return
    customChannels[idx] = trimmed
    editActive(LayerEdit.CustomChannel(trimmed))
}

internal fun Ditto3dPaintController.removeCustomChannel(name: String) {
    customChannels.remove(name)
}

internal fun Ditto3dPaintController.saveCurrentAsMaterial(spec: MatSwatchSpec, customName: String? = null): DittoMatData {
    val idx = DittoMatRegistry.library.size + 1
    val name = customName?.trim()?.takeIf(String::isNotEmpty) ?: "Custom material $idx"
    val created = DittoMatData(
        name = name,
        layers = listOf(
            MatLayer(
                id = "custom-base-$idx",
                name = "Base fill",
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
    return created
}

internal fun Ditto3dPaintController.createAndEditNewMaterial() {
    val b = doc.state.paintBrush
    val created = saveCurrentAsMaterial(MatSwatchSpec(b.baseR, b.baseG, b.baseB, b.metallic, b.roughness, b.height))
    loadPresetIntoBrush(created)
    doc.paint.openActiveMaterialInEditor()
}
