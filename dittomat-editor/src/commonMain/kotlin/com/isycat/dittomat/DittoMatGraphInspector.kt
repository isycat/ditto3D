package com.isycat.dittomat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SelectField
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import kotlin.math.pow
import kotlin.math.roundToInt

private const val HINT_LINES = 4
private const val DECIMAL = 10.0

/** The panels for the chosen node, or for the material while none is chosen. */
internal fun graphPanels(doc: DittoMatDocument): List<PanelSpec> {
    val graph = doc.activeGraph()
    val node = graph.nodes.firstOrNull { it.id == doc.selectedGraphNodeId }
    val panels = if (node == null) {
        listOf(materialSettingsPanel(doc), nothingChosenPanel(DittoMatStrings.matGraphSelectNode()))
    } else {
        listOfNotNull(nodePanel(doc, node), inputsPanel(doc, graph, node).takeIf { node.sockets.isNotEmpty() })
    }
    return panels + listOfNotNull(importNotesPanel(doc).takeIf { doc.importNotes.isNotEmpty() })
}

private fun nodePanel(doc: DittoMatDocument, node: MatGraphNode): PanelSpec = matPanel(
    MatPanel.Node,
    node.kind.label,
    actions = {
        IconButton(Icons.Trash, DittoMatStrings.matGraphDeleteNode(), { doc.removeGraphNode(node.id) })
    },
) {
    key(node.id) {
        val name = DittoMatStrings.matFieldName()
        PropertyRow(name) {
            Field(node.name, { doc.renameGraphNode(node.id, it) }, name, Modifier.weight(1f), placeholder = node.kind.label)
        }
        if (node.kind == MatGraphNodeKind.NestedGraph) {
            Button(DittoMatStrings.matGraphOpen(), { doc.openNestedGraph(node.id) })
        }
        NodeParams(doc, node)
    }
}

private fun inputsPanel(doc: DittoMatDocument, graph: DittoMatGraphData, node: MatGraphNode): PanelSpec =
    matPanel(MatPanel.Inputs, DittoMatStrings.matGraphInputs(), Icons.Link) {
        for ((slot, label) in node.sockets) {
            val source = graph.nodes.firstOrNull { it.id == node.inputs.getOrElse(slot) { -1 } }
            PropertyRow(label) {
                Label(
                    source?.let { "${it.title} #${it.id}" } ?: DittoMatStrings.matGraphUnconnected(),
                    color = if (source == null) LocalColors.current.textMuted else LocalColors.current.text,
                    modifier = Modifier.weight(1f),
                )
                if (source != null) {
                    IconButton(
                        Icons.Close,
                        DittoMatStrings.matGraphDisconnect(),
                        { doc.connectGraphInput(node.id, slot, -1) },
                        size = IconSize.Small,
                    )
                }
            }
        }
    }

@Composable
private fun NodeParams(doc: DittoMatDocument, node: MatGraphNode) {
    if (node.kind.params.isEmpty()) return
    if (node.kind != MatGraphNodeKind.GraphInput) NodePresetRow(doc, node)
    if (node.kind == MatGraphNodeKind.Function) FormulaField(doc, node)
    val nested = doc.openGraphs().isNotEmpty() && node.kind != MatGraphNodeKind.GraphInput
    for (def in node.kind.params) {
        val value = node.paramValue(def.index, def.defaultVal)
        fun putBack() {
            doc.updateGraphParam(node.id, def.index, def.defaultVal)
            doc.finishEdit()
        }
        PropertyRow(def.label, changed = if (value == def.defaultVal) null else "", onBack = { putBack() }) {
            ParamControl(
                name = def.label,
                def = def,
                value = value,
                onChange = { doc.updateGraphParam(node.id, def.index, it) },
                onFinished = doc::finishEdit,
                modifier = Modifier.weight(1f),
            )
            if (nested) {
                val exposed = def.index in node.exposed
                IconButton(
                    icon = Icons.Link,
                    name = if (exposed) DittoMatStrings.matGraphHideParam() else DittoMatStrings.matGraphExposeParam(),
                    onClick = { doc.setParamExposed(node.id, def.index, !exposed) },
                    size = IconSize.Small,
                    on = exposed,
                )
            }
        }
    }
    for (param in node.exposedParams) {
        fun putBack() {
            doc.updateExposedParam(node.id, param, param.def.defaultVal)
            doc.finishEdit()
        }
        PropertyRow(param.label, changed = if (param.value == param.def.defaultVal) null else "", onBack = { putBack() }) {
            ParamControl(
                name = param.label,
                def = param.def,
                value = param.value,
                onChange = { doc.updateExposedParam(node.id, param, it) },
                onFinished = doc::finishEdit,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ParamControl(
    name: String,
    def: MatGraphParamDef,
    value: Float,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier,
) {
    if (def.choices.isEmpty()) {
        LayerNumberField(name, value, remember(def) { def.number() }, onFinished, modifier, onChange)
    } else {
        SelectField(
            options = def.choices.mapIndexed { index, choice -> Option(index, choice) },
            chosen = value.roundToInt().coerceIn(def.choices.indices),
            onChoose = {
                onChange(it.toFloat())
                onFinished()
            },
            name = name,
            modifier = modifier,
        )
    }
}

private fun MatGraphParamDef.number(): LayerNumber = if (share) {
    LayerNumber(min.toDouble(), max.toDouble())
} else {
    LayerNumber(min.toDouble(), max.toDouble(), shown = 1.0, decimals = decimals, step = DECIMAL.pow(-decimals))
}

@Composable
private fun FormulaField(doc: DittoMatDocument, node: MatGraphNode) {
    val name = DittoMatStrings.matGraphFormula()
    PropertyRow(name) { Field(node.formula, { doc.setFormula(node.id, it) }, name, Modifier.weight(1f), code = true) }
    val invalid = remember(node.formula) { node.compileFormula() as? MatFormulaResult.Invalid }
    Label(
        if (invalid == null) {
            DittoMatStrings.matGraphFormulaHint()
        } else {
            DittoMatStrings.matGraphFormulaError(node.formula.substring(0, invalid.position))
        },
        style = LocalType.current.small,
        color = if (invalid == null) LocalColors.current.textMuted else LocalColors.current.error,
        modifier = Modifier.fillMaxWidth(),
        maxLines = HINT_LINES,
    )
}

/** Applies saved settings to a node, and saves its current ones. */
@Composable
private fun NodePresetRow(doc: DittoMatDocument, node: MatGraphNode) {
    val saved = doc.data.nodePresets.filter { it.node.kind == node.kind }
    val ready = builtInNodePresets(node.kind) + saved
    var open by remember { mutableStateOf(false) }
    PropertyRow(DittoMatStrings.matGraphPreset()) {
        if (ready.isNotEmpty()) {
            Box {
                Button(DittoMatStrings.matGraphLoadPreset(), { open = true })
                if (open) Menu(onClose = { open = false }) { nodePresetMenu(doc, node, ready, saved) }
            }
        }
        val save = DittoMatStrings.matGraphSavePreset()
        Field("", { doc.saveNodePreset(node, it) }, save, Modifier.weight(1f), placeholder = save)
    }
}

private fun nodePresetMenu(
    doc: DittoMatDocument,
    node: MatGraphNode,
    ready: List<MatNodePreset>,
    saved: List<MatNodePreset>,
): List<MenuEntry> = buildList {
    ready.mapTo(this) { preset -> MenuItem(preset.name) { doc.applyNodePreset(node.id, preset) } }
    if (saved.isNotEmpty()) {
        add(MenuLine)
        add(
            MenuItem(
                DittoMatStrings.matGraphDeletePreset(),
                submenu = { saved.map { preset -> MenuItem(preset.name) { doc.deleteNodePreset(preset) } } },
            ),
        )
    }
}
