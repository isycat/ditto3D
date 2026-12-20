package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSettingRow
import com.isycat.ditto3d.viewport.trackFocusedInput
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Separator
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

private val EXPORT_DIALOG_WIDTH = 520.dp
private val COLOR_PRESET_COUNTS = listOf(2, 4, 8, 16)
private val BOUNDARY_DETAIL_LABELS = listOf("Off", "Low", "Medium", "High")
private const val MIN_BAMBU_COLORS = 1
private const val MAX_BAMBU_COLORS = 16
private const val DEFAULT_BAMBU_COLORS = 4
private const val DEFAULT_BOUNDARY_DETAIL = 2
private const val MAX_BOUNDARY_DETAIL = 3

/** Paint/color encoding method when exporting a `.3mf` package. */
enum class ThreeMfPaintMethod(val code: Int, val label: String, val summary: String) {
    GeometryOnly(
        code = 0,
        label = "None (Geometry Only)",
        summary = "Pure 3MF Core geometry with no paint colors or slicer-specific metadata.",
    ),
    StandardMaterials(
        code = 1,
        label = "Standard 3MF Color",
        summary = "Standard 3MF Materials Extension color groups without slicer-specific tags.",
    ),
    BambuPaint(
        code = 2,
        label = "Bambu Studio / OrcaSlicer Paint",
        summary = "Multi-color MMU filament segmentation (paint_color) and AMS filament palette.",
    ),
}

/** User-configured parameters for the unified Export dialog. */
data class ExportDialogState(
    val format: MeshExportFormat = MeshExportFormat.ThreeMf,
    val threeMfPaintMethod: ThreeMfPaintMethod = ThreeMfPaintMethod.StandardMaterials,
    val bambuColorCount: Int = DEFAULT_BAMBU_COLORS,
    val bambuBoundaryDetail: Int = DEFAULT_BOUNDARY_DETAIL,
) {
    fun clamped(): ExportDialogState = copy(
        bambuColorCount = bambuColorCount.coerceIn(MIN_BAMBU_COLORS, MAX_BAMBU_COLORS),
        bambuBoundaryDetail = bambuBoundaryDetail.coerceIn(0, MAX_BOUNDARY_DETAIL),
    )
}

@Composable
internal fun Ditto3dExportDialog(doc: Ditto3dDocument, initial: ExportDialogState) {
    val colors = LocalColors.current
    val type = LocalType.current
    var form by remember(initial) { mutableStateOf(initial.clamped()) }
    val activeMeshId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val activeName = activeMeshId?.let { doc.state.objectById(it)?.name?.takeIf(String::isNotBlank) } ?: doc.title

    Ditto3dModalFrame(
        title = "Export",
        width = EXPORT_DIALOG_WIDTH,
        onClose = { doc.exportDialog = null },
        footer = {
            DialogFooterBar {
                DialogActionButton("Cancel", primary = false) { doc.exportDialog = null }
                DialogActionButton("Export\u2026", primary = true, enabled = activeMeshId != null) {
                    val finalConfig = form.clamped()
                    doc.lastExportSettings = finalConfig
                    doc.exportDialog = null
                    doc.exportWithDialogConfig(finalConfig)
                }
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DittoSettingRow(label = "Target", description = "Active mesh object written to the exported file.") {
                Label(activeName, style = type.label, color = colors.text)
            }
            Separator()
            ExportFormatSection(form.format) { next -> form = form.copy(format = next) }
            if (form.format == MeshExportFormat.ThreeMf) {
                Separator()
                ThreeMfOptionsSection(form) { next -> form = next.clamped() }
            }
        }
    }
}

@Composable
private fun ExportFormatSection(selected: MeshExportFormat, onSelect: (MeshExportFormat) -> Unit) {
    val formats = listOf(
        MeshExportFormat.ThreeMf,
        MeshExportFormat.Glb,
        MeshExportFormat.Fbx,
        MeshExportFormat.Stl,
        MeshExportFormat.Usda,
    )
    DittoSettingRow(label = "Format", description = selected.formatDescription()) {
        DittoPillSegmented(
            selected = selected,
            options = formats,
            label = { it.shortLabel() },
            onSelect = onSelect,
        )
    }
}

@Composable
private fun ThreeMfOptionsSection(form: ExportDialogState, onChange: (ExportDialogState) -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("3MF Paint Export Method", style = type.heading, color = colors.text)
        ThreeMfPaintMethod.entries.forEach { method ->
            PaintMethodCard(
                method = method,
                selected = form.threeMfPaintMethod == method,
                onClick = { onChange(form.copy(threeMfPaintMethod = method)) },
            )
        }
        if (form.threeMfPaintMethod == ThreeMfPaintMethod.BambuPaint) {
            BambuPaintOptions(form, onChange)
        }
    }
}

@Composable
private fun PaintMethodCard(method: ThreeMfPaintMethod, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(6.dp)
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> colors.header
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) colors.accent else colors.border, shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Label(method.label, style = type.label, color = if (selected) colors.accent else colors.text)
        Label(method.summary, style = type.small, color = colors.textMuted)
    }
}

@Composable
private fun BambuPaintOptions(form: ExportDialogState, onChange: (ExportDialogState) -> Unit) {
    var colorText by remember(form.bambuColorCount) { mutableStateOf(form.bambuColorCount.toString()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DittoSettingRow(
            label = "Filament Colors",
            description = "Maximum quantized filament slots for Bambu Studio / OrcaSlicer (1 to 16).",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DialogActionButton("-", primary = false, enabled = form.bambuColorCount > MIN_BAMBU_COLORS) {
                    onChange(form.copy(bambuColorCount = form.bambuColorCount - 1))
                }
                TextInput(
                    value = colorText,
                    onCommit = { raw ->
                        val parsed = raw.trim().toIntOrNull()
                        if (parsed != null) {
                            onChange(form.copy(bambuColorCount = parsed))
                        } else {
                            colorText = form.bambuColorCount.toString()
                        }
                    },
                    modifier = Modifier.width(56.dp).trackFocusedInput(),
                )
                DialogActionButton("+", primary = false, enabled = form.bambuColorCount < MAX_BAMBU_COLORS) {
                    onChange(form.copy(bambuColorCount = form.bambuColorCount + 1))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            COLOR_PRESET_COUNTS.forEach { count ->
                ColorCountPill(
                    count = count,
                    selected = form.bambuColorCount == count,
                    onClick = { onChange(form.copy(bambuColorCount = count)) },
                )
            }
        }
        DittoSettingRow(
            label = "Boundary Detail",
            description = "Adaptive watertight edge subdivision along painted color boundaries.",
        ) {
            val detailLevels = listOf(0, 1, 2, MAX_BOUNDARY_DETAIL)
            DittoPillSegmented(
                selected = form.bambuBoundaryDetail.coerceIn(0, MAX_BOUNDARY_DETAIL),
                options = detailLevels,
                label = { BOUNDARY_DETAIL_LABELS[it] },
                onSelect = { level -> onChange(form.copy(bambuBoundaryDetail = level)) },
            )
        }
    }
}

@Composable
private fun ColorCountPill(count: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(5.dp)
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) colors.accent else colors.border, shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Label("$count", style = type.small, color = if (selected) colors.accent else colors.textSecondary)
    }
}

internal fun MeshExportFormat.shortLabel(): String = when (this) {
    MeshExportFormat.ThreeMf -> "3MF"
    MeshExportFormat.Glb -> "GLB"
    MeshExportFormat.Fbx -> "FBX"
    MeshExportFormat.Stl -> "STL"
    MeshExportFormat.Usda -> "USD"
}

internal fun MeshExportFormat.fileExtension(): String = when (this) {
    MeshExportFormat.ThreeMf -> "3mf"
    MeshExportFormat.Glb -> "glb"
    MeshExportFormat.Fbx -> "fbx"
    MeshExportFormat.Stl -> "stl"
    MeshExportFormat.Usda -> "usda"
}

internal fun MeshExportFormat.fileFilterDescription(): String = when (this) {
    MeshExportFormat.ThreeMf -> "3MF Package (*.3mf)"
    MeshExportFormat.Glb -> "glTF Binary (*.glb)"
    MeshExportFormat.Fbx -> "Autodesk FBX (*.fbx)"
    MeshExportFormat.Stl -> "STL Mesh (*.stl)"
    MeshExportFormat.Usda -> "OpenUSD ASCII (*.usda)"
}

private fun MeshExportFormat.formatDescription(): String = when (this) {
    MeshExportFormat.ThreeMf -> "3D Manufacturing Format for 3D printing and optional multi-color slicing."
    MeshExportFormat.Glb -> "glTF 2.0 Binary mesh and PBR material interchange."
    MeshExportFormat.Fbx -> "Autodesk FBX binary mesh for DCC tools and game engines."
    MeshExportFormat.Stl -> "Binary STL triangle mesh for geometry-only 3D printing."
    MeshExportFormat.Usda -> "OpenUSD ASCII scene description."
}
