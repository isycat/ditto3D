package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SelectField
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer

/** Skin weights about to be copied onto the mesh [target] from the mesh [source]. */
internal data class WeightTransfer(val target: Long, val source: Long)

internal object Ditto3dWeightTransfer {
    /** The meshes whose weights the active mesh could take. */
    fun sources(doc: Ditto3dDocument): List<SceneObjectInfo> {
        val target = doc.state.activeObject()?.takeIf { it.isMesh } ?: return emptyList()
        return sourcesFor(doc, target.id)
    }

    fun sourcesFor(doc: Ditto3dDocument, target: Long): List<SceneObjectInfo> =
        doc.state.order.mapNotNull { doc.state.objectById(it) }.filter { it.isMesh && it.id != target }

    fun open(doc: Ditto3dDocument) {
        val target = doc.operationTarget(doc.state.activeObjectId) ?: return
        val source = sources(doc).firstOrNull() ?: return
        doc.closeOpenTools()
        doc.liveOperation = LiveOperation(doc, target.id)
        choose(doc, WeightTransfer(target.id, source.id))
    }

    fun choose(doc: Ditto3dDocument, transfer: WeightTransfer) {
        doc.weightTransfer = transfer
        val label = Ditto3dStrings.rigGameTransferBtn()
        doc.liveOperation?.show(
            OperationResult(label, EditScope.mesh(transfer.target)) {
                val count = doc.primitives.production.weightTransfer(transfer.source, transfer.target)
                if (doc.rigSubMode == RigSubMode.WeightPaint) doc.syncWeightHeatmap()
                doc.requestRender()
                Ditto3dStrings.rigGameDoneWeights(count = count)
            },
        )
    }

    fun cancel(doc: Ditto3dDocument) {
        doc.weightTransfer = null
        doc.liveOperation?.cancel()
    }

    fun apply(doc: Ditto3dDocument, transfer: WeightTransfer) {
        if (doc.weightTransfer != transfer) return
        doc.weightTransfer = null
        doc.liveOperation?.keep()
    }
}

@Composable
internal fun WeightTransferPanel(doc: Ditto3dDocument, transfer: WeightTransfer) {
    val sources = Ditto3dWeightTransfer.sourcesFor(doc, transfer.target)
    OneOffPanel(
        title = Ditto3dStrings.rigGameTransferBtn(),
        onMain = { Ditto3dWeightTransfer.apply(doc, transfer) },
        onCancel = { Ditto3dWeightTransfer.cancel(doc) },
        modifier = Modifier.keepsPointer(),
        enabled = sources.any { it.id == transfer.source },
    ) {
        val from = Ditto3dStrings.rigGameTransferSrc()
        PropertyRow(from, tip = Ditto3dStrings.rigGameTransferTip()) {
            SelectField(
                options = sources.map { Option(it.id, it.name) },
                chosen = transfer.source,
                onChoose = { Ditto3dWeightTransfer.choose(doc, transfer.copy(source = it)) },
                name = from,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
