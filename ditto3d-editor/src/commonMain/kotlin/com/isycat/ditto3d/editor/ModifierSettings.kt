package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Axis
import com.isycat.compose.ditto.AxisChoice
import com.isycat.compose.ditto.AxisField
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.Part
import com.isycat.compose.ditto.PropertyRow
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer

private const val MAX_SHRINKWRAP_OFFSET = 0.25f
private const val MAX_SUBDIV_LEVELS = 4
private const val MAX_SMOOTH_PASSES = 20
private const val MAX_BEVEL_SEGMENTS = 8
private const val MAX_ARRAY_COUNT = 32
private const val MAX_VOXEL_SMOOTH = 8
private const val MIN_SCREW_STEPS = 3
private const val MAX_SCREW_STEPS = 64
private const val MIN_MOD_THICKNESS = 0.002f
private const val MAX_MOD_THICKNESS = 1.0f
private const val MIN_MOD_VOXEL = 0.01f
private const val MAX_MOD_VOXEL = 0.5f
private const val MIN_MOD_RATIO = 0.05f
private const val MAX_MOD_RATIO = 0.95f
private const val MIN_MOD_BEVEL = 0.002f
private const val MAX_MOD_BEVEL = 0.5f
private const val MAX_MOD_WELD = 0.25f
private const val MAX_ARRAY_OFFSET = 10f
private const val MAX_ARRAY_JITTER = 2f
private const val MAX_DISPLACE = 1f
private const val MAX_DEFORM = 3.14f
private const val MAX_SCREW_ANGLE = 720f
private const val MAX_SCREW_OFFSET = 5f
private const val MAX_DIHEDRAL_ANGLE = 180f
private const val LAST_BENDING_DEFORM = 1

/** What a row of settings needs: the modifier as it is, how lengths read, and how to change it. */
private class ModifierRows(
    val mod: ObjectModifierItem,
    val length: SceneLength,
    val set: ((ObjectModifierItem) -> ObjectModifierItem) -> Unit,
) {
    /** The settings that a new one of its kind has. */
    val usual = ObjectModifierItem(uid = 0, kind = mod.kind, axis = mod.kind.usualAxis)
}

/** The settings of the picked modifier. Done keeps them, since Apply makes the modifier part of the mesh. */
@Composable
internal fun ModifierPanel(doc: Ditto3dDocument, edit: ModifierEdit, mod: ObjectModifierItem) {
    OneOffPanel(
        title = mod.kind.localizedLabel(),
        onMain = doc::confirmEditTool,
        onCancel = doc::cancelEditTool,
        modifier = Modifier.keepsPointer(),
        main = Ditto.words.done,
    ) {
        val rows = ModifierRows(mod, doc.sceneLength()) { change -> doc.updateObjectModifier(edit.meshId, edit.uid, transform = change) }
        when (mod.kind) {
            ObjectModifierKind.Subdivision -> rows.SubdivisionRows()
            ObjectModifierKind.Mirror -> rows.MirrorRows()
            ObjectModifierKind.Solidify -> rows.SolidifyRows()
            ObjectModifierKind.Bevel -> rows.BevelRows()
            ObjectModifierKind.Array -> rows.ArrayRows()
            ObjectModifierKind.Displace -> rows.DisplaceRows()
            ObjectModifierKind.Smooth -> rows.SmoothRows()
            ObjectModifierKind.Decimate -> rows.DecimateRows()
            ObjectModifierKind.VoxelRemesh -> rows.VoxelRemeshRows()
            ObjectModifierKind.SmoothByAngle, ObjectModifierKind.EdgeSplit -> rows.DihedralAngleRow()
            ObjectModifierKind.WeightedNormal -> rows.WeightedNormalRows()
            ObjectModifierKind.SimpleDeform -> rows.SimpleDeformRows()
            ObjectModifierKind.Weld -> rows.WeldRow()
            ObjectModifierKind.Triangulate -> rows.TriangulateRows()
            ObjectModifierKind.Screw -> rows.ScrewRows()
            ObjectModifierKind.Shrinkwrap -> rows.ShrinkwrapRows(doc.otherMeshes(edit.meshId))
        }
    }
}

/** The meshes of the scene but for [meshId], as something to choose from. */
internal fun SceneEditorDocument.otherMeshes(meshId: Long): List<Option<Long>> =
    state.order.mapNotNull(state::objectById).filter { it.isMesh && it.id != meshId }.map { Option(it.id, it.name) }

@Composable
private fun ModifierRows.SubdivisionRows() = CountRow(
    name = Ditto3dStrings.modParamLevels(),
    value = mod.subdivLevels,
    range = 1..MAX_SUBDIV_LEVELS,
    onChange = { v -> set { it.copy(subdivLevels = v) } },
    tip = Ditto3dStrings.modParamLevelsTip(),
    default = usual.subdivLevels,
)

@Composable
private fun ModifierRows.MirrorRows() {
    AxisRow()
    TippedSwitchRow(
        name = Ditto3dStrings.modParamBisect(),
        on = mod.mirrorBisect,
        onChange = { on -> set { it.copy(mirrorBisect = on) } },
        tip = Ditto3dStrings.modParamBisectTip(),
        default = usual.mirrorBisect,
    )
    WeldRow()
}

@Composable
private fun ModifierRows.SolidifyRows() {
    LengthRow(
        name = Ditto3dStrings.modParamThickness(),
        tip = Ditto3dStrings.modParamThicknessTip(),
        meters = mod.thickness,
        onChange = { v -> set { it.copy(thickness = v) } },
        range = MIN_MOD_THICKNESS..MAX_MOD_THICKNESS,
        length = length,
        default = usual.thickness,
    )
    NumberRow(
        name = Ditto3dStrings.modParamOffset(),
        value = mod.offset,
        range = -1f..1f,
        onSet = { v -> set { it.copy(offset = v) } },
        reading = Reading.Percent,
        tip = Ditto3dStrings.modParamOffsetTip(),
        default = usual.offset,
    )
}

@Composable
private fun ModifierRows.BevelRows() {
    LengthRow(
        name = Ditto3dStrings.modParamWidth(),
        tip = Ditto3dStrings.modParamWidthTip(),
        meters = mod.bevelWidth,
        onChange = { v -> set { it.copy(bevelWidth = v) } },
        range = MIN_MOD_BEVEL..MAX_MOD_BEVEL,
        length = length,
        default = usual.bevelWidth,
    )
    CountRow(
        name = Ditto3dStrings.modParamSegments(),
        value = mod.bevelSegments,
        range = 1..MAX_BEVEL_SEGMENTS,
        onChange = { v -> set { it.copy(bevelSegments = v) } },
        tip = Ditto3dStrings.modParamSegmentsTip(),
        default = usual.bevelSegments,
    )
    NumberRow(
        name = Ditto3dStrings.modParamProfile(),
        value = mod.bevelProfile,
        range = 0f..1f,
        onSet = { v -> set { it.copy(bevelProfile = v) } },
        reading = Reading.Percent,
        tip = Ditto3dStrings.modParamProfileTip(),
        default = usual.bevelProfile,
    )
    DihedralAngleRow()
    TippedSwitchRow(
        name = Ditto3dStrings.modParamClamp(),
        on = mod.bevelClampOverlap,
        onChange = { on -> set { it.copy(bevelClampOverlap = on) } },
        tip = Ditto3dStrings.modParamClampTip(),
        default = usual.bevelClampOverlap,
    )
}

@Composable
private fun ModifierRows.ArrayRows() {
    CountRow(
        name = Ditto3dStrings.modParamCount(),
        value = mod.arrayCount,
        range = 1..MAX_ARRAY_COUNT,
        onChange = { v -> set { it.copy(arrayCount = v) } },
        tip = Ditto3dStrings.modParamCountTip(),
        default = usual.arrayCount,
    )
    TippedSwitchRow(
        name = Ditto3dStrings.modParamCircular(),
        on = mod.arrayCircular,
        onChange = { on -> set { it.copy(arrayCircular = on) } },
        tip = Ditto3dStrings.modParamCircularTip(),
        default = usual.arrayCircular,
    )
    if (mod.arrayCircular) {
        AxisRow()
        SweepAngleRow(FULL_CIRCLE_DEG)
    } else {
        ArrayOffsetField()
    }
    NumberRow(
        name = Ditto3dStrings.modParamRandomize(),
        value = mod.arrayRandomize,
        range = 0f..MAX_ARRAY_JITTER,
        onSet = { v -> set { it.copy(arrayRandomize = v) } },
        reading = length.reading,
        tip = Ditto3dStrings.modParamRandomizeTip(),
        default = usual.arrayRandomize,
    )
}

@Composable
private fun ModifierRows.ArrayOffsetField() {
    val reading = length.reading
    val limits = Limits(reading.shown(-MAX_ARRAY_OFFSET), reading.shown(MAX_ARRAY_OFFSET), fills = false)
    fun part(value: Float, change: ObjectModifierItem.(Float) -> ObjectModifierItem): Part {
        val keep = { shown: Double -> set { it.change(reading.kept(shown)) } }
        return Part(reading.shown(value), keep, keep, limits = limits)
    }
    AxisField(
        name = Ditto3dStrings.modParamOffset(),
        x = part(mod.arrayOffsetX) { copy(arrayOffsetX = it) },
        y = part(mod.arrayOffsetY) { copy(arrayOffsetY = it) },
        z = part(mod.arrayOffsetZ) { copy(arrayOffsetZ = it) },
        unit = reading.unit,
        step = reading.step,
        decimals = reading.decimals,
    )
}

@Composable
private fun ModifierRows.DisplaceRows() = NumberRow(
    name = Ditto3dStrings.modParamStrength(),
    value = mod.displaceStrength,
    range = -MAX_DISPLACE..MAX_DISPLACE,
    onSet = { v -> set { it.copy(displaceStrength = v) } },
    reading = length.fineReading,
    tip = Ditto3dStrings.modParamStrengthTip(),
    default = usual.displaceStrength,
)

@Composable
private fun ModifierRows.SmoothRows() {
    NumberRow(
        name = Ditto3dStrings.modParamFactor(),
        value = mod.smoothFactor,
        range = MIN_MOD_RATIO..1f,
        onSet = { v -> set { it.copy(smoothFactor = v) } },
        reading = Reading.Percent,
        tip = Ditto3dStrings.modParamFactorTip(),
        default = usual.smoothFactor,
    )
    CountRow(
        name = Ditto3dStrings.modParamIterations(),
        value = mod.smoothIterations,
        range = 1..MAX_SMOOTH_PASSES,
        onChange = { v -> set { it.copy(smoothIterations = v) } },
        tip = Ditto3dStrings.modParamIterationsTip(),
        default = usual.smoothIterations,
    )
}

@Composable
private fun ModifierRows.DecimateRows() {
    NumberRow(
        name = Ditto3dStrings.modParamRatio(),
        value = mod.decimateRatio,
        range = MIN_MOD_RATIO..MAX_MOD_RATIO,
        onSet = { v -> set { it.copy(decimateRatio = v) } },
        reading = Reading.Percent,
        tip = Ditto3dStrings.modParamRatioTip(),
        default = usual.decimateRatio,
    )
    TippedSwitchRow(
        name = Ditto3dStrings.modParamBoundaries(),
        on = mod.preserveBoundaries,
        onChange = { on -> set { it.copy(preserveBoundaries = on) } },
        tip = Ditto3dStrings.modParamBoundariesTip(),
        default = usual.preserveBoundaries,
    )
}

@Composable
private fun ModifierRows.VoxelRemeshRows() {
    LengthRow(
        name = Ditto3dStrings.modParamVoxelSize(),
        tip = Ditto3dStrings.modParamVoxelSizeTip(),
        meters = mod.voxelSize,
        onChange = { v -> set { it.copy(voxelSize = v) } },
        range = MIN_MOD_VOXEL..MAX_MOD_VOXEL,
        length = length,
        default = usual.voxelSize,
    )
    CountRow(
        name = Ditto3dStrings.modParamIterations(),
        value = mod.voxelSmoothIters,
        range = 0..MAX_VOXEL_SMOOTH,
        onChange = { v -> set { it.copy(voxelSmoothIters = v) } },
        tip = Ditto3dStrings.modParamIterationsTip(),
        default = usual.voxelSmoothIters,
    )
}

@Composable
private fun ModifierRows.WeightedNormalRows() = TippedSwitchRow(
    name = Ditto3dStrings.modParamKeepSharp(),
    on = mod.keepSharp,
    onChange = { on -> set { it.copy(keepSharp = on) } },
    tip = Ditto3dStrings.modParamKeepSharpTip(),
    default = usual.keepSharp,
)

@Composable
private fun ModifierRows.SimpleDeformRows() {
    val modes = listOf(
        Ditto3dStrings.modDeformTwist(),
        Ditto3dStrings.modDeformBend(),
        Ditto3dStrings.modDeformTaper(),
        Ditto3dStrings.modDeformStretch(),
    )
    SelectRow(
        name = Ditto3dStrings.modParamMode(),
        options = modes.mapIndexed { mode, name -> Option(mode, name) },
        chosen = mod.deformMode.coerceIn(modes.indices),
        onChoose = { mode -> set { it.copy(deformMode = mode) } },
        tip = Ditto3dStrings.modParamModeTip(),
        default = usual.deformMode,
    )
    AxisRow()
    NumberRow(
        name = Ditto3dStrings.modParamFactor(),
        value = mod.deformFactor,
        range = -MAX_DEFORM..MAX_DEFORM,
        onSet = { v -> set { it.copy(deformFactor = v) } },
        // A twist and a bend turn by an angle, while a taper and a stretch are shares.
        reading = if (mod.deformMode <= LAST_BENDING_DEFORM) Reading.Radians else Reading.Percent,
        tip = Ditto3dStrings.modParamFactorTip(),
        default = usual.deformFactor,
    )
}

@Composable
private fun ModifierRows.TriangulateRows() {
    val modes = listOf(Ditto3dStrings.modTriFixed(), Ditto3dStrings.modTriClip(), Ditto3dStrings.modTriBeauty())
    ChoiceRow(
        name = Ditto3dStrings.modParamMode(),
        choices = modes.mapIndexed { mode, name -> Choice(mode, name) },
        chosen = mod.triangulateMethod.coerceIn(modes.indices),
        onChoose = { mode -> set { it.copy(triangulateMethod = mode) } },
        tip = Ditto3dStrings.modParamModeTip(),
        default = usual.triangulateMethod,
    )
}

@Composable
private fun ModifierRows.ScrewRows() {
    AxisRow()
    SweepAngleRow(MAX_SCREW_ANGLE)
    NumberRow(
        name = Ditto3dStrings.modParamScrewOffset(),
        value = mod.screwOffset,
        range = -MAX_SCREW_OFFSET..MAX_SCREW_OFFSET,
        onSet = { v -> set { it.copy(screwOffset = v) } },
        reading = length.reading,
        tip = Ditto3dStrings.modParamScrewOffsetTip(),
        default = usual.screwOffset,
    )
    CountRow(
        name = Ditto3dStrings.modParamSteps(),
        value = mod.screwSteps,
        range = MIN_SCREW_STEPS..MAX_SCREW_STEPS,
        onChange = { v -> set { it.copy(screwSteps = v) } },
        tip = Ditto3dStrings.modParamStepsTip(),
        default = usual.screwSteps,
    )
}

@Composable
private fun ModifierRows.ShrinkwrapRows(targets: List<Option<Long>>) {
    SelectRow(
        name = Ditto3dStrings.modParamTarget(),
        options = listOf(Option(0L, Ditto3dStrings.modTargetNone())) + targets,
        chosen = mod.shrinkwrapTargetId.takeIf { id -> targets.any { it.value == id } } ?: 0L,
        onChoose = { id -> set { it.copy(shrinkwrapTargetId = id) } },
        tip = Ditto3dStrings.modParamTargetTip(),
    )
    val modes = listOf(Ditto3dStrings.modShrinkwrapNearest(), Ditto3dStrings.modShrinkwrapProject())
    SelectRow(
        name = Ditto3dStrings.modParamMode(),
        options = modes.mapIndexed { mode, name -> Option(mode, name) },
        chosen = mod.shrinkwrapMode.coerceIn(modes.indices),
        onChoose = { mode -> set { it.copy(shrinkwrapMode = mode) } },
        tip = Ditto3dStrings.modParamModeTip(),
        default = usual.shrinkwrapMode,
    )
    NumberRow(
        name = Ditto3dStrings.modParamOffset(),
        value = mod.shrinkwrapOffset,
        range = -MAX_SHRINKWRAP_OFFSET..MAX_SHRINKWRAP_OFFSET,
        onSet = { v -> set { it.copy(shrinkwrapOffset = v) } },
        reading = length.fineReading,
        tip = Ditto3dStrings.modParamShrinkwrapOffsetTip(),
        default = usual.shrinkwrapOffset,
    )
}

@Composable
private fun ModifierRows.WeldRow() = NumberRow(
    name = Ditto3dStrings.modParamWeld(),
    value = mod.weldThreshold,
    range = 0f..MAX_MOD_WELD,
    onSet = { v -> set { it.copy(weldThreshold = v) } },
    reading = length.fineReading,
    tip = Ditto3dStrings.modParamWeldTip(),
    default = usual.weldThreshold,
)

/** The angle between two faces from which an edge counts. */
@Composable
private fun ModifierRows.DihedralAngleRow() = NumberRow(
    name = Ditto3dStrings.modParamAngle(),
    value = mod.angleDegrees,
    range = 0f..MAX_DIHEDRAL_ANGLE,
    onSet = { v -> set { it.copy(angleDegrees = v) } },
    reading = Reading.Degrees,
    tip = Ditto3dStrings.modParamAngleTip(),
    default = usual.angleDegrees,
)

/** How far the copies go round the axis. */
@Composable
private fun ModifierRows.SweepAngleRow(most: Float) = NumberRow(
    name = Ditto3dStrings.modParamAngle(),
    value = mod.arrayAngleDeg,
    range = 1f..most,
    onSet = { v -> set { it.copy(arrayAngleDeg = v) } },
    reading = Reading.Degrees,
    tip = Ditto3dStrings.modParamAngleTip(),
    default = usual.arrayAngleDeg,
)

@Composable
private fun ModifierRows.AxisRow() = PropertyRow(
    Ditto3dStrings.modParamAxis(),
    tip = Ditto3dStrings.modParamAxisTip(),
    changed = changedFrom(mod.axis, usual.axis),
    onBack = { set { it.copy(axis = usual.axis) } },
) {
    AxisChoice(
        chosen = Axis.entries[mod.axis.coerceIn(Axis.entries.indices)],
        onChoose = { axis -> set { it.copy(axis = axis.ordinal) } },
        modifier = Modifier.weight(1f),
        fill = true,
    )
}
