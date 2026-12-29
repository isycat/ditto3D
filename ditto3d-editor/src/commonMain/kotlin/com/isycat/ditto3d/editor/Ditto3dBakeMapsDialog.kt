package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.CheckRow
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BakeAoOcclusion
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.kernel.BakeMatchMode

private val BAKE_AO_RAYS = listOf(8, 16, 32, 64)
private val BAKE_DILATION_PX = listOf(2, 4, 8, 16)
private val CAGE_DISTANCES = 0.005f..1f
private const val DEFAULT_MANUAL_CAGE = 0.08f
private val BAKE_LABELS = 132.dp
private const val MAPS_IN_A_ROW = 2
private const val MATCH_BY_NAME_SOURCE = -1L
private const val MATCH_CAGE_BY_NAME = -1L
private const val MAX_SUMMARY_NAMES = 3

private enum class BakeCageMode { AUTOMATIC, MANUAL, MESH }

private data class BakeDialogDraft(
    val highPolyMeshId: Long,
    val aoOcclusion: BakeAoOcclusion,
    val resolution: Int,
    val cageMode: BakeCageMode,
    val manualCage: Float,
    val cageMeshId: Long,
    val aoRays: Int,
    val seamDilationPx: Int,
    val mapMask: Int,
)

@Composable
internal fun BakeMeshMapsDialog(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()
    val targetId = active?.id
    val allMeshes = remember(doc.state.objectsById, doc.state.order) {
        doc.state.order.mapNotNull { doc.state.objectsById[it] }
    }
    val otherMeshes = remember(allMeshes, targetId) { allMeshes.filter { it.id != targetId } }
    val matchedPairs = remember(allMeshes) { matchAllBakePairs(allMeshes) }
    val canMatchByName = matchedPairs.isNotEmpty() || otherMeshes.isNotEmpty()
    val matchedCage = remember(active, otherMeshes) { active?.let { cageMeshFor(it, otherMeshes) } }
    val hasMatchedPairCage = remember(matchedPairs) { matchedPairs.any { it.cage != null } }
    var draft by remember(targetId, matchedPairs.size, matchedCage?.id, hasMatchedPairCage) {
        val defaultSource = when {
            matchedPairs.size > 1 -> MATCH_BY_NAME_SOURCE
            else -> active?.let { highPolySourceFor(it, otherMeshes) }?.id ?: 0L
        }
        val defaultCageId = when {
            defaultSource == MATCH_BY_NAME_SOURCE && hasMatchedPairCage -> MATCH_CAGE_BY_NAME
            matchedCage != null -> matchedCage.id
            else -> otherMeshes.firstOrNull()?.id ?: 0L
        }
        val defaultCageMode = if (
            (defaultSource == MATCH_BY_NAME_SOURCE && hasMatchedPairCage) || matchedCage != null
        ) {
            BakeCageMode.MESH
        } else {
            BakeCageMode.AUTOMATIC
        }
        mutableStateOf(
            BakeDialogDraft(
                highPolyMeshId = defaultSource,
                aoOcclusion = BakeAoOcclusion.ALWAYS,
                resolution = doc.state.paintBrush.textureResolution.takeIf { it in paintSizes }
                    ?: paintSizes[1],
                cageMode = defaultCageMode,
                manualCage = DEFAULT_MANUAL_CAGE,
                cageMeshId = defaultCageId,
                aoRays = BakeHighPolyParams.DEFAULT_AO_RAYS,
                seamDilationPx = BakeHighPolyParams.DEFAULT_SEAM_DILATION_PX,
                mapMask = BakeMapFlags.ALL,
            ),
        )
    }

    val canBake = draft.mapMask != 0 && (targetId != null || (draft.highPolyMeshId == MATCH_BY_NAME_SOURCE && matchedPairs.isNotEmpty()))

    Dialog(
        title = Ditto3dStrings.bakeDialogTitle(),
        main = Ditto3dStrings.bakeActionBake(),
        onMain = {
            doc.bakeMapsDialogOpen = false
            doc.studio.bakeMaterialMaps(draft.request(active, allMeshes, otherMeshes, matchedPairs))
        },
        onCancel = { doc.bakeMapsDialogOpen = false },
        width = DialogWidth.Form,
        enabled = canBake,
    ) {
        PropertyRows(column = remember { LabelColumn(BAKE_LABELS) }) {
            BakeSourceRows(
                targetLabel = targetSummary(active, draft, matchedPairs),
                others = otherMeshes,
                canMatchByName = canMatchByName,
                draft = draft,
            ) { draft = it }
            if (draft.highPolyMeshId == MATCH_BY_NAME_SOURCE) {
                ButtonsChoice(
                    Ditto3dStrings.bakeAoOcclusionLabel(),
                    Ditto3dStrings.bakeAoOcclusionTip(),
                    BakeAoOcclusion.entries,
                    draft.aoOcclusion,
                    { mode ->
                        if (mode == BakeAoOcclusion.ALWAYS) {
                            Ditto3dStrings.bakeAoOcclusionAlways()
                        } else {
                            Ditto3dStrings.bakeAoOcclusionSameName()
                        }
                    },
                ) { draft = draft.copy(aoOcclusion = it) }
            }
            BakeCageRows(draft, otherMeshes, hasMatchedPairCage || matchedCage != null, doc.sceneLength()) { draft = it }
            ButtonsChoice(Ditto3dStrings.bakeAoRaysLabel(), Ditto3dStrings.bakeAoRaysTip(), BAKE_AO_RAYS, draft.aoRays, { "$it" }) {
                draft = draft.copy(aoRays = it)
            }
            SelectRow(
                Ditto3dStrings.bakeDilationLabel(),
                BAKE_DILATION_PX.map { Option(it, "$it px") },
                draft.seamDilationPx,
                { draft = draft.copy(seamDilationPx = it) },
                Ditto3dStrings.bakeDilationTip(),
            )
            ButtonsChoice(
                Ditto3dStrings.bakeNormalFormatLabel(),
                Ditto3dStrings.bakeNormalFormatTip(),
                NormalMapFormat.entries,
                doc.state.projectSettings.normalMapFormat,
                NormalMapFormat::label,
            ) { format -> doc.updateProjectSettings { it.copy(normalMapFormat = format) } }
            BakeMapChecks(draft.mapMask) { flag -> draft = draft.copy(mapMask = draft.mapMask xor flag) }
        }
    }
}

private fun targetSummary(active: SceneObjectInfo?, draft: BakeDialogDraft, matchedPairs: List<BakePartPair>): String {
    if (draft.highPolyMeshId != MATCH_BY_NAME_SOURCE || matchedPairs.size <= 1) return active?.name ?: "-"
    val shown = matchedPairs.take(MAX_SUMMARY_NAMES).joinToString(", ") { it.low.name }
    val names = if (matchedPairs.size > MAX_SUMMARY_NAMES) "$shown, ..." else shown
    return Ditto3dStrings.bakeMatchedSummary(count = matchedPairs.size, names = names)
}

private fun BakeDialogDraft.request(
    active: SceneObjectInfo?,
    allMeshes: List<SceneObjectInfo>,
    otherMeshes: List<SceneObjectInfo>,
    matchedPairs: List<BakePartPair>,
): BakeMapsRequest {
    val cageDistance = if (cageMode == BakeCageMode.MANUAL) manualCage else BakeHighPolyParams.AUTOMATIC_CAGE
    val singleCageId = when {
        cageMode != BakeCageMode.MESH -> 0L
        cageMeshId == MATCH_CAGE_BY_NAME -> active?.let { cageMeshFor(it, otherMeshes) }?.id ?: 0L
        else -> cageMeshId
    }
    if (highPolyMeshId != MATCH_BY_NAME_SOURCE) {
        return BakeMapsRequest(
            highPolyMeshId = highPolyMeshId,
            resolution = resolution,
            cageExtrusion = cageDistance,
            aoRays = aoRays,
            seamDilationPx = seamDilationPx,
            mapMask = mapMask,
            cageMeshId = singleCageId,
        )
    }
    if (matchedPairs.isNotEmpty()) {
        val targets = matchedPairs.map { pair ->
            val partCageId = when {
                cageMode != BakeCageMode.MESH -> 0L
                cageMeshId == MATCH_CAGE_BY_NAME -> pair.cage?.id ?: 0L
                else -> cageMeshId
            }
            BakePartTarget(
                meshId = pair.low.id,
                highPolyMeshIds = pair.highs.map { it.id },
                occluderMeshIds = aoOccludersFor(pair, allMeshes, aoOcclusion),
                cageMeshId = partCageId,
            )
        }
        return BakeMapsRequest(
            resolution = resolution,
            cageExtrusion = cageDistance,
            aoRays = aoRays,
            seamDilationPx = seamDilationPx,
            mapMask = mapMask,
            matchMode = BakeMatchMode.BY_NAME,
            aoOcclusion = aoOcclusion,
            partTargets = targets,
        )
    }
    val fallbackHighs = active?.let { highPolySourcesFor(it, otherMeshes) }.orEmpty().ifEmpty { otherMeshes }
    return BakeMapsRequest(
        highPolyMeshId = fallbackHighs.firstOrNull()?.id ?: 0L,
        resolution = resolution,
        cageExtrusion = cageDistance,
        aoRays = aoRays,
        seamDilationPx = seamDilationPx,
        mapMask = mapMask,
        highPolyMeshIds = fallbackHighs.map { it.id },
        matchMode = BakeMatchMode.BY_NAME,
        aoOcclusion = aoOcclusion,
        cageMeshId = singleCageId,
    )
}

@Composable
private fun <T> ButtonsChoice(name: String, tip: String, options: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) =
    PropertyRow(name, tip = tip) {
        ButtonGroup(options.map { Choice(it, label(it)) }, chosen, onChoose, Modifier.weight(1f), fill = true)
    }

@Composable
private fun BakeSourceRows(
    targetLabel: String,
    others: List<SceneObjectInfo>,
    canMatchByName: Boolean,
    draft: BakeDialogDraft,
    onChange: (BakeDialogDraft) -> Unit,
) {
    PropertyRow(Ditto3dStrings.bakeTargetLabel(), tip = Ditto3dStrings.bakeTargetTip()) { Text(targetLabel, Modifier.weight(1f)) }
    val matchOption = if (canMatchByName) listOf(Option(MATCH_BY_NAME_SOURCE, Ditto3dStrings.bakeMatchByNameOption())) else emptyList()
    SelectRow(
        Ditto3dStrings.bakeHighpolyLabel(),
        matchOption + listOf(Option(0L, Ditto3dStrings.bakeSelfOption())) + others.map { Option(it.id, it.name) },
        draft.highPolyMeshId,
        { onChange(draft.copy(highPolyMeshId = it)) },
        Ditto3dStrings.bakeHighpolyTip(),
    )
    SelectRow(
        Ditto3dStrings.bakeResolutionLabel(),
        paintSizes.map { Option(it, "$it px") },
        draft.resolution,
        { onChange(draft.copy(resolution = it)) },
        Ditto3dStrings.bakeResolutionTip(),
    )
}

@Composable
private fun BakeCageRows(
    draft: BakeDialogDraft,
    others: List<SceneObjectInfo>,
    canMatchCageByName: Boolean,
    length: SceneLength,
    onChange: (BakeDialogDraft) -> Unit,
) {
    val modes = if (others.isNotEmpty()) BakeCageMode.entries else listOf(BakeCageMode.AUTOMATIC, BakeCageMode.MANUAL)
    ButtonsChoice(
        Ditto3dStrings.bakeCageLabel(),
        Ditto3dStrings.bakeCageTip(),
        modes,
        draft.cageMode.takeIf { it in modes } ?: BakeCageMode.AUTOMATIC,
        { mode ->
            when (mode) {
                BakeCageMode.AUTOMATIC -> Ditto3dStrings.bakeCageAutomatic()
                BakeCageMode.MANUAL -> Ditto3dStrings.bakeCageManual()
                BakeCageMode.MESH -> Ditto3dStrings.bakeCageMesh()
            }
        },
    ) { mode ->
        val nextCageId = if (mode == BakeCageMode.MESH && draft.cageMeshId == 0L) {
            if (canMatchCageByName) MATCH_CAGE_BY_NAME else others.firstOrNull()?.id ?: 0L
        } else {
            draft.cageMeshId
        }
        onChange(draft.copy(cageMode = mode, cageMeshId = nextCageId))
    }
    when (draft.cageMode) {
        BakeCageMode.AUTOMATIC -> Unit
        BakeCageMode.MANUAL -> LengthRow(
            Ditto3dStrings.bakeCageDistanceLabel(),
            Ditto3dStrings.bakeCageDistanceTip(),
            draft.manualCage,
            { onChange(draft.copy(manualCage = it)) },
            CAGE_DISTANCES,
            length,
        )
        BakeCageMode.MESH -> {
            val matchOpt = if (canMatchCageByName || draft.highPolyMeshId == MATCH_BY_NAME_SOURCE) {
                listOf(Option(MATCH_CAGE_BY_NAME, Ditto3dStrings.bakeCageMatchByName()))
            } else {
                emptyList()
            }
            val options = matchOpt + others.map { Option(it.id, it.name) }
            val chosen = options.firstOrNull { it.value == draft.cageMeshId }?.value ?: options.firstOrNull()?.value ?: 0L
            SelectRow(
                Ditto3dStrings.bakeCageMeshLabel(),
                options,
                chosen,
                { onChange(draft.copy(cageMeshId = it)) },
                Ditto3dStrings.bakeCageMeshTip(),
            )
        }
    }
}

@Composable
private fun BakeMapChecks(mapMask: Int, onToggle: (Int) -> Unit) {
    val maps = listOf(
        BakeMapFlags.TANGENT_NORMAL to Ditto3dStrings.bakeMapTangentNormal(),
        BakeMapFlags.AO to Ditto3dStrings.bakeMapAo(),
        BakeMapFlags.CURVATURE to Ditto3dStrings.bakeMapCurvature(),
        BakeMapFlags.WORLD_NORMAL to Ditto3dStrings.bakeMapWorldNormal(),
        BakeMapFlags.BENT_NORMAL to Ditto3dStrings.bakeMapBentNormal(),
        BakeMapFlags.THICKNESS to Ditto3dStrings.bakeMapThickness(),
        BakeMapFlags.POSITION to Ditto3dStrings.bakeMapPosition(),
        BakeMapFlags.ID_MAP to Ditto3dStrings.bakeMapId(),
        BakeMapFlags.HEIGHT to Ditto3dStrings.bakeMapHeight(),
    )
    Text(
        Ditto3dStrings.bakeMapsSection(),
        Modifier.padding(top = 6.dp),
        Ditto.type.small.copy(fontWeight = FontWeight.SemiBold),
    )
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp), maxItemsInEachRow = MAPS_IN_A_ROW) {
        maps.forEach { (flag, name) -> CheckRow(name, (mapMask and flag) != 0, { onToggle(flag) }, Modifier.weight(1f)) }
        if (maps.size % MAPS_IN_A_ROW != 0) Spacer(Modifier.weight(1f))
    }
}
