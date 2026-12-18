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
import com.isycat.ditto3d.core.ColorFilterParam
import com.isycat.ditto3d.core.SculptAutoMaskFlags
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icons

private const val CLOTH_STRENGTH_MIN = -1f
private const val CLOTH_STRENGTH_MAX = 1f
private const val CLOTH_DEFAULT_STRENGTH = 0.25f
private const val CLOTH_DEFAULT_SUBSTEPS = 4
private const val CLOTH_MAX_SUBSTEPS = 16f
private const val COLOR_AMOUNT_MIN = -1f
private const val COLOR_AMOUNT_MAX = 1f
private const val COLOR_DEFAULT_AMOUNT = 0.2f
private const val COLOR_DEFAULT_STRENGTH = 1f
private const val COLOR_DEFAULT_R = 0.85f
private const val COLOR_DEFAULT_G = 0.35f
private const val COLOR_DEFAULT_B = 0.25f
private val RGB_ROW_GAP = 4.dp

internal enum class SculptClothForceKind {
    Gravity,
    Inflate,
    Expand,
    Pinch,
    ;

    val code: Int get() = ordinal

    fun localizedLabel(): String = when (this) {
        Gravity -> Ditto3dStrings.clothForceGravity()
        Inflate -> Ditto3dStrings.clothForceInflate()
        Expand -> Ditto3dStrings.clothForceExpand()
        Pinch -> Ditto3dStrings.clothForcePinch()
    }
}

internal enum class SculptColorFilterKind {
    Fill,
    Brightness,
    Contrast,
    Saturation,
    Smooth,
    ;

    val code: Int get() = ordinal

    fun localizedLabel(): String = when (this) {
        Fill -> Ditto3dStrings.colorFilterFill()
        Brightness -> Ditto3dStrings.colorFilterBrightness()
        Contrast -> Ditto3dStrings.colorFilterContrast()
        Saturation -> Ditto3dStrings.colorFilterSaturation()
        Smooth -> Ditto3dStrings.colorFilterSmooth()
    }
}

@Composable
internal fun SculptAutoMaskSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked } ?: return
    val meshId = active.id
    val flags = doc.state.brushPrefs.autoMaskFlags

    LaunchedEffect(meshId, flags) {
        doc.primitives.filters.setAutoMaskFlags(meshId, flags)
    }

    fun toggleFlag(bit: Int, on: Boolean) {
        val next = if (on) flags or bit else flags and bit.inv()
        doc.updateBrushPrefs { it.copy(autoMaskFlags = next) }
        doc.context.scope.launch { doc.primitives.filters.setAutoMaskFlags(meshId, next) }
    }

    InspectorSection(title = Ditto3dStrings.automaskSection(), icon = Icons.Filter, defaultCollapsed = true) {
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskTopology(),
            tip = Ditto3dStrings.automaskTopologyTip(),
            checked = (flags and SculptAutoMaskFlags.TOPOLOGY) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.TOPOLOGY, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskFaceGroups(),
            tip = Ditto3dStrings.automaskFaceGroupsTip(),
            checked = (flags and SculptAutoMaskFlags.FACE_GROUPS) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.FACE_GROUPS, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskBoundary(),
            tip = Ditto3dStrings.automaskBoundaryTip(),
            checked = (flags and SculptAutoMaskFlags.BOUNDARY_EDGES) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.BOUNDARY_EDGES, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskCavity(),
            tip = Ditto3dStrings.automaskCavityTip(),
            checked = (flags and SculptAutoMaskFlags.CAVITY) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.CAVITY, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskFrontFaces(),
            tip = Ditto3dStrings.automaskFrontFacesTip(),
            checked = (flags and SculptAutoMaskFlags.FRONT_FACES) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.FRONT_FACES, it) },
        )
    }
}

@Composable
private fun AutoMaskToggleRow(label: String, tip: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    TippedFieldRow(label, tip) {
        Checkbox(checked, onChange = onToggle)
    }
}

@Composable
internal fun SculptClothFilterSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked } ?: return
    val meshId = active.id
    var force by remember { mutableStateOf(SculptClothForceKind.Gravity) }
    var strength by remember { mutableFloatStateOf(CLOTH_DEFAULT_STRENGTH) }
    var substeps by remember { mutableIntStateOf(CLOTH_DEFAULT_SUBSTEPS) }

    InspectorSection(title = Ditto3dStrings.clothFilterSection(), icon = Icons.Smooth, defaultCollapsed = true) {
        TippedFieldRow(Ditto3dStrings.clothForceLabel(), Ditto3dStrings.clothForceTip()) {
            DittoDropdown(
                selected = force,
                options = SculptClothForceKind.entries,
                label = { it.localizedLabel() },
                onSelect = { force = it },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.modParamStrength(), Ditto3dStrings.filterStrengthTip()) {
            DittoSliderField(
                value = strength,
                range = CLOTH_STRENGTH_MIN..CLOTH_STRENGTH_MAX,
                onChange = { strength = it },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.clothSubstepsLabel(), Ditto3dStrings.clothSubstepsTip()) {
            DittoSliderField(
                value = substeps.toFloat(),
                range = 1f..CLOTH_MAX_SUBSTEPS,
                onChange = { substeps = it.toInt().coerceAtLeast(1) },
                decimals = 0,
                modifier = Modifier.weight(1f),
            )
        }
        Button(Ditto3dStrings.clothApply(), modifier = Modifier.fillMaxWidth()) {
            val chosen = force
            val str = strength
            val steps = substeps
            doc.editGeometry(meshId, chosen.localizedLabel()) {
                filters.applyClothFilter(meshId, chosen.code, str, steps)
            }
        }
    }
}

@Composable
internal fun SculptColorFilterSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked } ?: return
    val meshId = active.id
    var kind by remember { mutableStateOf(SculptColorFilterKind.Fill) }
    var r by remember { mutableFloatStateOf(COLOR_DEFAULT_R) }
    var g by remember { mutableFloatStateOf(COLOR_DEFAULT_G) }
    var b by remember { mutableFloatStateOf(COLOR_DEFAULT_B) }
    var amount by remember { mutableFloatStateOf(COLOR_DEFAULT_AMOUNT) }
    var strength by remember { mutableFloatStateOf(COLOR_DEFAULT_STRENGTH) }

    InspectorSection(title = Ditto3dStrings.colorFilterSection(), icon = Icons.Filter, defaultCollapsed = true) {
        TippedFieldRow(Ditto3dStrings.colorFilterTypeLabel(), Ditto3dStrings.colorFilterTypeTip()) {
            DittoDropdown(
                selected = kind,
                options = SculptColorFilterKind.entries,
                label = { it.localizedLabel() },
                onSelect = { kind = it },
                modifier = Modifier.weight(1f),
            )
        }
        when (kind) {
            SculptColorFilterKind.Fill -> ColorFilterRgbRow(r, g, b, { r = it }, { g = it }, { b = it })
            SculptColorFilterKind.Smooth -> Unit
            else -> TippedFieldRow(Ditto3dStrings.modParamFactor(), Ditto3dStrings.colorFilterAmountTip()) {
                DittoSliderField(
                    value = amount,
                    range = COLOR_AMOUNT_MIN..COLOR_AMOUNT_MAX,
                    onChange = { amount = it },
                    decimals = 2,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        TippedFieldRow(Ditto3dStrings.modParamStrength(), Ditto3dStrings.filterStrengthTip()) {
            DittoSliderField(
                value = strength,
                range = 0f..1f,
                onChange = { strength = it },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
        Button(Ditto3dStrings.colorFilterApply(), modifier = Modifier.fillMaxWidth()) {
            val chosen = kind
            val param = if (chosen == SculptColorFilterKind.Fill) ColorFilterParam(r, g, b, 1f) else ColorFilterParam(amount)
            val str = strength
            doc.editGeometry(meshId, chosen.localizedLabel()) {
                filters.applyColorFilter(meshId, chosen.code, param, str)
            }
        }
    }
}

@Composable
private fun ColorFilterRgbRow(r: Float, g: Float, b: Float, onR: (Float) -> Unit, onG: (Float) -> Unit, onB: (Float) -> Unit) {
    TippedFieldRow(Ditto3dStrings.colorFilterColorLabel(), Ditto3dStrings.colorFilterColorTip()) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(RGB_ROW_GAP)) {
            DittoSliderField(value = r, range = 0f..1f, onChange = onR, decimals = 2, modifier = Modifier.weight(1f))
            DittoSliderField(value = g, range = 0f..1f, onChange = onG, decimals = 2, modifier = Modifier.weight(1f))
            DittoSliderField(value = b, range = 0f..1f, onChange = onB, decimals = 2, modifier = Modifier.weight(1f))
        }
    }
}
