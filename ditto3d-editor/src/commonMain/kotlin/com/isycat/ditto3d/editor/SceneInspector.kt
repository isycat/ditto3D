package com.isycat.ditto3d.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoNumberField
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.trackFocusedInput
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.LocalType
import toolkit.ui.Section
import toolkit.ui.TextInput

@Composable
internal fun InspectorScrollArea(modifier: Modifier, content: @Composable () -> Unit) {
    var labelWidth by remember { mutableStateOf(112.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 96.0..180.0) { labelWidth = it } }

    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        HintedScrollColumn(modifier, Modifier.padding(top = 0.dp, bottom = 8.dp)) {
            content()
        }
    }
}

object InspectorPanel {
    val SECTION_ORDER: List<String> = listOf("controls", "readouts")
}

@Composable
internal fun InspectorSection(
    title: String,
    icon: ImageVector,
    defaultCollapsed: Boolean = false,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var collapsed by remember { mutableStateOf(defaultCollapsed) }
    Box(Modifier.fillMaxWidth()) {
        Section(title = title, icon = icon, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                content()
            }
        }
        if (headerActions != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .height(SECTION_HEADER_ACTION_HEIGHT)
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                content = headerActions,
            )
        }
    }
}

private val SECTION_HEADER_ACTION_HEIGHT = 26.dp

/** Collapsible group nested inside a section, for settings that belong to the section's subject. */
@Composable
internal fun InspectorSubsection(title: String, defaultCollapsed: Boolean = true, content: @Composable () -> Unit) {
    var collapsed by remember { mutableStateOf(defaultCollapsed) }
    val colors = LocalColors.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(SECTION_HEADER_ACTION_HEIGHT)
                .clickable { collapsed = !collapsed },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.ChevronDown,
                size = 10.dp,
                tint = colors.textMuted,
                modifier = Modifier.rotate(if (collapsed) -90f else 0f),
            )
            Label(title, style = LocalType.current.small, color = colors.textSecondary)
        }
        if (!collapsed) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                content()
            }
        }
    }
}

@Composable
internal fun DpiMatchedSlider(
    value: Float,
    range: ClosedFloatingPointRange<Double>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    decimals: Int = 2,
    suffix: String = "",
    logScale: Boolean = false,
) {
    DittoSliderField(
        value = value,
        range = range.start.toFloat()..range.endInclusive.toFloat(),
        onChange = onChange,
        modifier = modifier,
        decimals = decimals,
        suffix = suffix,
        logScale = logScale,
    )
}

@Composable
internal fun DpiPercentSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Double> = 0.0..1.0,
) {
    DittoSliderField(
        value = (value * PERCENT_SCALE).toFloat(),
        range = (range.start * PERCENT_SCALE).toFloat()..(range.endInclusive * PERCENT_SCALE).toFloat(),
        onChange = { pct -> onChange((pct / PERCENT_SCALE).toFloat().coerceIn(range.start.toFloat(), range.endInclusive.toFloat())) },
        modifier = modifier,
        decimals = 0,
        suffix = "%",
    )
}

private const val PERCENT_SCALE = 100.0

@Composable
internal fun MeshEditInspectorSections(doc: SceneEditorDocument) {
    val colors = LocalColors.current
    val active = doc.state.activeObject()
    if (active == null) {
        EmptyMessage(Ditto3dStrings.inspectorNoSelection(), Modifier.fillMaxWidth().padding(20.dp))
        return
    }
    InspectorSection(title = Ditto3dStrings.inspectorSectionTransform(), icon = Icons.Move) {
        TippedFieldRow(Ditto3dStrings.inspectorFieldName(), "Display name of the selected object in the scene hierarchy.") {
            TextInput(
                value = active.name,
                onCommit = { next -> doc.renameObject(active.id, next) },
                selectOnFocus = true,
                modifier = Modifier.weight(1f).trackFocusedInput(),
            )
        }
        TippedFieldRow(
            Ditto3dStrings.inspectorFieldLocation(),
            "World-space center position (X, Y, Z). Drag to scrub or click to type an exact value.",
        ) {
            XyzNumberRow(
                x = active.location.x,
                y = active.location.y,
                z = active.location.z,
                step = 0.05,
                onChange = { nx, ny, nz -> doc.translateActiveTo(nx, ny, nz) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(
            Ditto3dStrings.inspectorFieldRotation(),
            "Object orientation in degrees (X, Y, Z). Drag to scrub or click to type.",
        ) {
            XyzNumberRow(
                x = active.rotationDeg.x,
                y = active.rotationDeg.y,
                z = active.rotationDeg.z,
                step = 1.0,
                onChange = { rx, ry, rz -> doc.rotateActiveTo(rx, ry, rz) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.inspectorFieldScale(), "Object scale multipliers along X, Y, and Z.") {
            XyzNumberRow(
                x = active.scale.x,
                y = active.scale.y,
                z = active.scale.z,
                step = 0.05,
                onChange = { sx, sy, sz -> doc.scaleActiveTo(sx, sy, sz) },
                modifier = Modifier.weight(1f),
            )
        }
        if (colors.text.alpha < 0f) Spacer(Modifier.height(0.dp))
    }
    if (active.isMesh) {
        if (doc is Ditto3dDocument) ObjectOrganicSection(doc, active.id)
        if (doc is Ditto3dDocument) ObjectModelingToolsSection(doc, active.id)
        ObjectModifiersSection(doc, active.id)
        if (doc is Ditto3dDocument) ObjectRetopoSection(doc, active.id)
        ObjectShapeKeysSection(doc, active.id)
        ObjectDataTransferSection(doc, active.id)
        if (doc is Ditto3dDocument) {
            ObjectPrintAuditSection(doc, active.id)
            ObjectLookdevSection(doc)
            ObjectCadBridgeSection(doc, active.id)
        }
    }
}

@Composable
private fun XyzNumberRow(
    x: Float,
    y: Float,
    z: Float,
    step: Double,
    onChange: (Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalColors.current
    val stepF = step.toFloat()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DittoNumberField(value = x, onChange = {
            onChange(it, y, z)
        }, step = stepF, decimals = 2, accent = colors.axisX, modifier = Modifier.weight(1f))
        DittoNumberField(value = y, onChange = {
            onChange(x, it, z)
        }, step = stepF, decimals = 2, accent = colors.axisY, modifier = Modifier.weight(1f))
        DittoNumberField(value = z, onChange = {
            onChange(x, y, it)
        }, step = stepF, decimals = 2, accent = colors.axisZ, modifier = Modifier.weight(1f))
    }
}
