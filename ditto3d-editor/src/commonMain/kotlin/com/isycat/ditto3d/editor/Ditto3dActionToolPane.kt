package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Axis
import com.isycat.compose.ditto.AxisChoice
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SelectField
import com.isycat.ditto3d.core.MeshCleanup
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer
import kotlin.math.PI

/** Opens the panel of a mesh tool on the active mesh, which shows the result at once. The tool that is open already is applied. */
internal fun Ditto3dDocument.openActionTool(kind: ActionToolKind, setUp: (ActiveActionTool) -> ActiveActionTool = { it }) {
    val mesh = operationTarget(state.activeObjectId) ?: return
    val before = activeActionTool
    val tool = setUp(
        ActiveActionTool(
            kind = kind,
            voxelSize = voxelSizeFor(mesh.id),
        ),
    )
    closeOpenTools()
    // The same tool chosen again puts it away.
    if (before != null && before.isSameAs(tool)) return
    liveOperation = LiveOperation(this, mesh.id)
    setActionTool(tool)
}

private fun ActiveActionTool.isSameAs(other: ActiveActionTool): Boolean = kind == other.kind && when (kind) {
    ActionToolKind.MeshFilter -> meshFilterKind == other.meshFilterKind
    ActionToolKind.ClothFilter -> clothForceKind == other.clothForceKind
    else -> true
}

/** Sets the open mesh tool, and shows what it does so. */
internal fun Ditto3dDocument.setActionTool(tool: ActiveActionTool) {
    activeActionTool = tool
    liveOperation?.let { it.show(resultOf(tool, it.meshId)) }
}

/** Keeps the result of the open mesh tool, and closes its panel. */
internal fun Ditto3dDocument.applyActionTool() {
    if (activeActionTool == null) return
    activeActionTool = null
    liveOperation?.keep()
}

internal fun Ditto3dDocument.cancelActionTool() {
    if (activeActionTool == null) return
    activeActionTool = null
    liveOperation?.cancel()
}

/** The mesh tool that is open, whose settings are answered with Apply or Cancel. */
@Composable
internal fun ActionToolPanel(doc: Ditto3dDocument, tool: ActiveActionTool) {
    OneOffPanel(
        title = tool.kind.title,
        onMain = doc::applyActionTool,
        onCancel = doc::cancelActionTool,
        modifier = Modifier.keepsPointer(),
    ) {
        ActionToolRows(doc, tool)
    }
}

@Composable
private fun ActionToolRows(doc: Ditto3dDocument, tool: ActiveActionTool) {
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
}

@Composable
private fun VoxelRemeshFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    LengthRow(
        name = "Voxel size",
        tip = "Target world-space voxel edge length (smaller values create denser topology).",
        meters = tool.voxelSize,
        onChange = { v ->
            doc.setActionTool(tool.copy(voxelSize = v))
            doc.updateBrushPrefs { it.copy(voxelRemeshSize = v) }
        },
        range = doc.liveOperation?.meshId.let(doc::voxelSizes),
        length = doc.sceneLength(),
    )
    CountRow(
        name = "Smooth passes",
        tip = "Post-remesh Laplacian relaxation iterations to soften stair-stepping.",
        value = tool.voxelSmoothIters,
        onChange = { v -> doc.setActionTool(tool.copy(voxelSmoothIters = v)) },
        range = 0..MAX_SMOOTH_ITERS,
    )
}

@Composable
private fun DecimateFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    PercentRow(
        name = "Target ratio",
        tip = "Percentage of faces to preserve (50% keeps half the polygon count).",
        value = tool.decimateRatio,
        onChange = { v -> doc.setActionTool(tool.copy(decimateRatio = v)) },
        range = DECIMATE_RATIOS,
    )
    TippedSwitchRow(
        name = "Preserve borders",
        tip = "Locks open mesh boundaries and UV seam edges during collapse.",
        on = tool.decimatePreserveBorders,
        onChange = { on -> doc.setActionTool(tool.copy(decimatePreserveBorders = on)) },
    )
}

@Composable
private fun CleanUpFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    TippedSwitchRow(
        name = Ditto3dStrings.cleanMergeByDistance(),
        tip = "Welds vertices closer than this distance before cleanup.",
        on = tool.cleanMergeByDist,
        onChange = { on -> doc.setActionTool(tool.copy(cleanMergeByDist = on)) },
    )
    if (tool.cleanMergeByDist) {
        LengthRow(
            name = "Merge distance",
            tip = "Welds vertices closer than this distance before cleanup.",
            meters = tool.mergeDistance,
            onChange = { v -> doc.setActionTool(tool.copy(mergeDistance = v)) },
            range = MERGE_DISTANCES,
            length = doc.sceneLength(),
        )
    }
    TippedSwitchRow(
        name = "Limited dissolve",
        tip = "Dissolves coplanar edges below the angle threshold (degrees).",
        on = tool.cleanLimitedDissolve,
        onChange = { on -> doc.setActionTool(tool.copy(cleanLimitedDissolve = on)) },
    )
    if (tool.cleanLimitedDissolve) {
        val name = Ditto3dStrings.cleanDissolveAngle()
        val set = { v: Double -> doc.setActionTool(tool.copy(limitedDissolveDeg = v.toFloat())) }
        PropertyRow(name) {
            NumberField(
                value = tool.limitedDissolveDeg.toDouble(),
                onSet = set,
                name = name,
                modifier = Modifier.weight(1f),
                unit = Measure.Degrees,
                onLive = set,
                limits = DISSOLVE_ANGLES,
                step = 0.5,
                decimals = 1,
            )
        }
    }
    TippedSwitchRow(
        name = "Delete loose",
        tip = "Removes disconnected stray vertices and wire edges.",
        on = tool.cleanDeleteLoose,
        onChange = { on -> doc.setActionTool(tool.copy(cleanDeleteLoose = on)) },
    )
    TippedSwitchRow(
        name = "Fill holes",
        tip = "Caps open boundary loops with clean polygon faces.",
        on = tool.cleanFillHoles,
        onChange = { on -> doc.setActionTool(tool.copy(cleanFillHoles = on)) },
    )
    TippedSwitchRow(
        name = "Fix normals",
        tip = "Recalculates consistent outward-facing winding and normals.",
        on = tool.cleanRecalcNormals,
        onChange = { on -> doc.setActionTool(tool.copy(cleanRecalcNormals = on)) },
    )
}

@Composable
private fun SmoothFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    PercentRow(
        name = "Factor",
        tip = "Relaxation strength per iteration.",
        value = tool.smoothFactor,
        onChange = { v -> doc.setActionTool(tool.copy(smoothFactor = v)) },
        range = 0.05..1.0,
    )
    CountRow(
        name = "Iterations",
        tip = "Number of smoothing passes.",
        value = tool.smoothIterations,
        onChange = { v -> doc.setActionTool(tool.copy(smoothIterations = v)) },
        range = 1..MAX_SMOOTH_ITERS,
    )
}

@Composable
private fun SolidifyFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    LengthRow(
        name = "Thickness",
        tip = "Wall thickness of the generated shell.",
        meters = tool.solidifyThickness,
        onChange = { v -> doc.setActionTool(tool.copy(solidifyThickness = v)) },
        range = MIN_THICKNESS..MAX_THICKNESS,
        length = doc.sceneLength(),
    )
    PercentRow(
        name = "Offset",
        tip = "Shifts shell inward (-100%), centered (0%), or outward (100%).",
        value = tool.solidifyOffset,
        onChange = { v -> doc.setActionTool(tool.copy(solidifyOffset = v)) },
        range = -1.0..1.0,
    )
}

@Composable
private fun MirrorFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    PropertyRow("Axis", tip = "Axis across which the mesh is mirrored.") {
        AxisChoice(
            chosen = Axis.entries[tool.mirrorAxis.coerceIn(0, Axis.entries.lastIndex)],
            onChoose = { axis -> doc.setActionTool(tool.copy(mirrorAxis = axis.ordinal)) },
            modifier = Modifier.weight(1f),
            fill = true,
        )
    }
    TippedSwitchRow(
        name = "Bisect first",
        tip = "Slices off geometry on the negative side before mirroring.",
        on = tool.mirrorBisect,
        onChange = { on -> doc.setActionTool(tool.copy(mirrorBisect = on)) },
    )
    LengthRow(
        name = "Weld distance",
        tip = "Seam merge tolerance along the symmetry plane.",
        meters = tool.mirrorWeldThreshold,
        onChange = { v -> doc.setActionTool(tool.copy(mirrorWeldThreshold = v)) },
        range = MERGE_DISTANCES,
        length = doc.sceneLength(),
    )
}

@Composable
private fun MeshFilterFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    PropertyRow("Type", tip = "Deformation filter applied across all unmasked vertices.") {
        SelectField(
            options = SculptMeshFilterKind.entries.map { Option(it, it.localizedLabel()) },
            chosen = tool.meshFilterKind,
            onChoose = { doc.setActionTool(tool.copy(meshFilterKind = it)) },
            name = "Type",
            modifier = Modifier.weight(1f),
        )
    }
    PercentRow(
        name = Ditto3dStrings.modParamStrength(),
        tip = Ditto3dStrings.filterStrengthTip(),
        value = tool.meshFilterStrength,
        onChange = { v -> doc.setActionTool(tool.copy(meshFilterStrength = v)) },
        range = -1.0..1.0,
    )
    CountRow(
        name = Ditto3dStrings.modParamIterations(),
        tip = Ditto3dStrings.filterIterationsTip(),
        value = tool.meshFilterIterations,
        onChange = { v -> doc.setActionTool(tool.copy(meshFilterIterations = v)) },
        range = 1..MAX_FILTER_ITERS,
    )
}

@Composable
private fun ClothFilterFields(doc: Ditto3dDocument, tool: ActiveActionTool) {
    PropertyRow("Force", tip = "Cloth simulation force applied across all unmasked vertices.") {
        SelectField(
            options = SculptClothForceKind.entries.map { Option(it, it.localizedLabel()) },
            chosen = tool.clothForceKind,
            onChoose = { doc.setActionTool(tool.copy(clothForceKind = it)) },
            name = "Force",
            modifier = Modifier.weight(1f),
        )
    }
    PercentRow(
        name = Ditto3dStrings.modParamStrength(),
        tip = Ditto3dStrings.filterStrengthTip(),
        value = tool.clothStrength,
        onChange = { v -> doc.setActionTool(tool.copy(clothStrength = v)) },
        range = -1.0..1.0,
    )
    CountRow(
        name = Ditto3dStrings.clothSubstepsLabel(),
        tip = Ditto3dStrings.clothSubstepsTip(),
        value = tool.clothSubsteps,
        onChange = { v -> doc.setActionTool(tool.copy(clothSubsteps = v)) },
        range = 1..MAX_CLOTH_SUBSTEPS,
    )
}

private fun Ditto3dDocument.resultOf(tool: ActiveActionTool, id: Long): OperationResult = if (tool.kind == ActionToolKind.VoxelRemesh) {
    voxelRemeshing(id, tool.kind.title, tool.voxelSize, tool.voxelSmoothIters)
} else {
    OperationResult(tool.kind.title, EditScope.mesh(id)) {
        primitives.apply(tool, id)
        refreshGeometryAfterEdit(id)
        tool.kind.title
    }
}

private suspend fun ScenePrimitives.apply(tool: ActiveActionTool, id: Long) {
    when (tool.kind) {
        ActionToolKind.VoxelRemesh -> Unit
        ActionToolKind.Decimate -> decimate(id, tool.decimateRatio, tool.decimatePreserveBorders)
        ActionToolKind.CleanUp -> meshTools.cleanMesh(id, tool.cleanup())
        ActionToolKind.SmoothMesh -> smooth(id, tool.smoothFactor, tool.smoothIterations)
        ActionToolKind.Solidify -> solidify(id, tool.solidifyThickness, tool.solidifyOffset)
        ActionToolKind.Mirror -> mirror(id, tool.mirrorAxis, tool.mirrorBisect, tool.mirrorWeldThreshold)
        ActionToolKind.MeshFilter ->
            multires.applyMeshFilter(id, tool.meshFilterKind.code, tool.meshFilterStrength, tool.meshFilterIterations)
        ActionToolKind.ClothFilter -> filters.applyClothFilter(id, tool.clothForceKind.code, tool.clothStrength, tool.clothSubsteps)
    }
}

private fun ActiveActionTool.cleanup() = MeshCleanup(
    mergeDistance = mergeDistance.takeIf { cleanMergeByDist },
    deleteLoose = cleanDeleteLoose,
    fillHoles = cleanFillHoles,
    dissolveAngle = (limitedDissolveDeg * PI / 180.0).toFloat().takeIf { cleanLimitedDissolve },
    recalculateNormals = cleanRecalcNormals,
)

private const val FEWEST_VOXELS = 4f
private const val USUAL_VOXELS = 100f
private const val MOST_VOXELS = 1000f

/** The voxel sizes that suit a mesh, by how many go into the diagonal of its bounds. */
private fun Ditto3dDocument.voxelSizes(meshId: Long?): ClosedFloatingPointRange<Float> {
    val across = diagonalOf(meshId)
    return across / MOST_VOXELS..across / FEWEST_VOXELS
}

private fun Ditto3dDocument.diagonalOf(meshId: Long?): Float =
    meshId?.let(state::objectById)?.bounds?.size?.length()?.takeIf { it.isFinite() && it > 0f } ?: 1f

/** The voxel size that was set last, or a hundredth of the mesh where none was or where that does not suit it. */
internal fun Ditto3dDocument.voxelSizeFor(meshId: Long): Float =
    state.brushPrefs.voxelRemeshSize?.takeIf { it in voxelSizes(meshId) } ?: (diagonalOf(meshId) / USUAL_VOXELS)
private const val MAX_SMOOTH_ITERS = 20
private const val MAX_FILTER_ITERS = 12
private const val MAX_CLOTH_SUBSTEPS = 16
private const val MIN_THICKNESS = 0.002f
private const val MAX_THICKNESS = 1.0f
private val DECIMATE_RATIOS = 0.05..0.95
private val MERGE_DISTANCES = 0.0001f..0.1f
private val DISSOLVE_ANGLES = Limits(0.5, 60.0)
