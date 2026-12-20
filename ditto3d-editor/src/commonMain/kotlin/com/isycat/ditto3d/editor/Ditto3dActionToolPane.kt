package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.MeshCleanup
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icons

internal fun Ditto3dDocument.openActionTool(kind: ActionToolKind) {
    activeActionTool = ActiveActionTool(
        kind = kind,
        voxelSize = state.brushPrefs.voxelRemeshSize.coerceIn(MIN_VOXEL_SIZE, MAX_VOXEL_SIZE),
    )
    announce("${kind.title} tool active")
}

internal fun Ditto3dDocument.cancelActionTool() {
    if (activeActionTool != null) {
        activeActionTool = null
        announce("Cancelled tool")
    }
}

@Composable
internal fun ActionToolInspectorPane(doc: Ditto3dDocument, tool: ActiveActionTool) {
    InspectorSection(title = tool.kind.title, icon = iconForActionTool(tool.kind)) {
        when (tool.kind) {
            ActionToolKind.VoxelRemesh -> VoxelRemeshFields(doc, tool)
            ActionToolKind.Decimate -> DecimateFields(doc, tool)
            ActionToolKind.CleanUp -> CleanUpFields(doc, tool)
            ActionToolKind.SmoothMesh -> SmoothFields(doc, tool)
            ActionToolKind.Solidify -> SolidifyFields(doc, tool)
            ActionToolKind.Mirror -> MirrorFields(doc, tool)
            ActionToolKind.MeshFilter -> MeshFilterFields(doc, tool)
            ActionToolKind.ClothFilter -> ClothFilterFields(doc, tool)
        }
        ActionToolFooterButtons(doc, tool)
    }
}

@Composable
private fun VoxelRemeshFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Voxel Size", "Target world-space voxel edge length (smaller values create denser topology).") {
        DittoSliderField(
            value = tool.voxelSize,
            range = MIN_VOXEL_SIZE..MAX_VOXEL_SIZE,
            onChange = { v ->
                doc.activeActionTool = tool.copy(voxelSize = v)
                doc.updateBrushPrefs { it.copy(voxelRemeshSize = v) }
            },
            decimals = 3,
            logScale = true,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow("Smooth Passes", "Post-remesh Laplacian relaxation iterations to soften stair-stepping.") {
        DittoSliderField(
            value = tool.voxelSmoothIters.toFloat(),
            range = 0f..MAX_SMOOTH_ITERS.toFloat(),
            onChange = { v -> doc.activeActionTool = tool.copy(voxelSmoothIters = v.toInt().coerceIn(0, MAX_SMOOTH_ITERS)) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DecimateFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Target Ratio", "Percentage of faces to preserve (50% keeps half the polygon count).") {
        DpiPercentSlider(
            value = tool.decimateRatio,
            onChange = { v -> doc.activeActionTool = tool.copy(decimateRatio = v) },
            modifier = Modifier.weight(1f),
            range = MIN_DECIMATE_RATIO.toDouble()..MAX_DECIMATE_RATIO.toDouble(),
        )
    }
    TippedFieldRow("Preserve Borders", "Locks open mesh boundaries and UV seam edges during collapse.") {
        Checkbox(tool.decimatePreserveBorders, onChange = { on ->
            doc.activeActionTool = tool.copy(decimatePreserveBorders = on)
        })
    }
}

@Composable
private fun CleanUpFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Merge Distance", "Welds vertices closer than this distance before cleanup.") {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(tool.cleanMergeByDist, onChange = { on -> doc.activeActionTool = tool.copy(cleanMergeByDist = on) })
            if (tool.cleanMergeByDist) {
                DittoSliderField(
                    value = tool.mergeDistance,
                    range = MIN_MERGE_DIST..MAX_MERGE_DIST,
                    onChange = { v -> doc.activeActionTool = tool.copy(mergeDistance = v) },
                    decimals = 4,
                    logScale = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    TippedFieldRow("Limited Dissolve", "Dissolves coplanar edges below the angle threshold (degrees).") {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(tool.cleanLimitedDissolve, onChange = { on -> doc.activeActionTool = tool.copy(cleanLimitedDissolve = on) })
            if (tool.cleanLimitedDissolve) {
                DittoSliderField(
                    value = tool.limitedDissolveDeg,
                    range = 0.5f..MAX_DISSOLVE_DEG,
                    onChange = { v -> doc.activeActionTool = tool.copy(limitedDissolveDeg = v) },
                    decimals = 1,
                    suffix = "°",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    TippedFieldRow("Delete Loose", "Removes disconnected stray vertices and wire edges.") {
        Checkbox(tool.cleanDeleteLoose, onChange = { on -> doc.activeActionTool = tool.copy(cleanDeleteLoose = on) })
    }
    TippedFieldRow("Fill Holes", "Caps open boundary loops with clean polygon faces.") {
        Checkbox(tool.cleanFillHoles, onChange = { on -> doc.activeActionTool = tool.copy(cleanFillHoles = on) })
    }
    TippedFieldRow("Fix Normals", "Recalculates consistent outward-facing winding and normals.") {
        Checkbox(tool.cleanRecalcNormals, onChange = { on -> doc.activeActionTool = tool.copy(cleanRecalcNormals = on) })
    }
}

@Composable
private fun SmoothFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Factor", "Relaxation strength per iteration.") {
        DpiPercentSlider(
            value = tool.smoothFactor,
            onChange = { v -> doc.activeActionTool = tool.copy(smoothFactor = v) },
            modifier = Modifier.weight(1f),
            range = 0.05..1.0,
        )
    }
    TippedFieldRow("Iterations", "Number of smoothing passes.") {
        DittoSliderField(
            value = tool.smoothIterations.toFloat(),
            range = 1f..MAX_SMOOTH_ITERS.toFloat(),
            onChange = { v -> doc.activeActionTool = tool.copy(smoothIterations = v.toInt().coerceIn(1, MAX_SMOOTH_ITERS)) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SolidifyFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Thickness", "Wall thickness of the generated shell.") {
        DittoSliderField(
            value = tool.solidifyThickness,
            range = MIN_THICKNESS..MAX_THICKNESS,
            onChange = { v -> doc.activeActionTool = tool.copy(solidifyThickness = v) },
            decimals = 3,
            logScale = true,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow("Offset", "Shifts shell inward (-1), centered (0), or outward (+1).") {
        DittoSliderField(
            value = tool.solidifyOffset,
            range = -1f..1f,
            onChange = { v -> doc.activeActionTool = tool.copy(solidifyOffset = v) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MirrorFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Axis", "Axis across which the mesh is mirrored.") {
        DittoPillSegmented(
            selected = tool.mirrorAxis.coerceIn(0, 2),
            options = listOf(0, 1, 2),
            label = { MIRROR_AXES[it] },
            onSelect = { axis -> doc.activeActionTool = tool.copy(mirrorAxis = axis) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow("Bisect First", "Slices off geometry on the negative side before mirroring.") {
        Checkbox(tool.mirrorBisect, onChange = { on -> doc.activeActionTool = tool.copy(mirrorBisect = on) })
    }
    TippedFieldRow("Weld Distance", "Seam merge tolerance along the symmetry plane.") {
        DittoSliderField(
            value = tool.mirrorWeldThreshold,
            range = MIN_MERGE_DIST..MAX_MERGE_DIST,
            onChange = { v -> doc.activeActionTool = tool.copy(mirrorWeldThreshold = v) },
            decimals = 4,
            logScale = true,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MeshFilterFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Type", "Deformation filter applied across all unmasked vertices.") {
        DittoDropdown(
            selected = tool.meshFilterKind,
            options = SculptMeshFilterKind.entries,
            label = { it.localizedLabel() },
            onSelect = { k -> doc.activeActionTool = tool.copy(meshFilterKind = k) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamStrength(), Ditto3dStrings.filterStrengthTip()) {
        DittoSliderField(
            value = tool.meshFilterStrength,
            range = -1f..1f,
            onChange = { v -> doc.activeActionTool = tool.copy(meshFilterStrength = v) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamIterations(), Ditto3dStrings.filterIterationsTip()) {
        DittoSliderField(
            value = tool.meshFilterIterations.toFloat(),
            range = 1f..MAX_FILTER_ITERS.toFloat(),
            onChange = { v -> doc.activeActionTool = tool.copy(meshFilterIterations = v.toInt().coerceIn(1, MAX_FILTER_ITERS)) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ClothFilterFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedFieldRow("Force", "Cloth simulation force applied across all unmasked vertices.") {
        DittoDropdown(
            selected = tool.clothForceKind,
            options = SculptClothForceKind.entries,
            label = { it.localizedLabel() },
            onSelect = { f -> doc.activeActionTool = tool.copy(clothForceKind = f) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamStrength(), Ditto3dStrings.filterStrengthTip()) {
        DittoSliderField(
            value = tool.clothStrength,
            range = -1f..1f,
            onChange = { v -> doc.activeActionTool = tool.copy(clothStrength = v) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.clothSubstepsLabel(), Ditto3dStrings.clothSubstepsTip()) {
        DittoSliderField(
            value = tool.clothSubsteps.toFloat(),
            range = 1f..MAX_CLOTH_SUBSTEPS.toFloat(),
            onChange = { v -> doc.activeActionTool = tool.copy(clothSubsteps = v.toInt().coerceIn(1, MAX_CLOTH_SUBSTEPS)) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ActionToolFooterButtons(doc: Ditto3dDocument, tool: ActiveActionTool) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button("Cancel") { doc.cancelActionTool() }
            Button("Apply", primary = true) { applyActiveActionTool(doc, tool) }
        }
    }
}

internal fun applyActiveActionTool(doc: Ditto3dDocument, tool: ActiveActionTool) {
    val id = doc.state.activeObjectId
    if (id != null) {
        doc.editGeometry(id, tool.kind.title) {
            when (tool.kind) {
                ActionToolKind.VoxelRemesh -> remesh(id, tool.voxelSize, tool.voxelSmoothIters)
                ActionToolKind.Decimate -> decimate(id, tool.decimateRatio, tool.decimatePreserveBorders)
                ActionToolKind.CleanUp -> meshTools.cleanMesh(
                    id,
                    MeshCleanup(
                        mergeDistance = tool.mergeDistance.takeIf { tool.cleanMergeByDist },
                        deleteLoose = tool.cleanDeleteLoose,
                        fillHoles = tool.cleanFillHoles,
                        dissolveAngle = (tool.limitedDissolveDeg * kotlin.math.PI / 180.0).toFloat().takeIf { tool.cleanLimitedDissolve },
                        recalculateNormals = tool.cleanRecalcNormals,
                    ),
                )
                ActionToolKind.SmoothMesh -> smooth(id, tool.smoothFactor, tool.smoothIterations)
                ActionToolKind.Solidify -> solidify(id, tool.solidifyThickness, tool.solidifyOffset)
                ActionToolKind.Mirror -> mirror(id, tool.mirrorAxis, tool.mirrorBisect, tool.mirrorWeldThreshold)
                ActionToolKind.MeshFilter -> multires.applyMeshFilter(
                    id,
                    tool.meshFilterKind.code,
                    tool.meshFilterStrength,
                    tool.meshFilterIterations,
                )
                ActionToolKind.ClothFilter -> filters.applyClothFilter(
                    id,
                    tool.clothForceKind.code,
                    tool.clothStrength,
                    tool.clothSubsteps,
                )
            }
        }
    }
    doc.activeActionTool = null
}

private fun iconForActionTool(kind: ActionToolKind): ImageVector = when (kind) {
    ActionToolKind.VoxelRemesh -> Ditto3dActionIcons.voxelRemesh
    ActionToolKind.Decimate -> Icons.Filter
    ActionToolKind.CleanUp -> Icons.Tools
    ActionToolKind.SmoothMesh -> Icons.Raise
    ActionToolKind.Solidify -> Icons.Layers
    ActionToolKind.Mirror -> Ditto3dActionIcons.symmetry
    ActionToolKind.MeshFilter -> Icons.Filter
    ActionToolKind.ClothFilter -> Icons.Filter
}

private val MIRROR_AXES = listOf("X", "Y", "Z")
private const val MIN_VOXEL_SIZE = 0.005f
private const val MAX_VOXEL_SIZE = 0.50f
private const val MAX_SMOOTH_ITERS = 20
private const val MAX_FILTER_ITERS = 12
private const val MAX_CLOTH_SUBSTEPS = 16
private const val MIN_DECIMATE_RATIO = 0.05f
private const val MAX_DECIMATE_RATIO = 0.95f
private const val MIN_MERGE_DIST = 0.0001f
private const val MAX_MERGE_DIST = 0.1f
private const val MAX_DISSOLVE_DEG = 60f
private const val MIN_THICKNESS = 0.002f
private const val MAX_THICKNESS = 1.0f
