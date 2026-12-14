package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem

internal enum class ObjectModifierKind(val label: String) {
    Subdivision("Subdivision Surface"),
    Solidify("Solidify"),
    Mirror("Mirror"),
    Smooth("Smooth"),
    Decimate("Decimate"),
    VoxelRemesh("Voxel Remesh"),
}

internal data class ObjectModifierItem(
    val uid: Long,
    val kind: ObjectModifierKind,
    val collapsed: Boolean = false,
    val subdivLevels: Int = 1,
    val thickness: Float = DEFAULT_MOD_THICKNESS,
    val offset: Float = 0f,
    val mirrorAxis: Int = 0,
    val mirrorBisect: Boolean = true,
    val smoothFactor: Float = DEFAULT_MOD_SMOOTH,
    val smoothIterations: Int = DEFAULT_MOD_ITERS,
    val decimateRatio: Float = DEFAULT_MOD_DECIMATE,
    val voxelSize: Float = DEFAULT_MOD_VOXEL,
)

private val MOD_AXIS_LABELS = listOf("X", "Y", "Z")
private const val MOD_CARD_CORNER = 5
private const val MAX_SUBDIV_LEVELS = 4
private const val MAX_SMOOTH_PASSES = 20
private const val DEFAULT_MOD_THICKNESS = 0.04f
private const val DEFAULT_MOD_SMOOTH = 0.5f
private const val DEFAULT_MOD_ITERS = 3
private const val DEFAULT_MOD_DECIMATE = 0.5f
private const val DEFAULT_MOD_VOXEL = 0.04f
private const val MIN_MOD_THICKNESS = 0.002f
private const val MAX_MOD_THICKNESS = 1.0f
private const val MIN_MOD_VOXEL = 0.005f
private const val MAX_MOD_VOXEL = 0.5f
private const val MIN_MOD_DECIMATE = 0.05
private const val MAX_MOD_DECIMATE = 0.95
private const val DEFAULT_WELD_EPS = 0.001f

@Composable
internal fun ObjectModifiersSection(doc: Ditto3dDocument, meshId: Long) {
    val items = doc.objectModifiers[meshId].orEmpty()
    var addMenuOpen by remember { mutableStateOf(false) }

    InspectorSection(title = "Modifiers", icon = Icons.Tools) {
        Box(Modifier.fillMaxWidth()) {
            Button("Add Modifier", modifier = Modifier.fillMaxWidth()) { addMenuOpen = true }
            if (addMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { addMenuOpen = false },
                    preferAbove = false,
                    items = ObjectModifierKind.entries.map { kind ->
                        MenuItem(kind.label) { doc.addObjectModifier(meshId, kind) }
                    },
                )
            }
        }
        for ((index, mod) in items.withIndex()) {
            ModifierCard(
                doc = doc,
                meshId = meshId,
                mod = mod,
                canMoveUp = index > 0,
                canMoveDown = index < items.lastIndex,
            )
        }
    }
}

@Composable
private fun ModifierCard(doc: Ditto3dDocument, meshId: Long, mod: ObjectModifierItem, canMoveUp: Boolean, canMoveDown: Boolean) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(MOD_CARD_CORNER.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { doc.updateObjectModifier(meshId, mod.uid) { it.copy(collapsed = !it.collapsed) } }
                    .pointerHoverIcon(PointerIcon.Hand),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    if (mod.collapsed) Icons.ChevronRight else Icons.ChevronDown,
                    size = 10.dp,
                    tint = colors.textMuted,
                )
                Label(mod.kind.label, style = LocalType.current.small, color = colors.text)
            }
            if (canMoveUp) {
                IconButton(Icons.Raise, "Move up", size = 18.dp, iconSize = 10.dp) {
                    doc.moveObjectModifier(meshId, mod.uid, -1)
                }
            }
            if (canMoveDown) {
                IconButton(Icons.ChevronDown, "Move down", size = 18.dp, iconSize = 10.dp) {
                    doc.moveObjectModifier(meshId, mod.uid, 1)
                }
            }
            IconButton(Icons.Check, "Apply modifier", size = 18.dp, iconSize = 10.dp) {
                applyObjectModifier(doc, meshId, mod)
            }
            IconButton(Icons.Close, "Remove modifier", size = 18.dp, iconSize = 10.dp) {
                doc.removeObjectModifier(meshId, mod.uid)
            }
        }
        if (!mod.collapsed) {
            ModifierParamRows(doc, meshId, mod)
        }
    }
}

@Composable
private fun ModifierParamRows(doc: Ditto3dDocument, meshId: Long, mod: ObjectModifierItem) {
    when (mod.kind) {
        ObjectModifierKind.Subdivision -> TippedFieldRow("Levels", "Catmull-Clark subdivision levels (1–4).") {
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
            TippedFieldRow("Thickness", "Shell wall thickness.") {
                DittoSliderField(
                    value = mod.thickness,
                    range = MIN_MOD_THICKNESS..MAX_MOD_THICKNESS,
                    onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(thickness = v) } },
                    decimals = 3,
                    logScale = true,
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow("Offset", "Shell direction (-1 inward, 0 centered, +1 outward).") {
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
            TippedFieldRow("Axis", "Mirror axis.") {
                DittoPillSegmented(
                    selected = mod.mirrorAxis.coerceIn(0, 2),
                    options = listOf(0, 1, 2),
                    label = { MOD_AXIS_LABELS[it] },
                    onSelect = { ax -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(mirrorAxis = ax) } },
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow("Bisect", "Slice negative half before mirroring.") {
                Checkbox(mod.mirrorBisect, onChange = { on -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(mirrorBisect = on) } })
            }
        }
        ObjectModifierKind.Smooth -> {
            TippedFieldRow("Factor", "Relaxation weight per pass.") {
                DpiPercentSlider(mod.smoothFactor, { v ->
                    doc.updateObjectModifier(meshId, mod.uid) { it.copy(smoothFactor = v) }
                }, Modifier.weight(1f), 0.05..1.0)
            }
            TippedFieldRow("Iterations", "Number of smoothing passes.") {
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
        ObjectModifierKind.Decimate -> TippedFieldRow("Ratio", "Target percentage of triangles to keep.") {
            DpiPercentSlider(mod.decimateRatio, { v ->
                doc.updateObjectModifier(meshId, mod.uid) { it.copy(decimateRatio = v) }
            }, Modifier.weight(1f), MIN_MOD_DECIMATE..MAX_MOD_DECIMATE)
        }
        ObjectModifierKind.VoxelRemesh -> TippedFieldRow("Voxel Size", "Uniform world-space remesh grid spacing.") {
            DittoSliderField(
                value = mod.voxelSize,
                range = MIN_MOD_VOXEL..MAX_MOD_VOXEL,
                onChange = { v -> doc.updateObjectModifier(meshId, mod.uid) { it.copy(voxelSize = v) } },
                decimals = 3,
                logScale = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

internal fun applyObjectModifier(doc: Ditto3dDocument, meshId: Long, mod: ObjectModifierItem) {
    when (mod.kind) {
        ObjectModifierKind.Subdivision -> doc.actions.runMeshModifier("Subdivision Surface") { s, id ->
            s.edit.subdivideCatmullClark(id, levels = mod.subdivLevels)
        }
        ObjectModifierKind.Solidify -> doc.actions.runMeshModifier("Solidify") { s, id ->
            s.modifiers.solidify(id, thickness = mod.thickness, offset = mod.offset)
        }
        ObjectModifierKind.Mirror -> doc.actions.runMeshModifier("Mirror") { s, id ->
            s.modifiers.mirror(id, axis = mod.mirrorAxis, bisectFirst = mod.mirrorBisect, weldThreshold = DEFAULT_WELD_EPS)
        }
        ObjectModifierKind.Smooth -> doc.actions.runMeshModifier("Smooth") { s, id ->
            s.modifiers.smoothVertices(id, factor = mod.smoothFactor, iterations = mod.smoothIterations)
        }
        ObjectModifierKind.Decimate -> doc.actions.runMeshModifier("Decimate") { s, id ->
            s.modifiers.decimate(id, targetRatio = mod.decimateRatio, preserveBoundaries = true)
        }
        ObjectModifierKind.VoxelRemesh -> doc.actions.runMeshModifier("Voxel Remesh") { s, id ->
            s.modifiers.voxelRemesh(id, voxelSize = mod.voxelSize, smoothIters = 2)
        }
    }
    doc.removeObjectModifier(meshId, mod.uid)
}

internal fun Ditto3dDocument.addObjectModifier(meshId: Long, kind: ObjectModifierKind) {
    val current = objectModifiers[meshId].orEmpty()
    objectModifiers[meshId] = current + ObjectModifierItem(uid = nextModifierUid++, kind = kind)
}

internal fun Ditto3dDocument.updateObjectModifier(meshId: Long, uid: Long, transform: (ObjectModifierItem) -> ObjectModifierItem) {
    val current = objectModifiers[meshId] ?: return
    objectModifiers[meshId] = current.map { if (it.uid == uid) transform(it) else it }
}

internal fun Ditto3dDocument.removeObjectModifier(meshId: Long, uid: Long) {
    val current = objectModifiers[meshId] ?: return
    objectModifiers[meshId] = current.filterNot { it.uid == uid }
}

internal fun Ditto3dDocument.moveObjectModifier(meshId: Long, uid: Long, delta: Int) {
    val current = objectModifiers[meshId]?.toMutableList() ?: return
    val idx = current.indexOfFirst { it.uid == uid }
    val target = idx + delta
    if (idx < 0 || target !in current.indices) return
    val moved = current.removeAt(idx)
    current.add(target, moved)
    objectModifiers[meshId] = current
}
