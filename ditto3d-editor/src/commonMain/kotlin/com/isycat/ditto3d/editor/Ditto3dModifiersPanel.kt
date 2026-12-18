package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.canvasPointerDrag
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import kotlin.math.abs
import kotlin.math.roundToInt

private val MOD_AXIS_LABELS = listOf("X", "Y", "Z")
private val MOD_AXIS_OPTIONS = listOf(0, 1, 2)
private val MOD_DEFORM_OPTIONS = listOf(0, 1, 2, 3)
private val MOD_TRI_OPTIONS = listOf(0, 1, 2)
private val MOD_SHRINKWRAP_MODES = listOf(0, 1)
private const val MAX_SHRINKWRAP_OFFSET = 0.25f
private const val MOD_CARD_CORNER = 5
private const val MOD_DRAG_SLOP_PX = 4f
private const val MOD_DRAG_Z = 4f
private const val MOD_DRAG_ALPHA = 0.85f
private const val MOD_CARD_EST_PITCH_DP = 54
private const val MAX_SUBDIV_LEVELS = 4
private const val MAX_SMOOTH_PASSES = 20
private const val MAX_BEVEL_SEGMENTS = 8
private const val MAX_ARRAY_COUNT = 32
private const val MAX_VOXEL_SMOOTH = 8
private const val MAX_SCREW_STEPS = 64
private const val MIN_MOD_THICKNESS = 0.002f
private const val MAX_MOD_THICKNESS = 1.0f
private const val MIN_MOD_VOXEL = 0.01f
private const val MAX_MOD_VOXEL = 0.5f
private const val MIN_MOD_DECIMATE = 0.05
private const val MAX_MOD_DECIMATE = 0.95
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
private const val MIN_SCREW_STEPS = 3

private data class ModifierCardDrag(
    val isDragging: Boolean,
    val translationY: Float,
    val onStart: () -> Unit,
    val onOffsetY: (Float) -> Unit,
    val onEnd: () -> Unit,
)

@Composable
internal fun ObjectModifiersSection(doc: SceneEditorDocument, meshId: Long) {
    val colors = LocalColors.current
    val items = doc.objectModifiers[meshId].orEmpty()
    var addMenuOpen by remember { mutableStateOf(false) }
    val pitchPx = with(LocalDensity.current) { MOD_CARD_EST_PITCH_DP.dp.toPx() }
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragTarget by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    InspectorSection(title = Ditto3dStrings.modSection(), icon = Icons.Tools) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.weight(1f)) {
                Button(Ditto3dStrings.modAdd(), modifier = Modifier.fillMaxWidth()) { addMenuOpen = true }
                if (addMenuOpen) {
                    ActionBarPopupMenu(
                        onDismiss = { addMenuOpen = false },
                        preferAbove = false,
                        items = ObjectModifierKind.entries.map { kind ->
                            MenuItem(kind.localizedLabel()) { doc.addObjectModifier(meshId, kind) }
                        },
                    )
                }
            }
            if (items.size > 1) {
                Button(Ditto3dStrings.modApplyAll()) { doc.applyAllObjectModifiers(meshId) }
            }
        }
        for ((index, mod) in items.withIndex()) {
            val isDragging = dragFrom == index
            if (dragFrom >= 0 && dragTarget == index && dragFrom > index) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(colors.accent, RoundedCornerShape(1.dp)))
            }
            ModifierCard(
                doc = doc,
                meshId = meshId,
                mod = mod,
                canMoveUp = index > 0,
                canMoveDown = index < items.lastIndex,
                drag = ModifierCardDrag(
                    isDragging = isDragging,
                    translationY = if (isDragging) dragOffsetY else 0f,
                    onStart = {
                        dragFrom = index
                        dragTarget = index
                        dragOffsetY = 0f
                    },
                    onOffsetY = { totalDy ->
                        dragOffsetY = totalDy
                        dragTarget = (index + (totalDy / pitchPx).roundToInt()).coerceIn(0, items.lastIndex)
                    },
                    onEnd = {
                        val from = dragFrom
                        val to = dragTarget
                        dragFrom = -1
                        dragTarget = -1
                        dragOffsetY = 0f
                        if (from >= 0 && to >= 0 && from != to) {
                            doc.moveObjectModifierTo(meshId, from, to)
                        }
                    },
                ),
            )
            if (dragFrom >= 0 && dragTarget == index && dragFrom < index) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(colors.accent, RoundedCornerShape(1.dp)))
            }
        }
    }
}

@Composable
private fun ModifierCard(
    doc: SceneEditorDocument,
    meshId: Long,
    mod: ObjectModifierItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    drag: ModifierCardDrag,
) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(MOD_CARD_CORNER.dp)
    var headerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var pressRootY by remember { mutableFloatStateOf(0f) }
    var dragged by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (drag.isDragging) MOD_DRAG_Z else 0f)
            .graphicsLayer {
                translationY = drag.translationY
                alpha = if (drag.isDragging) MOD_DRAG_ALPHA else 1f
            }
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().onGloballyPositioned { headerCoords = it },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                icon = if (mod.enabled) Icons.Eye else Icons.EyeOff,
                tooltip = if (mod.enabled) Ditto3dStrings.modHide() else Ditto3dStrings.modShow(),
                tint = if (mod.enabled) colors.textSecondary else colors.textDisabled,
                size = 18.dp,
                iconSize = 11.dp,
            ) { doc.toggleObjectModifier(meshId, mod.uid) }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .canvasPointerDrag(
                        onPress = { s ->
                            pressRootY = headerCoords?.localToRoot(Offset(s.x, s.y))?.y ?: s.y
                            dragged = false
                        },
                        onDrag = { s ->
                            val rootY = headerCoords?.localToRoot(Offset(s.x, s.y))?.y ?: s.y
                            val totalDy = rootY - pressRootY
                            if (!dragged && abs(totalDy) > MOD_DRAG_SLOP_PX) {
                                dragged = true
                                drag.onStart()
                            }
                            if (dragged) drag.onOffsetY(totalDy)
                        },
                        onRelease = {
                            if (dragged) {
                                dragged = false
                                drag.onEnd()
                            } else {
                                doc.updateObjectModifier(meshId, mod.uid, syncKernel = false) {
                                    it.copy(collapsed = !it.collapsed)
                                }
                            }
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    if (mod.collapsed) Icons.ChevronRight else Icons.ChevronDown,
                    size = 10.dp,
                    tint = colors.textMuted,
                )
                Label(
                    mod.kind.localizedLabel(),
                    style = LocalType.current.small,
                    color = if (mod.enabled) colors.text else colors.textDisabled,
                )
            }
            if (canMoveUp) {
                IconButton(Icons.Raise, Ditto3dStrings.modMoveUp(), size = 18.dp, iconSize = 10.dp) {
                    doc.moveObjectModifier(meshId, mod.uid, -1)
                }
            }
            if (canMoveDown) {
                IconButton(Icons.ChevronDown, Ditto3dStrings.modMoveDown(), size = 18.dp, iconSize = 10.dp) {
                    doc.moveObjectModifier(meshId, mod.uid, 1)
                }
            }
            IconButton(Icons.Check, Ditto3dStrings.modApply(), size = 18.dp, iconSize = 10.dp) {
                doc.applyObjectModifier(meshId, mod)
            }
            IconButton(Icons.Close, Ditto3dStrings.modRemove(), size = 18.dp, iconSize = 10.dp) {
                doc.removeObjectModifier(meshId, mod.uid)
            }
        }
        if (!mod.collapsed) {
            ModifierParamRows(doc, meshId, mod)
        }
    }
}

@Composable
private fun ModifierParamRows(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    when (mod.kind) {
        ObjectModifierKind.Subdivision,
        ObjectModifierKind.Solidify,
        ObjectModifierKind.Mirror,
        ObjectModifierKind.Bevel,
        ObjectModifierKind.Array,
        ObjectModifierKind.Screw,
        -> GenerateModifierParams(doc, meshId, mod)
        ObjectModifierKind.Displace,
        ObjectModifierKind.Smooth,
        ObjectModifierKind.Decimate,
        ObjectModifierKind.VoxelRemesh,
        ObjectModifierKind.SimpleDeform,
        -> DeformModifierParams(doc, meshId, mod)
        ObjectModifierKind.Shrinkwrap -> ShrinkwrapModifierParams(doc, meshId, mod)
        ObjectModifierKind.SmoothByAngle,
        ObjectModifierKind.WeightedNormal,
        ObjectModifierKind.Weld,
        ObjectModifierKind.Triangulate,
        ObjectModifierKind.EdgeSplit,
        -> TopologyNormalModifierParams(doc, meshId, mod)
    }
}

@Composable
private fun GenerateModifierParams(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    when (mod.kind) {
        ObjectModifierKind.Subdivision -> TippedFieldRow(Ditto3dStrings.modParamLevels(), Ditto3dStrings.modParamLevelsTip()) {
            DittoSliderField(
                value = mod.subdivLevels.toFloat(),
                range = 1f..MAX_SUBDIV_LEVELS.toFloat(),
                onChange = { v ->
                    doc.updateObjectModifier(meshId, mod.uid) { it.copy(subdivLevels = v.toInt().coerceIn(1, MAX_SUBDIV_LEVELS)) }
                },
                decimals = 0,
                modifier = Modifier.weight(1f),
            )
        }
        ObjectModifierKind.Solidify -> {
            TippedFieldRow(Ditto3dStrings.modParamThickness(), Ditto3dStrings.modParamThicknessTip()) {
                DittoSliderField(
                    value = mod.thickness,
                    range = MIN_MOD_THICKNESS..MAX_MOD_THICKNESS,
                    onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(thickness = v) } },
                    decimals = 3,
                    logScale = true,
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow(Ditto3dStrings.modParamOffset(), Ditto3dStrings.modParamOffsetTip()) {
                DittoSliderField(
                    value = mod.offset,
                    range = -1f..1f,
                    onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(offset = v) } },
                    decimals = 2,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ObjectModifierKind.Mirror -> {
            AxisRow(doc, meshId, mod)
            TippedFieldRow(Ditto3dStrings.modParamBisect(), Ditto3dStrings.modParamBisectTip()) {
                Checkbox(mod.mirrorBisect, onChange = { on -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(mirrorBisect = on) } })
            }
            TippedFieldRow(Ditto3dStrings.modParamWeld(), Ditto3dStrings.modParamWeldTip()) {
                DittoSliderField(
                    value = mod.weldThreshold,
                    range = 0f..MAX_MOD_WELD,
                    onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(weldThreshold = v) } },
                    decimals = 3,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ObjectModifierKind.Bevel -> BevelModifierParams(doc, meshId, mod)
        ObjectModifierKind.Array -> ArrayModifierParams(doc, meshId, mod)
        ObjectModifierKind.Screw -> ScrewModifierParams(doc, meshId, mod)
        else -> Unit
    }
}

@Composable
private fun BevelModifierParams(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    TippedFieldRow(Ditto3dStrings.modParamWidth(), Ditto3dStrings.modParamWidthTip()) {
        DittoSliderField(
            value = mod.bevelWidth,
            range = MIN_MOD_BEVEL..MAX_MOD_BEVEL,
            onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(bevelWidth = v) } },
            decimals = 3,
            logScale = true,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamSegments(), Ditto3dStrings.modParamSegmentsTip()) {
        DittoSliderField(
            value = mod.bevelSegments.toFloat(),
            range = 1f..MAX_BEVEL_SEGMENTS.toFloat(),
            onChange = { v ->
                doc.updateObjectModifier(meshId, mod.uid) { it.copy(bevelSegments = v.toInt().coerceIn(1, MAX_BEVEL_SEGMENTS)) }
            },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamProfile(), Ditto3dStrings.modParamProfileTip()) {
        DittoSliderField(
            value = mod.bevelProfile,
            range = 0f..1f,
            onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(bevelProfile = v) } },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamAngle(), Ditto3dStrings.modParamAngleTip()) {
        DittoSliderField(
            value = mod.angleDegrees,
            range = 0f..MAX_DIHEDRAL_ANGLE,
            onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(angleDegrees = v) } },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamClamp(), Ditto3dStrings.modParamClampTip()) {
        Checkbox(mod.bevelClampOverlap, onChange = { on -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(bevelClampOverlap = on) } })
    }
}

@Composable
private fun ArrayModifierParams(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    TippedFieldRow(Ditto3dStrings.modParamCount(), Ditto3dStrings.modParamCountTip()) {
        DittoSliderField(
            value = mod.arrayCount.toFloat(),
            range = 1f..MAX_ARRAY_COUNT.toFloat(),
            onChange = { v ->
                doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayCount = v.toInt().coerceIn(1, MAX_ARRAY_COUNT)) }
            },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamCircular(), Ditto3dStrings.modParamCircularTip()) {
        Checkbox(mod.arrayCircular, onChange = { on -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayCircular = on) } })
    }
    if (mod.arrayCircular) {
        AxisRow(doc, meshId, mod)
        TippedFieldRow(Ditto3dStrings.modParamAngle(), Ditto3dStrings.modParamAngleTip()) {
            DittoSliderField(
                value = mod.arrayAngleDeg,
                range = 1f..FULL_CIRCLE_DEG,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayAngleDeg = v) } },
                decimals = 0,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        TippedFieldRow(Ditto3dStrings.modParamOffsetX(), Ditto3dStrings.modParamOffsetVecTip()) {
            DittoSliderField(
                value = mod.arrayOffsetX,
                range = -MAX_ARRAY_OFFSET..MAX_ARRAY_OFFSET,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayOffsetX = v) } },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.modParamOffsetY(), Ditto3dStrings.modParamOffsetVecTip()) {
            DittoSliderField(
                value = mod.arrayOffsetY,
                range = -MAX_ARRAY_OFFSET..MAX_ARRAY_OFFSET,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayOffsetY = v) } },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.modParamOffsetZ(), Ditto3dStrings.modParamOffsetVecTip()) {
            DittoSliderField(
                value = mod.arrayOffsetZ,
                range = -MAX_ARRAY_OFFSET..MAX_ARRAY_OFFSET,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayOffsetZ = v) } },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
    }
    TippedFieldRow(Ditto3dStrings.modParamRandomize(), Ditto3dStrings.modParamRandomizeTip()) {
        DittoSliderField(
            value = mod.arrayRandomize,
            range = 0f..MAX_ARRAY_JITTER,
            onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayRandomize = v) } },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ScrewModifierParams(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    AxisRow(doc, meshId, mod)
    TippedFieldRow(Ditto3dStrings.modParamAngle(), Ditto3dStrings.modParamAngleTip()) {
        DittoSliderField(
            value = mod.arrayAngleDeg,
            range = 1f..MAX_SCREW_ANGLE,
            onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(arrayAngleDeg = v) } },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamScrewOffset(), Ditto3dStrings.modParamScrewOffsetTip()) {
        DittoSliderField(
            value = mod.screwOffset,
            range = -MAX_SCREW_OFFSET..MAX_SCREW_OFFSET,
            onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(screwOffset = v) } },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamSteps(), Ditto3dStrings.modParamStepsTip()) {
        DittoSliderField(
            value = mod.screwSteps.toFloat(),
            range = MIN_SCREW_STEPS.toFloat()..MAX_SCREW_STEPS.toFloat(),
            onChange = { v ->
                doc.updateObjectModifier(meshId, mod.uid) { it.copy(screwSteps = v.toInt().coerceIn(MIN_SCREW_STEPS, MAX_SCREW_STEPS)) }
            },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DeformModifierParams(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    when (mod.kind) {
        ObjectModifierKind.Displace -> TippedFieldRow(Ditto3dStrings.modParamStrength(), Ditto3dStrings.modParamStrengthTip()) {
            DittoSliderField(
                value = mod.displaceStrength,
                range = -MAX_DISPLACE..MAX_DISPLACE,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(displaceStrength = v) } },
                decimals = 3,
                modifier = Modifier.weight(1f),
            )
        }
        ObjectModifierKind.Smooth -> {
            TippedFieldRow(Ditto3dStrings.modParamFactor(), Ditto3dStrings.modParamFactorTip()) {
                DpiPercentSlider(
                    mod.smoothFactor,
                    { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(smoothFactor = v) } },
                    Modifier.weight(1f),
                    MIN_MOD_DECIMATE..1.0,
                )
            }
            TippedFieldRow(Ditto3dStrings.modParamIterations(), Ditto3dStrings.modParamIterationsTip()) {
                DittoSliderField(
                    value = mod.smoothIterations.toFloat(),
                    range = 1f..MAX_SMOOTH_PASSES.toFloat(),
                    onChange = { v ->
                        doc.updateObjectModifier(meshId, mod.uid) { it.copy(smoothIterations = v.toInt().coerceIn(1, MAX_SMOOTH_PASSES)) }
                    },
                    decimals = 0,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ObjectModifierKind.Decimate -> {
            TippedFieldRow(Ditto3dStrings.modParamRatio(), Ditto3dStrings.modParamRatioTip()) {
                DpiPercentSlider(
                    mod.decimateRatio,
                    { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(decimateRatio = v) } },
                    Modifier.weight(1f),
                    MIN_MOD_DECIMATE..MAX_MOD_DECIMATE,
                )
            }
            TippedFieldRow(Ditto3dStrings.modParamBoundaries(), Ditto3dStrings.modParamBoundariesTip()) {
                Checkbox(
                    mod.preserveBoundaries,
                    onChange = { on -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(preserveBoundaries = on) } },
                )
            }
        }
        ObjectModifierKind.VoxelRemesh -> {
            TippedFieldRow(Ditto3dStrings.modParamVoxelSize(), Ditto3dStrings.modParamVoxelSizeTip()) {
                DittoSliderField(
                    value = mod.voxelSize,
                    range = MIN_MOD_VOXEL..MAX_MOD_VOXEL,
                    onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(voxelSize = v) } },
                    decimals = 3,
                    logScale = true,
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow(Ditto3dStrings.modParamIterations(), Ditto3dStrings.modParamIterationsTip()) {
                DittoSliderField(
                    value = mod.voxelSmoothIters.toFloat(),
                    range = 0f..MAX_VOXEL_SMOOTH.toFloat(),
                    onChange = { v ->
                        doc.updateObjectModifier(meshId, mod.uid) { it.copy(voxelSmoothIters = v.toInt().coerceIn(0, MAX_VOXEL_SMOOTH)) }
                    },
                    decimals = 0,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ObjectModifierKind.SimpleDeform -> {
            val deformLabels = listOf(
                Ditto3dStrings.modDeformTwist(),
                Ditto3dStrings.modDeformBend(),
                Ditto3dStrings.modDeformTaper(),
                Ditto3dStrings.modDeformStretch(),
            )
            TippedFieldRow(Ditto3dStrings.modParamMode(), Ditto3dStrings.modParamModeTip()) {
                DittoPillSegmented(
                    selected = mod.deformMode.coerceIn(0, deformLabels.lastIndex),
                    options = MOD_DEFORM_OPTIONS,
                    label = { deformLabels[it] },
                    onSelect = { m -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(deformMode = m) } },
                    modifier = Modifier.weight(1f),
                )
            }
            AxisRow(doc, meshId, mod)
            TippedFieldRow(Ditto3dStrings.modParamFactor(), Ditto3dStrings.modParamFactorTip()) {
                DittoSliderField(
                    value = mod.deformFactor,
                    range = -MAX_DEFORM..MAX_DEFORM,
                    onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(deformFactor = v) } },
                    decimals = 2,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        else -> Unit
    }
}

@Composable
private fun TopologyNormalModifierParams(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    when (mod.kind) {
        ObjectModifierKind.SmoothByAngle,
        ObjectModifierKind.EdgeSplit,
        -> TippedFieldRow(Ditto3dStrings.modParamAngle(), Ditto3dStrings.modParamAngleTip()) {
            DittoSliderField(
                value = mod.angleDegrees,
                range = 0f..MAX_DIHEDRAL_ANGLE,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(angleDegrees = v) } },
                decimals = 0,
                modifier = Modifier.weight(1f),
            )
        }
        ObjectModifierKind.WeightedNormal -> TippedFieldRow(Ditto3dStrings.modParamKeepSharp(), Ditto3dStrings.modParamKeepSharpTip()) {
            Checkbox(mod.keepSharp, onChange = { on -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(keepSharp = on) } })
        }
        ObjectModifierKind.Weld -> TippedFieldRow(Ditto3dStrings.modParamWeld(), Ditto3dStrings.modParamWeldTip()) {
            DittoSliderField(
                value = mod.weldThreshold,
                range = 0f..MAX_MOD_WELD,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(weldThreshold = v) } },
                decimals = 3,
                modifier = Modifier.weight(1f),
            )
        }
        ObjectModifierKind.Triangulate -> {
            val triLabels = listOf(
                Ditto3dStrings.modTriFixed(),
                Ditto3dStrings.modTriClip(),
                Ditto3dStrings.modTriBeauty(),
            )
            TippedFieldRow(Ditto3dStrings.modParamMode(), Ditto3dStrings.modParamModeTip()) {
                DittoPillSegmented(
                    selected = mod.triangulateMethod.coerceIn(0, triLabels.lastIndex),
                    options = MOD_TRI_OPTIONS,
                    label = { triLabels[it] },
                    onSelect = { m -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(triangulateMethod = m) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        else -> Unit
    }
}

@Composable
private fun ShrinkwrapModifierParams(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    val others = doc.state.order.mapNotNull { doc.state.objectsById[it] }.filter { it.isMesh && it.id != meshId }
    val options = listOf(0L) + others.map { it.id }
    val names = others.associate { it.id to it.name }
    val modeLabels = listOf(Ditto3dStrings.modShrinkwrapNearest(), Ditto3dStrings.modShrinkwrapProject())
    TippedFieldRow(Ditto3dStrings.modParamTarget(), Ditto3dStrings.modParamTargetTip()) {
        DittoDropdown(
            selected = mod.shrinkwrapTargetId.takeIf { it in options } ?: 0L,
            options = options,
            label = { id -> if (id == 0L) Ditto3dStrings.modTargetNone() else (names[id] ?: "#$id") },
            onSelect = { id -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(shrinkwrapTargetId = id) } },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamMode(), Ditto3dStrings.modParamModeTip()) {
        DittoPillSegmented(
            selected = mod.shrinkwrapMode.coerceIn(0, modeLabels.lastIndex),
            options = MOD_SHRINKWRAP_MODES,
            label = { modeLabels[it] },
            onSelect = { m -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(shrinkwrapMode = m) } },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modParamOffset(), Ditto3dStrings.modParamOffsetTip()) {
        DittoSliderField(
            value = mod.shrinkwrapOffset,
            range = -MAX_SHRINKWRAP_OFFSET..MAX_SHRINKWRAP_OFFSET,
            onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(shrinkwrapOffset = v) } },
            decimals = 3,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AxisRow(doc: SceneEditorDocument, meshId: Long, mod: ObjectModifierItem) {
    TippedFieldRow(Ditto3dStrings.modParamAxis(), Ditto3dStrings.modParamAxisTip()) {
        DittoPillSegmented(
            selected = mod.axis.coerceIn(0, MOD_AXIS_LABELS.lastIndex),
            options = MOD_AXIS_OPTIONS,
            label = { MOD_AXIS_LABELS[it] },
            onSelect = { ax -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(axis = ax) } },
            modifier = Modifier.weight(1f),
        )
    }
}
