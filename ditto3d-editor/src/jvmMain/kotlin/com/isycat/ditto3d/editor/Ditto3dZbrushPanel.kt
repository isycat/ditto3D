package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.bakeAllSculptLayers
import com.isycat.ditto3d.kernel.evaluateSculptLayers
import com.isycat.ditto3d.kernel.mergeSculptLayerDown
import com.isycat.ditto3d.kernel.setSculptLayerMuted
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.onSecondaryClick
import kotlinx.coroutines.launch
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem

/**
 * Non-destructive 3D Sculpt Layers inspector section (Mute/Visibility toggle, Overdrive Strength
 * `-1..2`, and right-click context menu for Mute, Merge Down, and Bake All).
 */
@Composable
internal fun ZbrushSculptLayersSection(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val hasActive = doc.state.activeObject()?.let { !it.locked } == true
    InspectorSection(title = Ditto3dStrings.sculptSectionLayers(), icon = Icons.Layers) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(Icons.Plus, Ditto3dStrings.sculptLayerAdd(), enabled = hasActive, size = 24.dp) {
                Ditto3dRound2Actions.addSculptLayer(doc)
            }
        }
        for (layer in doc.sculptLayers) {
            var menuOpen by remember(layer.index) { mutableStateOf(false) }
            Box(Modifier.fillMaxWidth().onSecondaryClick { menuOpen = true }) {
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
                        TippedFieldRow(
                            layer.name,
                            "Sculpt layer blend weight (-1 inverts displacement, 1 normal, up to 2 overdrive). Right-click for layer actions.",
                        ) {
                            DpiMatchedSlider(
                                value = layer.strength,
                                range = -1.0..2.0,
                                onChange = { v -> Ditto3dRound2Actions.setSculptLayerStrength(doc, layer.index, v) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (menuOpen) {
                    ActionBarPopupMenu(
                        onDismiss = { menuOpen = false },
                        preferAbove = false,
                        items = listOf(
                            MenuItem(if (layer.muted) "Unmute Layer" else "Mute Layer") {
                                Ditto3dZbrushActions.toggleSculptLayerMute(doc, layer.index)
                            },
                            MenuItem("Merge Down") { Ditto3dZbrushActions.mergeSculptLayerDown(doc, layer.index) },
                            MenuItem.SEPARATOR,
                            MenuItem("Bake All Sculpt Layers") { Ditto3dZbrushActions.bakeAllSculptLayers(doc) },
                        ),
                    )
                }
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
