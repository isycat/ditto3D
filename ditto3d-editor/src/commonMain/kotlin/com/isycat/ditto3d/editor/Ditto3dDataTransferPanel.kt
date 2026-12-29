package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.core.MeshTransferFlags
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer

private const val MAX_TRANSFER_DIST = 10f

/** The mesh that attributes come from: the picked one, or the first other mesh of the scene. */
private fun DataTransfer.source(meshes: List<Option<Long>>): Long? =
    meshes.firstOrNull { it.value == sourceId }?.value ?: meshes.firstOrNull()?.value

/** Shows what [tool] copies while its panel is open. */
internal fun Ditto3dDocument.startTransfer(tool: DataTransfer) {
    operationTarget(tool.targetId) ?: return
    tool.result = LiveOperation(this, tool.targetId)
    showTransfer(tool)
}

internal fun Ditto3dDocument.showTransfer(tool: DataTransfer) {
    val source = tool.source(otherMeshes(tool.targetId))
    val flags = tool.flags
    val distance = tool.maxDistance
    val result = if (source == null || flags == 0) {
        null
    } else {
        OperationResult(Ditto3dStrings.transferApply(), EditScope.mesh(tool.targetId)) {
            val count = primitives.filters.transferMeshData(source, tool.targetId, flags, distance)
            refreshGeometryAfterEdit(tool.targetId)
            Ditto3dStrings.transferApplied(count)
        }
    }
    tool.result?.show(result)
}

@Composable
internal fun DataTransferPanel(doc: Ditto3dDocument, tool: DataTransfer) {
    val meshes = doc.otherMeshes(tool.targetId)
    val source = tool.source(meshes)
    OneOffPanel(
        title = Ditto3dStrings.transferSection(),
        onMain = doc::confirmEditTool,
        onCancel = doc::cancelEditTool,
        modifier = Modifier.keepsPointer(),
        main = Ditto3dStrings.transferApply(),
        enabled = source != null && tool.flags != 0,
    ) {
        if (source == null) {
            HintText(Ditto3dStrings.transferNoneHint())
        } else {
            SelectRow(
                name = Ditto3dStrings.transferSourceLabel(),
                options = meshes,
                chosen = source,
                onChoose = {
                    tool.sourceId = it
                    doc.showTransfer(tool)
                },
                tip = Ditto3dStrings.transferSourceTip(),
            )
            TransferFlagRows(tool) { doc.showTransfer(tool) }
            NumberRow(
                name = Ditto3dStrings.transferMaxDist(),
                value = tool.maxDistance,
                range = 0f..MAX_TRANSFER_DIST,
                onSet = {
                    tool.maxDistance = it
                    doc.showTransfer(tool)
                },
                reading = doc.sceneLength().reading,
                tip = Ditto3dStrings.transferMaxDistTip(),
            )
        }
    }
}

@Composable
private fun TransferFlagRows(tool: DataTransfer, onChange: () -> Unit) {
    val names = listOf(
        MeshTransferFlags.NORMALS to Ditto3dStrings.transferNormals(),
        MeshTransferFlags.UV0 to Ditto3dStrings.transferUvs(),
        MeshTransferFlags.COLOR0 to Ditto3dStrings.transferColors(),
        MeshTransferFlags.SKIN_WEIGHTS to Ditto3dStrings.transferWeights(),
        MeshTransferFlags.SCULPT_MASK to Ditto3dStrings.transferMask(),
        MeshTransferFlags.FACE_GROUPS to Ditto3dStrings.transferFaceGroups(),
    )
    for ((flag, name) in names) {
        SwitchRow(name, tool.flags and flag != 0, { on ->
            tool.flags = if (on) tool.flags or flag else tool.flags and flag.inv()
            onChange()
        })
    }
}
