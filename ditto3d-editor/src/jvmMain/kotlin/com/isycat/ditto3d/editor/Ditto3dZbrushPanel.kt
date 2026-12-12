package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.bakeAllSculptLayers
import com.isycat.ditto3d.kernel.evaluateSculptLayers
import com.isycat.ditto3d.kernel.faceSetFromMasked
import com.isycat.ditto3d.kernel.faceSetInitLoose
import com.isycat.ditto3d.kernel.maskByCavity
import com.isycat.ditto3d.kernel.maskByNormal
import com.isycat.ditto3d.kernel.maskClear
import com.isycat.ditto3d.kernel.maskInvert
import com.isycat.ditto3d.kernel.maskSharpen
import com.isycat.ditto3d.kernel.maskSlice
import com.isycat.ditto3d.kernel.maskSmooth
import com.isycat.ditto3d.kernel.mergeSculptLayerDown
import com.isycat.ditto3d.kernel.meshFilter
import com.isycat.ditto3d.kernel.multiresAddLevel
import com.isycat.ditto3d.kernel.multiresSwitchLevel
import com.isycat.ditto3d.kernel.revealAll
import com.isycat.ditto3d.kernel.setSculptLayerMuted
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.FieldRow
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.LocalColors

private const val FILTER_INFLATE = 0
private const val FILTER_SURFACE_SMOOTH = 2
private const val FILTER_SHARPEN = 3
private const val FILTER_SPHERE = 4
private const val FILTER_RELAX_FACE_SETS = 6
private const val DEFAULT_FILTER_ITERS = 3

/**
 * ZBrush-class Sculpt Mode sections:
 * - **Masking & PolyGroups**: Cavity/Normal auto-masking, Sharpen/Blur/Invert/Clear, Mask Extract & Slice, PolyGroups
 * - **Deformation, Polish & Multires**: Polish (Surface Smooth), Inflate, Sharpen, Spherize, Relax, Cloth, Voxel Remesh, Flood Fill, Multires
 * - **3D Sculpt Layers**: Mute/Visibility toggle, Overdrive Strength (`-1..2`), Merge Down, Bake All
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ZbrushMaskAndPolyGroupSection(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    InspectorSection(title = "Masking & PolyGroups", icon = Icons.Filter) {
        FieldRow("Cavity Factor") {
            DpiMatchedSlider(
                value = prefs.cavityMaskFactor,
                range = 0.5..8.0,
                onChange = { v -> doc.updateBrushPrefs { it.copy(cavityMaskFactor = v) } },
                modifier = Modifier.weight(1f),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button("By Cavity") {
                doc.actions.runExtendedSculptOp("Mask by Cavity") { s, id -> s.sculpt.maskByCavity(id, prefs.cavityMaskFactor) }
            }
            Button("Top Normal") {
                doc.actions.runExtendedSculptOp("Mask by Normal") { s, id -> s.sculpt.maskByNormal(id) }
            }
            Button("Sharpen") {
                doc.actions.runExtendedSculptOp("Sharpen Mask") { s, id -> s.sculpt.maskSharpen(id) }
            }
            Button("Blur") {
                doc.actions.runExtendedSculptOp("Blur Mask") { s, id -> s.sculpt.maskSmooth(id, iterations = 3) }
            }
            Button("Invert") {
                doc.actions.runExtendedSculptOp("Invert Mask") { s, id -> if (s.sculpt.maskInvert(id)) 1 else 0 }
            }
            Button("Clear") {
                doc.actions.runExtendedSculptOp("Clear Mask") { s, id -> if (s.sculpt.maskClear(id)) 1 else 0 }
            }
            Button("Extract") { Ditto3dRound2Actions.extractMaskToMesh(doc) }
            Button("Slice") {
                doc.actions.runMeshCleanOp("Mask Slice") { s, id -> s.sculpt.maskSlice(id) }
            }
            Button("Group Mask") {
                doc.actions.runExtendedSculptOp("PolyGroup from Mask") { s, id -> s.sculpt.faceSetFromMasked(id) }
            }
            Button("Loose Groups") {
                doc.actions.runExtendedSculptOp("PolyGroups from Loose") { s, id -> s.sculpt.faceSetInitLoose(id) }
            }
            Button("Unhide All") {
                doc.actions.runExtendedSculptOp("Unhide All") { s, id -> if (s.sculpt.revealAll(id)) 1 else 0 }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ZbrushDeformationAndRemeshSection(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    InspectorSection(title = "Deformation & Remesh", icon = Icons.Smooth) {
        FieldRow("Filter Strength") {
            DpiMatchedSlider(
                value = prefs.meshFilterStrength,
                range = 0.05..1.0,
                onChange = { v -> doc.updateBrushPrefs { it.copy(meshFilterStrength = v) } },
                modifier = Modifier.weight(1f),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button("Voxel Remesh") { doc.actions.applyModifier("voxel") }
            Button("Detail Flood") { doc.actions.dyntopoFloodFill() }
            Button("Polish") {
                doc.actions.runExtendedSculptOp("Polish Surface") { s, id ->
                    s.sculpt.meshFilter(id, FILTER_SURFACE_SMOOTH, prefs.meshFilterStrength, DEFAULT_FILTER_ITERS)
                }
            }
            Button("Inflate") {
                doc.actions.runExtendedSculptOp("Inflate Filter") { s, id ->
                    s.sculpt.meshFilter(id, FILTER_INFLATE, prefs.meshFilterStrength, DEFAULT_FILTER_ITERS)
                }
            }
            Button("Sharpen") {
                doc.actions.runExtendedSculptOp("Sharpen Filter") { s, id ->
                    s.sculpt.meshFilter(id, FILTER_SHARPEN, prefs.meshFilterStrength, DEFAULT_FILTER_ITERS)
                }
            }
            Button("Spherize") {
                doc.actions.runExtendedSculptOp("Spherize") { s, id ->
                    s.sculpt.meshFilter(id, FILTER_SPHERE, prefs.meshFilterStrength, DEFAULT_FILTER_ITERS)
                }
            }
            Button("Relax Groups") {
                doc.actions.runExtendedSculptOp("Relax PolyGroups") { s, id ->
                    s.sculpt.meshFilter(id, FILTER_RELAX_FACE_SETS, prefs.meshFilterStrength, DEFAULT_FILTER_ITERS)
                }
            }
            Button("Cloth Drop") { Ditto3dRound3Actions.clothFilter(doc, forceKind = 0) }
            Button("Cloth Inflate") { Ditto3dRound3Actions.clothFilter(doc, forceKind = 1) }
            Button("Multires +") {
                doc.actions.runExtendedSculptOp("Multires Subdivide") { s, id -> s.sculpt.multiresAddLevel(id) }
            }
            Button("Level 0") {
                doc.actions.runExtendedSculptOp("Multires Level 0") { s, id -> if (s.sculpt.multiresSwitchLevel(id, 0)) 1 else 0 }
            }
        }
    }
}

@Composable
internal fun ZbrushSculptLayersSection(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    InspectorSection(title = Ditto3dStrings.sculptSectionLayers(), icon = Icons.Layers) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(Icons.Plus, Ditto3dStrings.sculptLayerAdd(), size = 24.dp) {
                Ditto3dRound2Actions.addSculptLayer(doc)
            }
            Button("Bake All", enabled = doc.sculptLayers.isNotEmpty()) {
                Ditto3dZbrushActions.bakeAllSculptLayers(doc)
            }
        }
        for (layer in doc.sculptLayers) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    icon = if (layer.muted) Icons.EyeOff else Icons.Eye,
                    tooltip = if (layer.muted) "Unmute" else "Mute",
                    tint = if (layer.muted) colors.textDisabled else colors.textSecondary,
                    size = 20.dp,
                    iconSize = 12.dp,
                    onClick = { Ditto3dZbrushActions.toggleSculptLayerMute(doc, layer.index) },
                )
                Box(Modifier.weight(1f)) {
                    FieldRow(layer.name) {
                        DpiMatchedSlider(
                            value = layer.strength,
                            range = -1.0..2.0,
                            onChange = { v -> Ditto3dRound2Actions.setSculptLayerStrength(doc, layer.index, v) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                IconButton(
                    icon = Icons.ChevronDown,
                    tooltip = "Merge Down",
                    size = 20.dp,
                    iconSize = 11.dp,
                    onClick = { Ditto3dZbrushActions.mergeSculptLayerDown(doc, layer.index) },
                )
            }
        }
    }
}

internal object Ditto3dZbrushActions {
    fun toggleSculptLayerMute(doc: Ditto3dDocument, layerIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        val cur = doc.sculptLayers.firstOrNull { it.index == layerIdx } ?: return
        val nextMuted = !cur.muted
        doc.sculptLayers = doc.sculptLayers.map { if (it.index == layerIdx) it.copy(muted = nextMuted) else it }
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                scene.sculpt.setSculptLayerMuted(id, layerIdx, nextMuted)
                scene.sculpt.evaluateSculptLayers(id)
                doc.actor.summarizeSync(scene, id)
            }
            doc.actions.applySummary(id, "", summary, announceOp = false)
        }
    }

    fun mergeSculptLayerDown(doc: Ditto3dDocument, layerIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val (ok, summary) = doc.actor.runOnKernel { scene ->
                val merged = scene.sculpt.mergeSculptLayerDown(id, layerIdx)
                merged to doc.actor.summarizeSync(scene, id)
            }
            if (ok) {
                doc.sculptLayers = doc.sculptLayers
                    .filter { it.index != layerIdx }
                    .mapIndexed { i, item -> item.copy(index = i) }
                doc.actions.applySummary(id, "Merge Sculpt Layer", summary, announceOp = true)
            }
        }
    }

    fun bakeAllSculptLayers(doc: Ditto3dDocument) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val (ok, summary) = doc.actor.runOnKernel { scene ->
                val baked = scene.sculpt.bakeAllSculptLayers(id)
                baked to doc.actor.summarizeSync(scene, id)
            }
            if (ok) {
                doc.sculptLayers = emptyList()
                doc.actions.applySummary(id, "Bake Sculpt Layers", summary, announceOp = true)
            }
        }
    }
}
