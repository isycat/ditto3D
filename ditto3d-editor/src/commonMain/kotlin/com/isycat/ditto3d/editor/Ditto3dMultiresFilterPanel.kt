package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.SceneMultiresOperations
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover

private const val FILTER_STRENGTH_MIN = -1f
private const val FILTER_STRENGTH_MAX = 1f
private const val FILTER_DEFAULT_STRENGTH = 0.25f
private const val FILTER_DEFAULT_ITERS = 3
private const val FILTER_MAX_ITERS = 12f
internal const val REBUILD_MAX_LEVELS = 6
private val CHIP_CORNER = 5.dp
private val CHIP_GAP = 4.dp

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

internal fun SceneEditorDocument.subdivideMultires(meshId: Long) {
    runMultiresAction(meshId, Ditto3dStrings.multiresBtnSubdivide()) { addLevel(meshId) }
}

internal fun SceneEditorDocument.rebuildMultires(meshId: Long) {
    runMultiresAction(meshId, Ditto3dStrings.multiresBtnRebuild()) { rebuildSubdivisions(meshId, REBUILD_MAX_LEVELS) }
}

internal fun SceneEditorDocument.conformMultiresBase(meshId: Long) {
    runMultiresAction(meshId, Ditto3dStrings.multiresBtnConformBase()) { conformBase(meshId) }
}

internal fun SceneEditorDocument.applyMultiresBase(meshId: Long) {
    runMultiresAction(meshId, Ditto3dStrings.multiresBtnApplyBase()) { applyBase(meshId) }
}

internal fun SceneEditorDocument.switchMultiresLevel(meshId: Long, targetLevel: Int) {
    val info = activeMultiresInfo
    val clamped = targetLevel.coerceIn(0, info.maxLevel)
    if (clamped == info.activeLevel) return
    activeMultiresInfo = info.copy(activeLevel = clamped)
    val label = if (clamped == 0) Ditto3dStrings.multiresLevelBase() else Ditto3dStrings.multiresLevelItem(level = clamped)
    context.scope.launch {
        primitives.multires.switchLevel(meshId, clamped)
        activeMultiresInfo = primitives.multires.info(meshId)
        refreshGeometryAfterEdit(meshId, label)
    }
}

internal fun SceneEditorDocument.runMultiresAction(meshId: Long, label: String, op: suspend SceneMultiresOperations.() -> Unit) {
    context.scope.launch {
        primitives.multires.op()
        activeMultiresInfo = primitives.multires.info(meshId)
        refreshGeometryAfterEdit(meshId)
        announce(label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> FilterOptionChipGrid(
    selected: T,
    options: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CHIP_GAP),
        verticalArrangement = Arrangement.spacedBy(CHIP_GAP),
    ) {
        for (option in options) {
            FilterOptionChip(
                text = label(option),
                selected = option == selected,
                onClick = { onSelect(option) },
            )
        }
    }
}

@Composable
private fun FilterOptionChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(CHIP_CORNER)
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> colors.field
    }
    val borderColor = if (selected) colors.accent else colors.border
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Label(
            text = text,
            style = type.small,
            color = if (selected) colors.accent else colors.text,
            maxLines = 1,
        )
    }
}

@Composable
internal fun SculptMeshFilterContent(doc: Ditto3dDocument, meshId: Long) {
    var kind by remember { mutableStateOf(SculptMeshFilterKind.Inflate) }
    var strength by remember { mutableFloatStateOf(FILTER_DEFAULT_STRENGTH) }
    var iterations by remember { mutableIntStateOf(FILTER_DEFAULT_ITERS) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterOptionChipGrid(
            selected = kind,
            options = SculptMeshFilterKind.entries,
            label = { it.localizedLabel() },
            onSelect = { kind = it },
        )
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
