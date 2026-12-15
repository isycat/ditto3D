package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem

private val GEO_TOP_CLEARANCE = 52.dp
private val GEO_INSPECTOR_MAX_H = 196.dp
private const val GEO_INSPECTOR_CORNER = 6
private const val GEO_P3 = 3
private const val GEO_P4 = 4
private const val GEO_P6 = 6
private const val GEO_P7 = 7
private const val GEO_P8 = 8
private const val MAX_SIZE = 10f
private const val MAX_SUBDIV = 4f
private const val MAX_SEGS = 64f
private const val MAX_TURNS = 12f
private const val MAX_RES = 128f
private const val MAX_NOISE_SCALE = 12f
private const val MAX_NOISE_AMP = 2f
private const val MAX_OCTAVES = 6f
private const val MAX_SEED = 100f
private const val MAX_THICK = 0.5f
private const val MAX_TUBE_R = 1f
private const val MAX_TUBE_SIDES = 32f
private const val MAX_PTS = 128f
private const val MAX_INST_SCALE = 3f
private const val MAX_MOVE = 6f
private const val MAX_ROT = 360f
private const val MIN_PRIM_R = 0.05f
private const val MIN_SEG = 3f
private const val MIN_THICK = 0.005f
private const val MIN_REMESH = 0.03f
private const val MAX_REMESH = 0.6f
private const val MIN_SCALE = 0.1f
private val BOOL_OPTIONS = listOf(0, 1, 2)
private const val ZOOM_PCT_SCALE = 100f

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GeoNodesWorkspace(doc: SceneEditorDocument, leftClearance: Dp, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val graph = doc.geoGraphState
    var presetMenuOpen by remember { mutableStateOf(false) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(colors.window)
            .padding(start = leftClearance, top = GEO_TOP_CLEARANCE, end = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box {
                Button(Ditto3dStrings.geoPresets()) { presetMenuOpen = true }
                if (presetMenuOpen) {
                    ActionBarPopupMenu(
                        onDismiss = { presetMenuOpen = false },
                        preferAbove = false,
                        items = listOf(
                            MenuItem(Ditto3dStrings.geoPresetNoise()) { doc.loadGeoNodesPreset("noise") },
                            MenuItem(Ditto3dStrings.geoPresetHelix()) { doc.loadGeoNodesPreset("helix") },
                            MenuItem(Ditto3dStrings.geoPresetScatter()) { doc.loadGeoNodesPreset("scatter") },
                            MenuItem(Ditto3dStrings.geoPresetBoolean()) { doc.loadGeoNodesPreset("boolean") },
                            MenuItem(Ditto3dStrings.geoPresetDual()) { doc.loadGeoNodesPreset("dual") },
                        ),
                    )
                }
            }
            Box {
                Button(Ditto3dStrings.geoAddNode()) { addMenuOpen = true }
                if (addMenuOpen) {
                    ActionBarPopupMenu(
                        onDismiss = { addMenuOpen = false },
                        preferAbove = false,
                        items = GeoNodeKind.entries.map { kind ->
                            MenuItem(kind.localizedLabel()) { doc.addGeoNode(kind) }
                        },
                    )
                }
            }
            Button(Ditto3dStrings.geoAutoLayout()) {
                doc.geoGraphState = doc.geoGraphState.autoLayout()
                doc.geoGraphDirty = true
            }
            Button("${(zoom * ZOOM_PCT_SCALE).toInt()}%") { zoom = 1f }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Checkbox(graph.autoEvaluate, onChange = { on ->
                    doc.geoGraphState = doc.geoGraphState.copy(autoEvaluate = on)
                    doc.geoGraphDirty = true
                    if (on) doc.evaluateGeoNodesGraph(spawnNew = false)
                })
                Label(Ditto3dStrings.geoLive(), style = LocalType.current.small, color = colors.textSecondary)
            }
            Button(Ditto3dStrings.geoBakeNew()) { doc.evaluateGeoNodesGraph(spawnNew = true) }
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            GeoNodesCanvas(doc, zoom = zoom, onZoomChange = { zoom = it }, modifier = Modifier.fillMaxSize())
        }

        GeoSelectedNodeInspector(doc, graph)
    }
}

@Composable
private fun GeoSelectedNodeInspector(doc: SceneEditorDocument, graph: GeoNodesGraphState) {
    val colors = LocalColors.current
    val selected = graph.selectedNodeId?.let { graph.nodeById(it) }
    val shape = RoundedCornerShape(GEO_INSPECTOR_CORNER.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = GEO_INSPECTOR_MAX_H)
            .clip(shape)
            .background(colors.panel)
            .border(1.dp, colors.border, shape)
            .padding(8.dp),
    ) {
        if (selected == null) {
            Label(Ditto3dStrings.geoSelectHint(), style = LocalType.current.small, color = colors.textMuted)
        } else {
            HintedScrollColumn(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Label(selected.kind.localizedLabel(), style = LocalType.current.heading, color = colors.text)
                    GeoNodeParamBody(doc, selected)
                }
            }
        }
    }
}

@Composable
private fun GeoNodeParamBody(doc: SceneEditorDocument, node: GeoNodeItem) {
    when (node.kind.category) {
        GeoNodeCategory.Primitives -> GeoPrimitiveParams(doc, node)
        GeoNodeCategory.Curves -> GeoCurveParams(doc, node)
        GeoNodeCategory.MeshOps -> GeoMeshOpParams(doc, node)
        GeoNodeCategory.Combine -> GeoCombineParams(doc, node)
    }
}

@Composable
private fun GeoPrimitiveParams(doc: SceneEditorDocument, node: GeoNodeItem) {
    val p = node.params
    when (node.kind) {
        GeoNodeKind.SceneObject -> {
            val meshOptions = listOf(0L) + doc.state.order.mapNotNull { doc.state.objectById(it) }
                .filter { it.isMesh && it.id != doc.geoGraphState.targetMeshId }
                .map { it.id }
            val currentId = decodeSceneMeshIdParams(node.params).takeIf { it in meshOptions } ?: 0L
            TippedFieldRow(Ditto3dStrings.geoParamSourceMesh(), Ditto3dStrings.geoParamSourceMesh()) {
                DittoDropdown(
                    selected = currentId,
                    options = meshOptions,
                    label = { id -> if (id == 0L) Ditto3dStrings.geoSourceNone() else doc.state.objectById(id)?.name ?: "#$id" },
                    onSelect = { id -> doc.setGeoSceneSourceMesh(node.id, id) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        GeoNodeKind.Cube -> GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamSize(), MIN_PRIM_R..MAX_SIZE, 2)
        GeoNodeKind.Icosphere -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoIntRow(doc, node, 1, Ditto3dStrings.geoParamSubdiv(), 0f..MAX_SUBDIV)
        }
        GeoNodeKind.UvSphere -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoIntRow(doc, node, 1, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
            GeoIntRow(doc, node, 2, Ditto3dStrings.geoParamResolution(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Cylinder, GeoNodeKind.Capsule -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoIntRow(doc, node, 2, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Cone -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), 0f..MAX_SIZE, 2)
            GeoFloatRow(doc, node, 2, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoIntRow(doc, node, GEO_P3, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Torus -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.geoParamMinorRadius(), MIN_PRIM_R..MAX_TUBE_R, 2)
            GeoIntRow(doc, node, 2, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Grid -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamSize(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.modParamWidth(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoIntRow(doc, node, 2, Ditto3dStrings.geoParamResolution(), 1f..MAX_SEGS)
        }
        else -> if (p.isEmpty()) Unit
    }
}

@Composable
private fun GeoCurveParams(doc: SceneEditorDocument, node: GeoNodeItem) {
    when (node.kind) {
        GeoNodeKind.CurveLine -> {
            GeoFloatRow(doc, node, GEO_P4, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoIntRow(doc, node, GEO_P6, Ditto3dStrings.geoParamResolution(), 2f..MAX_RES)
        }
        GeoNodeKind.CurveCircle -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoIntRow(doc, node, 1, Ditto3dStrings.geoParamResolution(), MIN_SEG..MAX_RES)
        }
        GeoNodeKind.CurveHelix -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, 2)
            GeoFloatRow(doc, node, 2, Ditto3dStrings.geoParamTurns(), 0.25f..MAX_TURNS, 2)
            GeoIntRow(doc, node, GEO_P3, Ditto3dStrings.geoParamResolution(), 4f..MAX_RES)
        }
        else -> Unit
    }
}

@Composable
private fun GeoMeshOpParams(doc: SceneEditorDocument, node: GeoNodeItem) {
    when (node.kind) {
        GeoNodeKind.Transform -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamTranslateX(), -MAX_MOVE..MAX_MOVE, 2)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.geoParamTranslateY(), -MAX_MOVE..MAX_MOVE, 2)
            GeoFloatRow(doc, node, 2, Ditto3dStrings.geoParamTranslateZ(), -MAX_MOVE..MAX_MOVE, 2)
            GeoFloatRow(doc, node, GEO_P4, Ditto3dStrings.geoParamRotateY(), -MAX_ROT..MAX_ROT, 0)
            TippedFieldRow(Ditto3dStrings.geoParamUniformScale(), Ditto3dStrings.geoParamUniformScale()) {
                DittoSliderField(
                    value = node.params[GEO_P6],
                    range = MIN_SCALE..MAX_INST_SCALE,
                    onChange = { s ->
                        doc.updateGeoNodeParam(node.id, GEO_P6, s)
                        doc.updateGeoNodeParam(node.id, GEO_P7, s)
                        doc.updateGeoNodeParam(node.id, GEO_P8, s)
                    },
                    decimals = 2,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        GeoNodeKind.SetPositionNoise -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamScale(), MIN_SCALE..MAX_NOISE_SCALE, 2)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.geoParamAmplitude(), -MAX_NOISE_AMP..MAX_NOISE_AMP, 3)
            GeoIntRow(doc, node, 2, Ditto3dStrings.geoParamOctaves(), 1f..MAX_OCTAVES)
            GeoIntRow(doc, node, GEO_P3, Ditto3dStrings.geoParamSeed(), 0f..MAX_SEED)
            GeoBoolRow(doc, node, GEO_P4, Ditto3dStrings.geoParamAlongNormal())
        }
        GeoNodeKind.Subdivide -> GeoIntRow(doc, node, 0, Ditto3dStrings.modParamLevels(), 1f..3f)
        GeoNodeKind.Solidify -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.modParamThickness(), MIN_THICK..MAX_THICK, 3)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.modParamOffset(), -1f..1f, 2)
        }
        GeoNodeKind.Extrude -> GeoFloatRow(doc, node, 0, Ditto3dStrings.modParamOffset(), -MAX_TUBE_R..MAX_TUBE_R, 2)
        GeoNodeKind.VoxelRemesh -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.modParamVoxelSize(), MIN_REMESH..MAX_REMESH, 3)
            GeoIntRow(doc, node, 1, Ditto3dStrings.modParamIterations(), 0f..MAX_OCTAVES)
        }
        GeoNodeKind.CurveToMesh -> {
            GeoFloatRow(doc, node, 0, Ditto3dStrings.geoParamProfileRadius(), MIN_THICK..MAX_TUBE_R, 3)
            GeoIntRow(doc, node, 1, Ditto3dStrings.geoParamProfileSides(), MIN_SEG..MAX_TUBE_SIDES)
            GeoBoolRow(doc, node, 2, Ditto3dStrings.geoParamCaps())
        }
        GeoNodeKind.DistributePoints -> {
            GeoIntRow(doc, node, 0, Ditto3dStrings.modParamCount(), 1f..MAX_PTS)
            GeoFloatRow(doc, node, 1, Ditto3dStrings.geoParamMinDist(), 0f..MAX_TUBE_R, 2)
            GeoIntRow(doc, node, 2, Ditto3dStrings.geoParamSeed(), 0f..MAX_SEED)
        }
        else -> Unit
    }
}

@Composable
private fun GeoCombineParams(doc: SceneEditorDocument, node: GeoNodeItem) {
    when (node.kind) {
        GeoNodeKind.BooleanOp -> {
            val labels = listOf(Ditto3dStrings.geoBoolUnion(), Ditto3dStrings.geoBoolDiff(), Ditto3dStrings.geoBoolIntersect())
            TippedFieldRow(Ditto3dStrings.geoParamBoolOp(), Ditto3dStrings.geoParamBoolOp()) {
                DittoPillSegmented(
                    selected = node.params[0].toInt().coerceIn(0, labels.lastIndex),
                    options = BOOL_OPTIONS,
                    label = { labels[it] },
                    onSelect = { op -> doc.updateGeoNodeParam(node.id, 0, op.toFloat()) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        GeoNodeKind.InstanceOnPoints -> {
            GeoBoolRow(doc, node, 0, Ditto3dStrings.geoParamAlign())
            GeoFloatRow(doc, node, 1, Ditto3dStrings.geoParamScaleMin(), MIN_SCALE..MAX_INST_SCALE, 2)
            GeoFloatRow(doc, node, 2, Ditto3dStrings.geoParamScaleMax(), MIN_SCALE..MAX_INST_SCALE, 2)
            GeoIntRow(doc, node, GEO_P4, Ditto3dStrings.geoParamSeed(), 0f..MAX_SEED)
        }
        else -> Unit
    }
}

@Composable
private fun GeoFloatRow(
    doc: SceneEditorDocument,
    node: GeoNodeItem,
    index: Int,
    label: String,
    range: ClosedFloatingPointRange<Float>,
    decimals: Int,
) {
    TippedFieldRow(label, label) {
        DittoSliderField(
            value = node.params.getOrElse(index) { 0f },
            range = range,
            onChange = { v -> doc.updateGeoNodeParam(node.id, index, v) },
            decimals = decimals,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GeoIntRow(doc: SceneEditorDocument, node: GeoNodeItem, index: Int, label: String, range: ClosedFloatingPointRange<Float>) {
    TippedFieldRow(label, label) {
        DittoSliderField(
            value = node.params.getOrElse(index) { 0f },
            range = range,
            onChange = { v -> doc.updateGeoNodeParam(node.id, index, v.toInt().toFloat()) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GeoBoolRow(doc: SceneEditorDocument, node: GeoNodeItem, index: Int, label: String) {
    TippedFieldRow(label, label) {
        Checkbox(
            checked = node.params.getOrElse(index) { 0f } >= 0.5f,
            onChange = { on -> doc.updateGeoNodeParam(node.id, index, if (on) 1f else 0f) },
        )
    }
}
