package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.CadFaceProvenance
import com.isycat.ditto3d.core.EnvironmentLookdevPreset
import com.isycat.ditto3d.core.MeshAuditReport
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.formatFixed
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.model.Edit
import kotlin.math.abs

private const val DEFAULT_REPAIR_EPS = 0.002f
private const val MIN_EXPOSURE = 0.4f
private const val MAX_EXPOSURE = 2.0f
private const val GAME_MAX_BONES = 4
private const val SAMPLE_CAD_BODY_ID = 101L
private const val SAMPLE_CAD_FACE_COUNT = 6

private val SAMPLE_CAD_POSITIONS = floatArrayOf(
    -1f, 0f, -1f, 1f, 0f, -1f, 1f, 2f, -1f, -1f, 2f, -1f,
    -1f, 0f, 1f, 1f, 0f, 1f, 1f, 2f, 1f, -1f, 2f, 1f,
)
private val SAMPLE_CAD_INDICES = intArrayOf(
    0, 2, 1, 0, 3, 2,
    4, 5, 6, 4, 6, 7,
    0, 1, 5, 0, 5, 4,
    3, 7, 6, 3, 6, 2,
    0, 4, 7, 0, 7, 3,
    1, 2, 6, 1, 6, 5,
)
private val SAMPLE_CAD_FACE_IDS = intArrayOf(1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6)

internal data class ProductionPanelState(
    val auditMeshId: Long = 0L,
    val lastAudit: MeshAuditReport? = null,
    val cadMeshId: Long = 0L,
    val cadProvenance: CadFaceProvenance? = null,
)

internal object Ditto3dProductionTools {
    fun runAudit(doc: Ditto3dDocument, meshId: Long) {
        doc.context.scope.launch {
            val report = doc.primitives.production.auditMesh(meshId) ?: return@launch
            val prov = doc.primitives.production.cadProvenanceOfFace(meshId, 0)
            doc.productionState = ProductionPanelState(
                auditMeshId = meshId,
                lastAudit = report,
                cadMeshId = meshId,
                cadProvenance = prov,
            )
        }
    }

    fun runRepairManifold(doc: Ditto3dDocument, meshId: Long) {
        doc.context.scope.launch {
            val watertight = doc.primitives.production.repairManifold(meshId, DEFAULT_REPAIR_EPS)
            val report = doc.primitives.production.auditMesh(meshId)
            doc.productionState = doc.productionState.copy(auditMeshId = meshId, lastAudit = report)
            val msg = if (watertight) Ditto3dStrings.auditRepairedOk() else Ditto3dStrings.auditRepairedPartial()
            doc.refreshGeometryAfterEdit(meshId, msg)
        }
    }

    fun ingestCadSampleSolid(doc: Ditto3dDocument) {
        doc.context.scope.launch {
            val newId = doc.primitives.ingestCadTessellation(
                bodyId = SAMPLE_CAD_BODY_ID,
                positions = SAMPLE_CAD_POSITIONS,
                normals = null,
                indices = SAMPLE_CAD_INDICES,
                cadFaceIds = SAMPLE_CAD_FACE_IDS,
            )
            if (newId <= 0L) return@launch
            val info = doc.primitives.objectInfo(newId, "CAD Solid #$SAMPLE_CAD_BODY_ID")
            val prov = doc.primitives.production.cadProvenanceOfFace(newId, 0)
            doc.undo.perform(
                object : Edit {
                    override val name: String = Ditto3dStrings.cadBridgeIngest()
                    override fun apply() {
                        doc.state = doc.state.withAddedObject(info, select = true)
                        doc.productionState = doc.productionState.copy(cadMeshId = newId, cadProvenance = prov)
                        doc.requestRender()
                    }
                    override fun revert() {
                        doc.state = doc.state.withRemovedObject(newId)
                        doc.requestRender()
                    }
                },
            )
        }
    }

    fun selectCadFace(doc: Ditto3dDocument, meshId: Long, bodyId: Long, cadFaceId: Int) {
        doc.context.scope.launch {
            val count = doc.primitives.production.cadSelectByFace(meshId, bodyId, cadFaceId)
            doc.announce(Ditto3dStrings.cadBridgeSelected(count = count))
            doc.requestRender()
        }
    }

    fun runWeightOp(doc: Ditto3dDocument, op: suspend () -> Int) {
        doc.context.scope.launch {
            val count = op()
            doc.announce(Ditto3dStrings.rigGameDoneWeights(count = count))
            doc.requestRender()
        }
    }
}

@Composable
internal fun ObjectPrintAuditSection(doc: Ditto3dDocument, meshId: Long) {
    val colors = LocalColors.current
    val type = LocalType.current
    val report = doc.productionState.takeIf { it.auditMeshId == meshId }?.lastAudit
    InspectorSection(title = Ditto3dStrings.auditSection(), icon = Icons.Tools, defaultCollapsed = true) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(Ditto3dStrings.auditRun(), modifier = Modifier.weight(1f)) {
                    Ditto3dProductionTools.runAudit(doc, meshId)
                }
                Button(Ditto3dStrings.auditRepair(), modifier = Modifier.weight(1f)) {
                    Ditto3dProductionTools.runRepairManifold(doc, meshId)
                }
            }
            if (report != null) {
                val statusText = if (report.isWatertight) {
                    Ditto3dStrings.auditStatusWatertight()
                } else {
                    Ditto3dStrings.auditStatusOpen(boundary = report.boundaryEdges)
                }
                Label(
                    statusText,
                    style = type.small,
                    color = if (report.isWatertight) colors.accent else colors.text,
                )
                Label(
                    Ditto3dStrings.auditMetrics(nonManifold = report.nonManifoldEdges, degen = report.degenerateTris),
                    style = type.small,
                    color = colors.textMuted,
                )
                Label(
                    Ditto3dStrings.auditMeasure(
                        area = formatFixed(report.surfaceArea, 2),
                        vol = formatFixed(abs(report.signedVolume), 2),
                    ),
                    style = type.small,
                    color = colors.textMuted,
                )
            }
        }
    }
}

@Composable
internal fun ObjectLookdevSection(doc: Ditto3dDocument) {
    val prefs = doc.state.viewportPrefs
    InspectorSection(title = Ditto3dStrings.lookdevSection(), icon = Icons.Orbit, defaultCollapsed = true) {
        TippedFieldRow(Ditto3dStrings.lookdevEnvLabel(), Ditto3dStrings.lookdevEnvTip()) {
            DittoDropdown(
                selected = prefs.environmentPreset,
                options = EnvironmentLookdevPreset.entries,
                label = { env ->
                    when (env) {
                        EnvironmentLookdevPreset.StudioNeutral -> Ditto3dStrings.lookdevEnvNeutral()
                        EnvironmentLookdevPreset.StudioWarm -> Ditto3dStrings.lookdevEnvWarm()
                        EnvironmentLookdevPreset.OutdoorDay -> Ditto3dStrings.lookdevEnvOutdoor()
                        EnvironmentLookdevPreset.SunsetGolden -> Ditto3dStrings.lookdevEnvSunset()
                        EnvironmentLookdevPreset.DarkRim -> Ditto3dStrings.lookdevEnvDark()
                    }
                },
                onSelect = { env ->
                    doc.state = doc.state.copy(viewportPrefs = prefs.copy(environmentPreset = env))
                    doc.requestRender()
                },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.lookdevExposureLabel(), Ditto3dStrings.lookdevExposureTip()) {
            DittoSliderField(
                value = prefs.iblExposure,
                range = MIN_EXPOSURE..MAX_EXPOSURE,
                onChange = { v ->
                    doc.state = doc.state.copy(viewportPrefs = prefs.copy(iblExposure = v))
                    doc.requestRender()
                },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun ObjectCadBridgeSection(doc: Ditto3dDocument, meshId: Long) {
    val colors = LocalColors.current
    val type = LocalType.current
    val prov = doc.productionState.takeIf { it.cadMeshId == meshId }?.cadProvenance
    var selectedFaceId by remember(meshId) { mutableIntStateOf(1) }
    InspectorSection(title = Ditto3dStrings.cadBridgeSection(), icon = Icons.Link, defaultCollapsed = true) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (prov != null) {
                Label(
                    Ditto3dStrings.cadBridgeProvenance(body = prov.bodyId.toInt(), face = prov.faceId),
                    style = type.small,
                    color = colors.accent,
                )
                TippedFieldRow(Ditto3dStrings.cadBridgeFaceLabel(), Ditto3dStrings.cadBridgeFaceTip()) {
                    DittoDropdown(
                        selected = selectedFaceId,
                        options = (1..SAMPLE_CAD_FACE_COUNT).toList(),
                        label = { "#$it" },
                        onSelect = { selectedFaceId = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                Button(Ditto3dStrings.cadBridgeSelect(), modifier = Modifier.fillMaxWidth()) {
                    Ditto3dProductionTools.selectCadFace(doc, meshId, prov.bodyId, selectedFaceId)
                }
            } else {
                Label(Ditto3dStrings.cadBridgeNone(), style = type.small, color = colors.textMuted)
            }
            Button(Ditto3dStrings.cadBridgeIngest(), modifier = Modifier.fillMaxWidth()) {
                Ditto3dProductionTools.ingestCadSampleSolid(doc)
            }
        }
    }
}

@Composable
internal fun RigGameAssetSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh } ?: return
    val others = doc.state.order.mapNotNull { doc.state.objectsById[it] }.filter { it.isMesh && it.id != active.id }
    var srcId by remember(active.id) { mutableLongStateOf(others.firstOrNull()?.id ?: 0L) }
    val options = listOf(0L) + others.map { it.id }
    val names = others.associate { it.id to it.name }
    InspectorSection(title = Ditto3dStrings.rigGameSection(), icon = Icons.Tools) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(Ditto3dStrings.rigGameMirror(), modifier = Modifier.weight(1f)) {
                    val bIdx = doc.selectedBoneIndex.coerceAtLeast(0)
                    Ditto3dProductionTools.runWeightOp(doc) {
                        doc.primitives.production.weightMirrorGroup(active.id, bIdx, bIdx, autoNormalize = true)
                    }
                }
                Button(Ditto3dStrings.rigGameNormalize(), modifier = Modifier.weight(1f)) {
                    Ditto3dProductionTools.runWeightOp(doc) {
                        doc.primitives.production.weightNormalizeAll(active.id, -1)
                    }
                }
            }
            Button(Ditto3dStrings.rigGameLimit4(), modifier = Modifier.fillMaxWidth()) {
                Ditto3dProductionTools.runWeightOp(doc) {
                    doc.primitives.production.weightLimitTotal(active.id, GAME_MAX_BONES)
                }
            }
            TippedFieldRow(Ditto3dStrings.rigGameTransferSrc(), Ditto3dStrings.rigGameTransferTip()) {
                DittoDropdown(
                    selected = srcId.takeIf { it in options } ?: 0L,
                    options = options,
                    label = { id -> if (id == 0L) Ditto3dStrings.modTargetNone() else (names[id] ?: "#$id") },
                    onSelect = { srcId = it },
                    modifier = Modifier.weight(1f),
                )
            }
            Button(Ditto3dStrings.rigGameTransferBtn(), modifier = Modifier.fillMaxWidth(), enabled = srcId > 0L) {
                Ditto3dProductionTools.runWeightOp(doc) {
                    doc.primitives.production.weightTransfer(srcId, active.id)
                }
            }
        }
    }
}
