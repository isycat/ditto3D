package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Checkbox
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Separator

private val BAKE_DIALOG_WIDTH = 520.dp
private val BAKE_DIALOG_MAX_HEIGHT = 560.dp
private val BAKE_DIALOG_CORNER = 12.dp
private val BAKE_RESOLUTIONS = listOf(512, 1024, 2048, 4096)
private val BAKE_AO_RAYS = listOf(8, 16, 32, 64)
private val BAKE_DILATION_PX = listOf(2, 4, 8, 16)
private const val MIN_CAGE_DIST = 0.005
private const val MAX_CAGE_DIST = 1.0
private const val CAGE_DECIMALS = 3
private val MAP_ITEM_MIN_WIDTH = 148.dp

private data class BakeDialogDraft(
    val highPolyMeshId: Long,
    val resolution: Int,
    val cageExtrusion: Float,
    val aoRays: Int,
    val seamDilationPx: Int,
    val normalFormat: NormalMapFormat,
    val mapMask: Int,
)

@Composable
internal fun BakeMeshMapsDialog(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()
    val targetId = active?.id
    val otherMeshes = remember(doc.state.objectsById, doc.state.order, targetId) {
        doc.state.order.mapNotNull { doc.state.objectsById[it] }.filter { it.id != targetId }
    }
    var draft by remember(targetId) {
        mutableStateOf(
            BakeDialogDraft(
                highPolyMeshId = otherMeshes.firstOrNull()?.id ?: 0L,
                resolution = doc.state.paintBrush.textureResolution.takeIf { it in BAKE_RESOLUTIONS }
                    ?: BAKE_RESOLUTIONS[1],
                cageExtrusion = BakeHighPolyParams.DEFAULT_CAGE_EXTRUSION,
                aoRays = BakeHighPolyParams.DEFAULT_AO_RAYS,
                seamDilationPx = BakeHighPolyParams.DEFAULT_SEAM_DILATION_PX,
                normalFormat = doc.state.projectSettings.normalMapFormat,
                mapMask = BakeMapFlags.ALL,
            ),
        )
    }

    val colors = LocalColors.current
    val shape = RoundedCornerShape(BAKE_DIALOG_CORNER)
    ModalBackdrop(onDismiss = { doc.bakeMapsDialogOpen = false }) {
        Column(
            modifier = Modifier
                .width(BAKE_DIALOG_WIDTH)
                .heightIn(max = BAKE_DIALOG_MAX_HEIGHT)
                .clip(shape)
                .background(colors.panel)
                .border(1.dp, colors.borderStrong, shape),
        ) {
            BakeDialogHeader { doc.bakeMapsDialogOpen = false }
            Separator()
            HintedScrollColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), Modifier.padding(14.dp)) {
                BakeDialogOptions(
                    targetName = active?.name ?: "-",
                    otherMeshes = otherMeshes,
                    draft = draft,
                    onChange = { draft = it },
                )
            }
            Separator()
            BakeDialogFooter(
                canBake = targetId != null && draft.mapMask != 0,
                onCancel = { doc.bakeMapsDialogOpen = false },
                onBake = {
                    doc.bakeMapsDialogOpen = false
                    doc.studio.bakeMaterialMaps(
                        BakeMapsRequest(
                            highPolyMeshId = draft.highPolyMeshId,
                            resolution = draft.resolution,
                            cageExtrusion = draft.cageExtrusion,
                            aoRays = draft.aoRays,
                            seamDilationPx = draft.seamDilationPx,
                            mapMask = draft.mapMask,
                            flipGreen = draft.normalFormat == NormalMapFormat.DirectX,
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun BakeDialogHeader(onClose: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.panelRaised)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(Ditto3dStrings.bakeDialogTitle(), style = type.heading, color = colors.accent, modifier = Modifier.weight(1f))
        IconButton(Icons.Close, Ditto3dStrings.bakeClose(), size = 22.dp, iconSize = 12.dp, onClick = onClose)
    }
}

@Composable
private fun BakeDialogOptions(
    targetName: String,
    otherMeshes: List<SceneObjectInfo>,
    draft: BakeDialogDraft,
    onChange: (BakeDialogDraft) -> Unit,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val sourceOptions: List<Long> = listOf(0L) + otherMeshes.map { it.id }
    val nameById = remember(otherMeshes) { otherMeshes.associate { it.id to it.name } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TippedFieldRow(Ditto3dStrings.bakeTargetLabel(), Ditto3dStrings.bakeTargetTip()) {
            Label(targetName, style = type.body, color = colors.text, modifier = Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.bakeHighpolyLabel(), Ditto3dStrings.bakeHighpolyTip()) {
            DittoDropdown(
                selected = draft.highPolyMeshId,
                options = sourceOptions,
                label = { id -> if (id == 0L) Ditto3dStrings.bakeSelfOption() else (nameById[id] ?: "#$id") },
                onSelect = { id -> onChange(draft.copy(highPolyMeshId = id)) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.bakeResolutionLabel(), Ditto3dStrings.bakeResolutionTip()) {
            DittoPillSegmented(
                selected = draft.resolution,
                options = BAKE_RESOLUTIONS,
                label = { "${it}px" },
                onSelect = { res -> onChange(draft.copy(resolution = res)) },
                modifier = Modifier.weight(1f),
            )
        }
        BakeDialogRaySettings(draft, onChange)
        Separator()
        BakeMapCheckboxes(
            mapMask = draft.mapMask,
            onToggle = { flag -> onChange(draft.copy(mapMask = draft.mapMask xor flag)) },
        )
    }
}

@Composable
private fun BakeDialogRaySettings(draft: BakeDialogDraft, onChange: (BakeDialogDraft) -> Unit) {
    TippedFieldRow(Ditto3dStrings.bakeCageLabel(), Ditto3dStrings.bakeCageTip()) {
        DpiMatchedSlider(
            value = draft.cageExtrusion,
            range = MIN_CAGE_DIST..MAX_CAGE_DIST,
            onChange = { v -> onChange(draft.copy(cageExtrusion = v)) },
            modifier = Modifier.weight(1f),
            decimals = CAGE_DECIMALS,
        )
    }
    TippedFieldRow(Ditto3dStrings.bakeAoRaysLabel(), Ditto3dStrings.bakeAoRaysTip()) {
        DittoPillSegmented(
            selected = draft.aoRays,
            options = BAKE_AO_RAYS,
            label = { it.toString() },
            onSelect = { rays -> onChange(draft.copy(aoRays = rays)) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.bakeDilationLabel(), Ditto3dStrings.bakeDilationTip()) {
        DittoPillSegmented(
            selected = draft.seamDilationPx,
            options = BAKE_DILATION_PX,
            label = { "${it}px" },
            onSelect = { px -> onChange(draft.copy(seamDilationPx = px)) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.bakeNormalFormatLabel(), Ditto3dStrings.bakeNormalFormatTip()) {
        DittoPillSegmented(
            selected = draft.normalFormat,
            options = NormalMapFormat.entries,
            label = { it.label },
            onSelect = { fmt -> onChange(draft.copy(normalFormat = fmt)) },
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BakeMapCheckboxes(mapMask: Int, onToggle: (Int) -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val entries = listOf(
        BakeMapFlags.TANGENT_NORMAL to Ditto3dStrings.bakeMapTangentNormal(),
        BakeMapFlags.AO to Ditto3dStrings.bakeMapAo(),
        BakeMapFlags.CURVATURE to Ditto3dStrings.bakeMapCurvature(),
        BakeMapFlags.WORLD_NORMAL to Ditto3dStrings.bakeMapWorldNormal(),
        BakeMapFlags.BENT_NORMAL to Ditto3dStrings.bakeMapBentNormal(),
        BakeMapFlags.THICKNESS to Ditto3dStrings.bakeMapThickness(),
        BakeMapFlags.POSITION to Ditto3dStrings.bakeMapPosition(),
        BakeMapFlags.ID_MAP to Ditto3dStrings.bakeMapId(),
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label(Ditto3dStrings.bakeMapsSection(), style = type.small, color = colors.textSecondary)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((flag, label) in entries) {
                val checked = (mapMask and flag) != 0
                Row(
                    modifier = Modifier.width(MAP_ITEM_MIN_WIDTH),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Checkbox(checked, onChange = { onToggle(flag) })
                    Label(label, style = type.small, color = if (checked) colors.text else colors.textMuted)
                }
            }
        }
    }
}

@Composable
private fun BakeDialogFooter(canBake: Boolean, onCancel: () -> Unit, onBake: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        DialogActionButton(Ditto3dStrings.bakeActionCancel(), primary = false, onClick = onCancel)
        Spacer(Modifier.width(8.dp))
        DialogActionButton(Ditto3dStrings.bakeActionBake(), primary = true, enabled = canBake, onClick = onBake)
    }
}
