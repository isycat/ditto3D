package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.MeshTransferFlags
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private const val MAX_TRANSFER_DIST = 10f
private val TRANSFER_ROW_GAP = 6.dp

@Composable
internal fun ObjectDataTransferSection(doc: SceneEditorDocument, targetMeshId: Long) {
    val sources = doc.state.objectsById.values.filter { it.isMesh && it.id != targetMeshId }
    var selectedSourceId by remember(targetMeshId, sources.size) { mutableStateOf(sources.firstOrNull()?.id) }
    val selectedSource = sources.firstOrNull { it.id == selectedSourceId } ?: sources.firstOrNull()
    var flags by remember { mutableIntStateOf(MeshTransferFlags.ALL) }
    var maxDistance by remember { mutableFloatStateOf(0f) }

    InspectorSection(title = Ditto3dStrings.transferSection(), icon = Icons.Layers, defaultCollapsed = true) {
        if (selectedSource == null) {
            Label(Ditto3dStrings.transferNoneHint(), style = LocalType.current.small, color = LocalColors.current.textMuted)
            return@InspectorSection
        }
        TippedFieldRow(Ditto3dStrings.transferSourceLabel(), Ditto3dStrings.transferSourceTip()) {
            DittoDropdown(
                selected = selectedSource,
                options = sources,
                label = { it.name },
                onSelect = { selectedSourceId = it.id },
                modifier = Modifier.weight(1f),
            )
        }
        TransferFlagRows(flags) { flags = it }
        TippedFieldRow(Ditto3dStrings.transferMaxDist(), Ditto3dStrings.transferMaxDistTip()) {
            DittoSliderField(
                value = maxDistance,
                range = 0f..MAX_TRANSFER_DIST,
                onChange = { maxDistance = it },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
        Button(
            text = Ditto3dStrings.transferApply(),
            enabled = flags != 0,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val srcId = selectedSource.id
            val mask = flags
            val dist = maxDistance
            doc.context.scope.launch {
                val count = doc.primitives.filters.transferMeshData(srcId, targetMeshId, mask, dist)
                doc.refreshGeometryAfterEdit(targetMeshId)
                doc.announce(Ditto3dStrings.transferApplied(count))
            }
        }
    }
}

@Composable
private fun TransferFlagRows(flags: Int, onChange: (Int) -> Unit) {
    fun toggle(bit: Int, on: Boolean) = onChange(if (on) flags or bit else flags and bit.inv())

    TransferFlagPair(
        leftLabel = Ditto3dStrings.transferNormals(),
        leftChecked = (flags and MeshTransferFlags.NORMALS) != 0,
        onLeft = { toggle(MeshTransferFlags.NORMALS, it) },
        rightLabel = Ditto3dStrings.transferUvs(),
        rightChecked = (flags and MeshTransferFlags.UV0) != 0,
        onRight = { toggle(MeshTransferFlags.UV0, it) },
    )
    TransferFlagPair(
        leftLabel = Ditto3dStrings.transferColors(),
        leftChecked = (flags and MeshTransferFlags.COLOR0) != 0,
        onLeft = { toggle(MeshTransferFlags.COLOR0, it) },
        rightLabel = Ditto3dStrings.transferWeights(),
        rightChecked = (flags and MeshTransferFlags.SKIN_WEIGHTS) != 0,
        onRight = { toggle(MeshTransferFlags.SKIN_WEIGHTS, it) },
    )
    TransferFlagPair(
        leftLabel = Ditto3dStrings.transferMask(),
        leftChecked = (flags and MeshTransferFlags.SCULPT_MASK) != 0,
        onLeft = { toggle(MeshTransferFlags.SCULPT_MASK, it) },
        rightLabel = Ditto3dStrings.transferFaceGroups(),
        rightChecked = (flags and MeshTransferFlags.FACE_GROUPS) != 0,
        onRight = { toggle(MeshTransferFlags.FACE_GROUPS, it) },
    )
}

@Composable
private fun TransferFlagPair(
    leftLabel: String,
    leftChecked: Boolean,
    onLeft: (Boolean) -> Unit,
    rightLabel: String,
    rightChecked: Boolean,
    onRight: (Boolean) -> Unit,
) {
    val textStyle = LocalType.current.small
    val textColor = LocalColors.current.text
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TRANSFER_ROW_GAP)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Checkbox(leftChecked, onChange = onLeft)
            Label(leftLabel, style = textStyle, color = textColor)
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Checkbox(rightChecked, onChange = onRight)
            Label(rightLabel, style = textStyle, color = textColor)
        }
    }
}
