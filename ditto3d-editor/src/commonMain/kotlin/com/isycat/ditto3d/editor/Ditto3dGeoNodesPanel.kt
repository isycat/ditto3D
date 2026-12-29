package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.AxisField
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Part
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private const val GEO_P3 = 3
private const val GEO_P4 = 4
private const val GEO_P6 = 6
private const val GEO_P7 = 7
private const val GEO_P8 = 8
private const val MAX_SIZE = 10f
private const val MAX_SUBDIV = 4
private const val MAX_SEGS = 64
private const val MAX_TURNS = 12f
private const val MAX_RES = 128
private const val MAX_NOISE_SCALE = 12f
private const val MAX_NOISE_AMP = 2f
private const val MAX_OCTAVES = 6
private const val MAX_SEED = 100
private const val MAX_THICK = 0.5f
private const val MAX_TUBE_R = 1f
private const val MAX_TUBE_SIDES = 32
private const val MAX_PTS = 128
private const val MAX_INST_SCALE = 3f
private const val MAX_MOVE = 6f
private const val MAX_ROT = 360f
private const val MIN_PRIM_R = 0.05f
private const val MIN_SEG = 3
private const val MIN_THICK = 0.005f
private const val MIN_REMESH = 0.03f
private const val MAX_REMESH = 0.6f
private const val MIN_SCALE = 0.1f
private const val HINT_LINES = 5

/** The settings of the chosen geometry node. */
internal fun nodesPanels(doc: Ditto3dDocument): List<PanelSpec> {
    val node = doc.geoGraphState.selectedNodeId?.let(doc.geoGraphState::nodeById)
    return listOf(
        workspacePanel(
            PanelKey.NodeSettings,
            node?.kind?.localizedLabel() ?: Ditto3dStrings.viewGeometryNodes(),
            actions = {
                if (node != null) {
                    IconButton(
                        Icons.Trash,
                        Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()),
                        { doc.removeGeoNode(node.id) },
                    )
                }
            },
        ) {
            if (node == null) {
                Label(
                    Ditto3dStrings.geoSelectHint(),
                    style = LocalType.current.small,
                    color = LocalColors.current.textMuted,
                    maxLines = HINT_LINES,
                )
            } else {
                key(node.id) { PropertyRows { GeoNodeParamBody(doc, node) } }
            }
        },
    )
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
    val length = doc.sceneLength()
    val p = node.params
    when (node.kind) {
        GeoNodeKind.SceneObject -> {
            val meshOptions = listOf(0L) + doc.state.order.mapNotNull { doc.state.objectById(it) }
                .filter { it.isMesh && it.id != doc.geoGraphState.targetMeshId }
                .map { it.id }
            val currentId = decodeSceneMeshIdParams(node.params).takeIf { it in meshOptions } ?: 0L
            PropertyRow(Ditto3dStrings.geoParamSourceMesh()) {
                SelectField(
                    options = meshOptions.map { id ->
                        Option(id, if (id == 0L) Ditto3dStrings.geoSourceNone() else doc.state.objectById(id)?.name ?: "#$id")
                    },
                    chosen = currentId,
                    onChoose = { id -> doc.setGeoSceneSourceMesh(node.id, id) },
                    name = Ditto3dStrings.geoParamSourceMesh(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        GeoNodeKind.Cube -> GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamSize(), MIN_PRIM_R..MAX_SIZE, length.reading)
        GeoNodeKind.Icosphere -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoCountRow(doc, node, 1, Ditto3dStrings.geoParamSubdiv(), 0..MAX_SUBDIV)
        }
        GeoNodeKind.UvSphere -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoCountRow(doc, node, 1, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
            GeoCountRow(doc, node, 2, Ditto3dStrings.geoParamResolution(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Cylinder, GeoNodeKind.Capsule -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoNumberRow(doc, node, 1, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoCountRow(doc, node, 2, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Cone -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), 0f..MAX_SIZE, length.reading)
            GeoNumberRow(doc, node, 2, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoCountRow(doc, node, GEO_P3, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Torus -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoNumberRow(doc, node, 1, Ditto3dStrings.geoParamMinorRadius(), MIN_PRIM_R..MAX_TUBE_R, length.reading)
            GeoCountRow(doc, node, 2, Ditto3dStrings.modParamSegments(), MIN_SEG..MAX_SEGS)
        }
        GeoNodeKind.Grid -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamSize(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoNumberRow(doc, node, 1, Ditto3dStrings.modParamWidth(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoCountRow(doc, node, 2, Ditto3dStrings.geoParamResolution(), 1..MAX_SEGS)
        }
        else -> if (p.isEmpty()) Unit
    }
}

@Composable
private fun GeoCurveParams(doc: SceneEditorDocument, node: GeoNodeItem) {
    val length = doc.sceneLength()
    when (node.kind) {
        GeoNodeKind.CurveLine -> {
            GeoNumberRow(doc, node, GEO_P4, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoCountRow(doc, node, GEO_P6, Ditto3dStrings.geoParamResolution(), 2..MAX_RES)
        }
        GeoNodeKind.CurveCircle -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoCountRow(doc, node, 1, Ditto3dStrings.geoParamResolution(), MIN_SEG..MAX_RES)
        }
        GeoNodeKind.CurveHelix -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamRadius(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoNumberRow(doc, node, 1, Ditto3dStrings.geoParamHeight(), MIN_PRIM_R..MAX_SIZE, length.reading)
            GeoNumberRow(doc, node, 2, Ditto3dStrings.geoParamTurns(), 0.25f..MAX_TURNS)
            GeoCountRow(doc, node, GEO_P3, Ditto3dStrings.geoParamResolution(), 4..MAX_RES)
        }
        else -> Unit
    }
}

@Composable
private fun GeoMeshOpParams(doc: SceneEditorDocument, node: GeoNodeItem) {
    val length = doc.sceneLength()
    when (node.kind) {
        GeoNodeKind.Transform -> {
            GeoMoveField(doc, node)
            GeoNumberRow(doc, node, GEO_P4, Ditto3dStrings.geoParamRotateY(), -MAX_ROT..MAX_ROT, Reading.Degrees)
            NumberRow(
                name = Ditto3dStrings.geoParamUniformScale(),
                value = node.params[GEO_P6],
                range = MIN_SCALE..MAX_INST_SCALE,
                onSet = { s -> listOf(GEO_P6, GEO_P7, GEO_P8).forEach { doc.updateGeoNodeParam(node.id, it, s) } },
                default = node.usual(GEO_P6),
            )
        }
        GeoNodeKind.SetPositionNoise -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamScale(), MIN_SCALE..MAX_NOISE_SCALE)
            GeoNumberRow(doc, node, 1, Ditto3dStrings.geoParamAmplitude(), -MAX_NOISE_AMP..MAX_NOISE_AMP, length.fineReading)
            GeoCountRow(doc, node, 2, Ditto3dStrings.geoParamOctaves(), 1..MAX_OCTAVES)
            GeoCountRow(doc, node, GEO_P3, Ditto3dStrings.geoParamSeed(), 0..MAX_SEED)
            GeoBoolRow(doc, node, GEO_P4, Ditto3dStrings.geoParamAlongNormal())
        }
        GeoNodeKind.Subdivide -> GeoCountRow(doc, node, 0, Ditto3dStrings.modParamLevels(), 1..3)
        GeoNodeKind.Solidify -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.modParamThickness(), MIN_THICK..MAX_THICK, length.fineReading)
            GeoNumberRow(doc, node, 1, Ditto3dStrings.modParamOffset(), -1f..1f, Reading.Percent)
        }
        GeoNodeKind.Extrude -> GeoNumberRow(doc, node, 0, Ditto3dStrings.modParamOffset(), -MAX_TUBE_R..MAX_TUBE_R, length.reading)
        GeoNodeKind.VoxelRemesh -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.modParamVoxelSize(), MIN_REMESH..MAX_REMESH, length.fineReading)
            GeoCountRow(doc, node, 1, Ditto3dStrings.modParamIterations(), 0..MAX_OCTAVES)
        }
        GeoNodeKind.CurveToMesh -> {
            GeoNumberRow(doc, node, 0, Ditto3dStrings.geoParamProfileRadius(), MIN_THICK..MAX_TUBE_R, length.fineReading)
            GeoCountRow(doc, node, 1, Ditto3dStrings.geoParamProfileSides(), MIN_SEG..MAX_TUBE_SIDES)
            GeoBoolRow(doc, node, 2, Ditto3dStrings.geoParamCaps())
        }
        GeoNodeKind.DistributePoints -> {
            GeoCountRow(doc, node, 0, Ditto3dStrings.modParamCount(), 1..MAX_PTS)
            GeoNumberRow(doc, node, 1, Ditto3dStrings.geoParamMinDist(), 0f..MAX_TUBE_R, length.reading)
            GeoCountRow(doc, node, 2, Ditto3dStrings.geoParamSeed(), 0..MAX_SEED)
        }
        else -> Unit
    }
}

@Composable
private fun GeoCombineParams(doc: SceneEditorDocument, node: GeoNodeItem) {
    when (node.kind) {
        GeoNodeKind.BooleanOp -> {
            val labels = listOf(Ditto3dStrings.geoBoolUnion(), Ditto3dStrings.geoBoolDiff(), Ditto3dStrings.geoBoolIntersect())
            SegmentedChoice(
                choices = labels.mapIndexed { op, label -> Choice(op, label) },
                chosen = node.params[0].toInt().coerceIn(0, labels.lastIndex),
                onChoose = { op -> doc.updateGeoNodeParam(node.id, 0, op.toFloat()) },
                modifier = Modifier.fillMaxWidth(),
                fill = true,
            )
        }
        GeoNodeKind.InstanceOnPoints -> {
            GeoBoolRow(doc, node, 0, Ditto3dStrings.geoParamAlign())
            PropertyRow(Ditto3dStrings.geoParamScaleRange()) {
                GeoScaleField(doc, node, 1, Ditto3dStrings.geoParamScaleMin())
                GeoScaleField(doc, node, 2, Ditto3dStrings.geoParamScaleMax())
            }
            GeoCountRow(doc, node, GEO_P4, Ditto3dStrings.geoParamSeed(), 0..MAX_SEED)
        }
        else -> Unit
    }
}

@Composable
private fun GeoNumberRow(
    doc: SceneEditorDocument,
    node: GeoNodeItem,
    index: Int,
    label: String,
    range: ClosedFloatingPointRange<Float>,
    reading: Reading = Reading.Plain,
) = NumberRow(label, node.param(index), range, { doc.updateGeoNodeParam(node.id, index, it) }, reading, default = node.usual(index))

@Composable
private fun GeoCountRow(doc: SceneEditorDocument, node: GeoNodeItem, index: Int, label: String, range: IntRange) =
    CountRow(label, tip = "", node.param(index).toInt(), { doc.updateGeoNodeParam(node.id, index, it.toFloat()) }, range)

/** The first three numbers of a node, as one place. */
@Composable
private fun GeoMoveField(doc: SceneEditorDocument, node: GeoNodeItem) {
    val reading = doc.sceneLength().reading
    val limits = Limits(reading.shown(-MAX_MOVE), reading.shown(MAX_MOVE), fills = false)
    val (x, y, z) = List(3) { index ->
        val set = { shown: Double -> doc.updateGeoNodeParam(node.id, index, reading.kept(shown)) }
        Part(reading.shown(node.param(index)), onSet = set, onLive = set, limits = limits)
    }
    AxisField(Ditto3dStrings.geoParamMove(), x, y, z, unit = reading.unit, step = reading.step, decimals = reading.decimals)
}

/** One of the two sizes between which copies vary. */
@Composable
private fun RowScope.GeoScaleField(doc: SceneEditorDocument, node: GeoNodeItem, index: Int, name: String) {
    val reading = Reading.Plain
    val set = { shown: Double -> doc.updateGeoNodeParam(node.id, index, reading.kept(shown)) }
    NumberField(
        value = reading.shown(node.param(index)),
        onSet = set,
        name = name,
        modifier = Modifier.weight(1f),
        onLive = set,
        limits = Limits(reading.shown(MIN_SCALE), reading.shown(MAX_INST_SCALE)),
        step = reading.step,
        decimals = reading.decimals,
    )
}

private fun GeoNodeItem.param(index: Int): Float = params.getOrElse(index) { 0f }

/** What a new node of its kind has there. */
private fun GeoNodeItem.usual(index: Int): Float = kind.defaultParams()[index]

@Composable
private fun GeoBoolRow(doc: SceneEditorDocument, node: GeoNodeItem, index: Int, label: String) {
    val on = node.param(index) >= 0.5f
    val usual = node.usual(index) >= 0.5f
    fun set(to: Boolean) = doc.updateGeoNodeParam(node.id, index, if (to) 1f else 0f)
    SwitchRow(label, on, { set(it) }, changed = changedFrom(on, usual), onBack = { set(usual) })
}
