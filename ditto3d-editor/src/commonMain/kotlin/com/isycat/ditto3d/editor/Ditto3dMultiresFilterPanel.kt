package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.MultiresInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private const val FILTER_STRENGTH_MIN = -1f
private const val FILTER_STRENGTH_MAX = 1f
private const val FILTER_DEFAULT_STRENGTH = 0.25f
private const val FILTER_DEFAULT_ITERS = 3
private const val FILTER_MAX_ITERS = 12f
private const val REBUILD_MAX_LEVELS = 6

internal enum class SculptMeshFilterKind {
    Inflate,
    Smooth,
    SurfaceSmooth,
    Sharpen,
    Sphere,
    Random,
    RelaxFaceGroups,
    ;

    val code: Int get() = ordinal

    fun localizedLabel(): String = when (this) {
        Inflate -> Ditto3dStrings.filterKindInflate()
        Smooth -> Ditto3dStrings.filterKindSmooth()
        SurfaceSmooth -> Ditto3dStrings.filterKindSurfaceSmooth()
        Sharpen -> Ditto3dStrings.filterKindSharpen()
        Sphere -> Ditto3dStrings.filterKindSphere()
        Random -> Ditto3dStrings.filterKindRandom()
        RelaxFaceGroups -> Ditto3dStrings.filterKindRelaxGroups()
    }
}

@Composable
internal fun SculptMultiresSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked } ?: return
    val meshId = active.id
    val colors = LocalColors.current
    LaunchedEffect(meshId, doc.state.revision) {
        doc.activeMultiresInfo = doc.primitives.multires.info(meshId)
    }
    val info = doc.activeMultiresInfo
    val hasLevels = info.maxLevel > 0

    InspectorSection(title = Ditto3dStrings.multiresSection(), icon = Icons.Layers, defaultCollapsed = true) {
        if (hasLevels) {
            TippedFieldRow(Ditto3dStrings.multiresLevelLabel(), Ditto3dStrings.multiresLevelTip()) {
                DittoSliderField(
                    value = info.activeLevel.toFloat(),
                    range = 0f..info.maxLevel.toFloat(),
                    onChange = { v ->
                        val lvl = v.toInt().coerceIn(0, info.maxLevel)
                        if (lvl != info.activeLevel) {
                            doc.activeMultiresInfo = info.copy(activeLevel = lvl)
                            doc.context.scope.launch {
                                doc.primitives.multires.switchLevel(meshId, lvl)
                                doc.activeMultiresInfo = doc.primitives.multires.info(meshId)
                                doc.refreshGeometryAfterEdit(meshId)
                            }
                        }
                    },
                    decimals = 0,
                    suffix = " / ${info.maxLevel}",
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Label(Ditto3dStrings.multiresNoneHint(), style = LocalType.current.small, color = colors.textMuted)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(Ditto3dStrings.multiresBtnSubdivide(), modifier = Modifier.weight(1f)) {
                doc.runMultiresAction(meshId, Ditto3dStrings.multiresBtnSubdivide()) {
                    addLevel(meshId)
                }
            }
            Button(Ditto3dStrings.multiresBtnRebuild(), modifier = Modifier.weight(1f)) {
                doc.runMultiresAction(meshId, Ditto3dStrings.multiresBtnRebuild()) {
                    rebuildSubdivisions(meshId, REBUILD_MAX_LEVELS)
                }
            }
        }
        if (hasLevels) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(Ditto3dStrings.multiresBtnConformBase(), modifier = Modifier.weight(1f)) {
                    doc.runMultiresAction(meshId, Ditto3dStrings.multiresBtnConformBase()) { conformBase(meshId) }
                }
                Button(Ditto3dStrings.multiresBtnApplyBase(), modifier = Modifier.weight(1f)) {
                    doc.runMultiresAction(meshId, Ditto3dStrings.multiresBtnApplyBase()) { applyBase(meshId) }
                }
            }
        }
    }
}

private fun SceneEditorDocument.runMultiresAction(
    meshId: Long,
    label: String,
    op: suspend com.isycat.ditto3d.core.SceneMultiresOperations.() -> Unit,
) {
    context.scope.launch {
        primitives.multires.op()
        activeMultiresInfo = primitives.multires.info(meshId)
        refreshGeometryAfterEdit(meshId)
        announce(label)
    }
}

@Composable
internal fun SculptMeshFilterSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked } ?: return
    val meshId = active.id
    var kind by remember { mutableStateOf(SculptMeshFilterKind.Inflate) }
    var strength by remember { mutableFloatStateOf(FILTER_DEFAULT_STRENGTH) }
    var iterations by remember { mutableIntStateOf(FILTER_DEFAULT_ITERS) }

    InspectorSection(title = Ditto3dStrings.filterSection(), icon = Icons.Filter, defaultCollapsed = true) {
        TippedFieldRow(Ditto3dStrings.filterTypeLabel(), Ditto3dStrings.filterTypeTip()) {
            DittoDropdown(
                selected = kind,
                options = SculptMeshFilterKind.entries,
                label = { it.localizedLabel() },
                onSelect = { kind = it },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.modParamStrength(), Ditto3dStrings.filterStrengthTip()) {
            DittoSliderField(
                value = strength,
                range = FILTER_STRENGTH_MIN..FILTER_STRENGTH_MAX,
                onChange = { strength = it },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.modParamIterations(), Ditto3dStrings.filterIterationsTip()) {
            DittoSliderField(
                value = iterations.toFloat(),
                range = 1f..FILTER_MAX_ITERS,
                onChange = { iterations = it.toInt().coerceAtLeast(1) },
                decimals = 0,
                modifier = Modifier.weight(1f),
            )
        }
        Button(Ditto3dStrings.filterApply(), modifier = Modifier.fillMaxWidth()) {
            val chosen = kind
            val str = strength
            val iters = iterations
            doc.editGeometry(meshId, chosen.localizedLabel()) {
                multires.applyMeshFilter(meshId, chosen.code, str, iters)
            }
        }
    }
}
