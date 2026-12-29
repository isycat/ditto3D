package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.ditto3d.core.MeshAuditReport
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val DEFAULT_REPAIR_EPS = 0.002f

internal data class ProductionPanelState(val auditMeshId: Long = 0L, val lastAudit: MeshAuditReport? = null)

internal object Ditto3dProductionTools {
    fun runAudit(doc: Ditto3dDocument, meshId: Long) {
        doc.context.scope.launch {
            val report = doc.primitives.production.auditMesh(meshId) ?: return@launch
            doc.productionState = ProductionPanelState(
                auditMeshId = meshId,
                lastAudit = report,
            )
        }
    }

    fun runRepairManifold(doc: Ditto3dDocument, meshId: Long) {
        doc.history.edit(Ditto3dStrings.auditRepair(), EditScope.mesh(meshId)) {
            val watertight = doc.primitives.production.repairManifold(meshId, DEFAULT_REPAIR_EPS)
            val report = doc.primitives.production.auditMesh(meshId)
            doc.productionState = doc.productionState.copy(auditMeshId = meshId, lastAudit = report)
            val msg = if (watertight) Ditto3dStrings.auditRepairedOk() else Ditto3dStrings.auditRepairedPartial()
            doc.refreshGeometryAfterEdit(meshId, msg)
        }
    }

    fun runWeightOp(doc: Ditto3dDocument, meshId: Long, label: String, op: suspend () -> Int) {
        doc.history.edit(label, EditScope.mesh(meshId)) {
            val count = op()
            doc.announce(Ditto3dStrings.rigGameDoneWeights(count = count))
            doc.requestRender()
        }
    }
}

/** Audits a mesh and shows what it found. */
internal fun Ditto3dDocument.openPrintAudit(meshId: Long) {
    openEditTool(PrintAudit(meshId))
    Ditto3dProductionTools.runAudit(this, meshId)
}

/** What the last audit found, if it was of [meshId]. */
internal fun Ditto3dDocument.auditOf(meshId: Long): MeshAuditReport? = productionState.takeIf { it.auditMeshId == meshId }?.lastAudit

internal fun MeshAuditReport.needsRepair(): Boolean = !isWatertight || nonManifoldEdges > 0 || degenerateTris > 0

@Composable
internal fun PrintAuditPanel(doc: Ditto3dDocument, meshId: Long) {
    val report = doc.auditOf(meshId)
    val mends = report?.needsRepair() == true
    OneOffPanel(
        title = Ditto3dStrings.auditSection(),
        onMain = doc::confirmEditTool,
        onCancel = if (mends) doc::cancelEditTool else null,
        cancel = Ditto.words.close,
        modifier = Modifier.keepsPointer(),
        main = if (mends) Ditto3dStrings.auditRepair() else Ditto.words.close,
    ) { if (report != null) AuditRows(report, doc.sceneLength()) }
}

@Composable
private fun AuditRows(report: MeshAuditReport, length: SceneLength) {
    fun area(squareMetres: Float) = length.shown(length.shown(squareMetres).toFloat()).toFloat()
    val watertight =
        if (report.isWatertight) Ditto3dStrings.auditWatertightYes() else Ditto3dStrings.auditWatertightNo(boundary = report.boundaryEdges)
    AuditRow(Ditto3dStrings.auditWatertight(), watertight)
    AuditRow(Ditto3dStrings.auditNonManifold(), report.nonManifoldEdges.toString())
    AuditRow(Ditto3dStrings.auditDegenerate(), report.degenerateTris.toString())
    AuditRow(Ditto3dStrings.auditArea(), groupedDigits(area(report.surfaceArea), 2), "${length.measure.symbol}²")
    AuditRow(
        name = Ditto3dStrings.auditVolume(),
        value = groupedDigits(length.shown(area(abs(report.signedVolume))).toFloat(), 2),
        unit = "${length.measure.symbol}³",
    )
}

@Composable
private fun AuditRow(name: String, value: String, unit: String = "") = PropertyRow(name) { ReadValue(value, unit = unit) }
