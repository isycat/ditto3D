package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.FieldRow
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover

private val NODE_CARD_RADIUS = 6.dp
private val NODE_CARD_HEIGHT = 34.dp
private val NODES_TOP_CLEARANCE = 56.dp

/**
 * Interactive Procedural Generators & Mesh Modifiers workspace pane for `MacroMode.Nodes`,
 * replacing the empty placeholder with real one-click procedural mesh evaluation and non-cluttered
 * Blender-parity modifiers paired live with the 3D viewport.
 */
@Composable
internal fun NodesWorkspacePane(doc: Ditto3dDocument, leftClearance: Dp, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val hasActive = doc.state.activeObject() != null

    HintedScrollColumn(
        modifier = modifier
            .fillMaxHeight()
            .background(colors.window)
            .padding(start = leftClearance, top = NODES_TOP_CLEARANCE, end = 12.dp, bottom = 12.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NodeGroupHeader(Ditto3dStrings.nodesSectionGenerators(), Icons.Spline)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NodeOpCard(Icons.Sphere, Ditto3dStrings.nodeNoiseSphere(), enabled = true) {
                    doc.studio.evaluateNodePreset("noise")
                }
                NodeOpCard(Icons.Spline, Ditto3dStrings.nodeHelixPipe(), enabled = true) {
                    doc.studio.evaluateNodePreset("helix")
                }
                NodeOpCard(Icons.BoxCollider, Ditto3dStrings.nodeScatterCubes(), enabled = true) {
                    doc.studio.evaluateNodePreset("scatter")
                }
            }

            NodeGroupHeader(Ditto3dStrings.nodesSectionModifiers(), Icons.Tools)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NodeOpCard(
                    Ditto3dActionIcons.subdivide,
                    Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide()),
                    enabled = hasActive,
                ) {
                    doc.actions.subdivideActive()
                }
                NodeOpCard(Icons.Smooth, Ditto3dStrings.actionSmoothSubdivide(), enabled = hasActive) {
                    doc.actions.smoothSubdivideActive()
                }
                NodeOpCard(Icons.Grid, Ditto3dStrings.modVoxelRemesh(), enabled = hasActive) {
                    doc.actions.applyModifier("voxel")
                }
                NodeOpCard(Icons.Layers, Ditto3dStrings.modSolidify(), enabled = hasActive) {
                    doc.actions.applyModifier("solidify")
                }
                NodeOpCard(Icons.Orbit, Ditto3dStrings.modMirror(), enabled = hasActive) {
                    doc.actions.applyModifier("mirror")
                }
                NodeOpCard(Icons.Filter, Ditto3dStrings.modDecimate(), enabled = hasActive) {
                    doc.actions.applyModifier("decimate")
                }
                NodeOpCard(Icons.Smooth, Ditto3dStrings.modSmooth(), enabled = hasActive) {
                    doc.actions.applyModifier("smooth")
                }
            }
        }
    }
}

@Composable
private fun NodeGroupHeader(title: String, icon: ImageVector) {
    val colors = LocalColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, size = 14.dp, tint = colors.accent)
        Label(title, style = LocalType.current.heading, color = colors.text)
    }
}

@Composable
private fun NodeOpCard(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(NODE_CARD_RADIUS)
    val bg = when {
        !enabled -> colors.panel.copy(alpha = 0.45f)
        hover.hovered -> colors.selection
        else -> colors.panelRaised
    }
    val borderCol = if (enabled && hover.hovered) colors.accent else colors.border
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(NODE_CARD_HEIGHT)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderCol, shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, enabled = enabled, onClick = onClick)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, size = 15.dp, tint = if (enabled) colors.accent else colors.textDisabled)
        Label(label, color = if (enabled) colors.text else colors.textDisabled, modifier = Modifier.weight(1f))
    }
}

/**
 * Floating bottom action bar for `MacroMode.Rig` using the exact shared [FloatingActionBarRow]
 * (`46.dp` height, `34.dp` buttons, `18.dp` icons) for total visual consistency across modes.
 */
@Composable
internal fun RigFloatingActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val hasBone = doc.skeletonBones.isNotEmpty()
    val hasActive = doc.state.activeObject() != null
    val isWeight = doc.rigSubMode == RigSubMode.WeightPaint
    FloatingActionBarRow(modifier = modifier) {
        BarIcon(Icons.Animation, "Skeleton & Pose", selected = !isWeight) {
            Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.Skeleton)
        }
        BarIcon(Icons.Paint, "Weight Paint", selected = isWeight, enabled = hasBone) {
            Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.WeightPaint)
        }
        BarDivider()
        BarIcon(Icons.Plus, "Add Child Bone") { Ditto3dRigWeightOps.addChildBone(doc) }
        BarIcon(Ditto3dActionIcons.subdivide, Ditto3dStrings.rigSubdivideBone(), enabled = hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "subdiv-bone")
        }
        BarIcon(Icons.Orbit, Ditto3dStrings.rigSymmetrize(), enabled = hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "sym-x")
        }
        BarIcon(Icons.Rotate, Ditto3dStrings.rigRecalcRoll(), enabled = hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "recalc-roll")
        }
        BarDivider()
        BarIcon(Icons.Link, Ditto3dStrings.skelBindWeights(), enabled = hasActive && hasBone) {
            doc.studio.bindSkinWeights()
        }
        BarIcon(Icons.Layers, Ditto3dStrings.rigEnvWeights(), enabled = hasActive && hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "env-weights")
        }
        BarDivider()
        BarIcon(Icons.Smooth, Ditto3dStrings.rigSmoothWeights(), enabled = hasActive) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-smooth")
        }
        BarIcon(Icons.Filter, Ditto3dStrings.rigNormWeights(), enabled = hasActive) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-norm")
        }
        BarIcon(Icons.Tools, Ditto3dStrings.rigLimitWeights(), enabled = hasActive) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-limit")
        }
    }
}

@Composable
internal fun RigInspectorSections(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val bones = doc.skeletonBones
    val safeIdx = if (bones.isNotEmpty()) doc.selectedBoneIndex.coerceIn(0, bones.lastIndex) else 0
    var pitchDeg by remember(safeIdx) { mutableFloatStateOf(0f) }
    var yawDeg by remember(safeIdx) { mutableFloatStateOf(0f) }
    var rollDeg by remember(safeIdx) { mutableFloatStateOf(0f) }

    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
    val skelObj = skelId?.let { doc.state.objectById(it) }
    val bindTargets = doc.state.order.mapNotNull { doc.state.objectById(it) }
        .filter { it.kind == com.isycat.ditto3d.core.SceneObjectKind.Group || it.isMesh }
    val boundCount = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).size

    InspectorSection(title = Ditto3dStrings.rigSectionSkeleton(), icon = Icons.Animation) {
        TippedFieldRow("Rig Mode", "Switch between Skeleton editing/posing and interactive 3D Weight Painting.") {
            DittoPillSegmented(
                selected = doc.rigSubMode,
                options = RigSubMode.entries,
                label = { it.label },
                onSelect = { mode -> Ditto3dRigWeightOps.setSubMode(doc, mode) },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow("Skeleton") {
            Label(skelObj?.name ?: "None", color = colors.text, modifier = Modifier.weight(1f))
            Button("New") { Ditto3dHierarchyOps.addSkeletonObject(doc) }
        }
        if (skelId != null && skelObj != null) {
            val targetOptions: List<Long?> = listOf(null) + bindTargets.map { it.id }
            FieldRow("Attach To") {
                DittoDropdown(
                    selected = skelObj.targetGroupId?.takeIf { id -> bindTargets.any { it.id == id } },
                    options = targetOptions,
                    label = { tid -> tid?.let { doc.state.objectById(it)?.name } ?: "Active Mesh" },
                    onSelect = { tid -> Ditto3dHierarchyOps.attachSkeletonTarget(doc, skelId, tid) },
                    modifier = Modifier.weight(1f),
                )
            }
            FieldRow("Bound Meshes") {
                Label("$boundCount", color = colors.textSecondary, modifier = Modifier.weight(1f))
            }
        }
        FieldRow(Ditto3dStrings.rigBoneCount()) {
            Label("${bones.size}", color = colors.text, modifier = Modifier.weight(1f))
            Button("+ Bone") { Ditto3dRigWeightOps.addChildBone(doc) }
        }
        if (bones.isNotEmpty()) {
            FieldRow("Active Bone") {
                DittoDropdown(
                    selected = safeIdx,
                    options = bones.indices.toList(),
                    label = { bones[it].name },
                    onSelect = { next -> Ditto3dRigWeightOps.selectBone(doc, next) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
    }
    if (doc.rigSubMode == RigSubMode.WeightPaint && bones.isNotEmpty()) {
        RigWeightPaintInspectorSection(doc)
    } else if (bones.isNotEmpty()) {
        val bone = bones[safeIdx]
        InspectorSection(title = Ditto3dStrings.rigPoseSection(), icon = Icons.Rotate) {
            FieldRow(Ditto3dStrings.rigPosePitch()) {
                DpiMatchedSlider(pitchDeg, -180.0..180.0, { v ->
                    pitchDeg = v
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pitchDeg, yawDeg, rollDeg)
                }, Modifier.weight(1f), decimals = 0, suffix = "°")
            }
            FieldRow(Ditto3dStrings.rigPoseYaw()) {
                DpiMatchedSlider(yawDeg, -180.0..180.0, { v ->
                    yawDeg = v
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pitchDeg, yawDeg, rollDeg)
                }, Modifier.weight(1f), decimals = 0, suffix = "°")
            }
            FieldRow(Ditto3dStrings.rigPoseRoll()) {
                DpiMatchedSlider(rollDeg, -180.0..180.0, { v ->
                    rollDeg = v
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pitchDeg, yawDeg, rollDeg)
                }, Modifier.weight(1f), decimals = 0, suffix = "°")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(Ditto3dStrings.rigPoseReset()) {
                    pitchDeg = 0f
                    yawDeg = 0f
                    rollDeg = 0f
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, 0f, 0f, 0f)
                }
            }
        }
    }
}

@Composable
private fun RigWeightPaintInspectorSection(doc: Ditto3dDocument) {
    val wb = doc.weightBrush
    InspectorSection(title = "Weight Brush", icon = Icons.Paint) {
        TippedFieldRow("Operation", "Add, Subtract, Set exact weight, or Smooth skin weights on the active bone (hold Ctrl to subtract).") {
            DittoPillSegmented(
                selected = wb.op,
                options = WeightBrushOp.entries,
                label = { it.label },
                onSelect = { op -> doc.weightBrush = wb.copy(op = op) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Weight", "Target bone weight painted by Add or Set (0% = blue none, 100% = red full).") {
            DpiPercentSlider(wb.targetWeight, { v -> doc.weightBrush = wb.copy(targetWeight = v) }, Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.brushRadius(), "World-space influence radius of the weight paint brush.") {
            DpiMatchedSlider(wb.radius, 0.02..2.5, { v -> doc.weightBrush = wb.copy(radius = v) }, Modifier.weight(1f), decimals = 3)
        }
        TippedFieldRow(Ditto3dStrings.brushStrength(), "Weight brush strength per dab.") {
            DpiPercentSlider(wb.strength, { v -> doc.weightBrush = wb.copy(strength = v) }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow("Auto-Normalize", "Keep total bone weights per vertex equal to 100% while painting.") {
            Checkbox(wb.autoNormalize, onChange = { on -> doc.weightBrush = wb.copy(autoNormalize = on) })
        }
        TippedFieldRow("X-Mirror", "Mirror weight strokes across the X axis simultaneously.") {
            Checkbox(wb.xMirror, onChange = { on -> doc.weightBrush = wb.copy(xMirror = on) })
        }
    }
}

internal fun pbrChannelSoloLabel(solo: PbrChannelSolo): String = when (solo) {
    PbrChannelSolo.Lit -> Ditto3dStrings.channelLit()
    PbrChannelSolo.BaseColor -> Ditto3dStrings.channelBaseColor()
    PbrChannelSolo.Normal -> Ditto3dStrings.channelNormal()
    PbrChannelSolo.Roughness -> Ditto3dStrings.channelRoughness()
    PbrChannelSolo.Metallic -> Ditto3dStrings.channelMetallic()
    PbrChannelSolo.AmbientOcclusion -> Ditto3dStrings.channelAo()
    PbrChannelSolo.Emissive -> Ditto3dStrings.channelEmissive()
}
