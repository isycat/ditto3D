package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.ui.Hint
import com.isycat.editormodule.ui.InspectorHeading
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

class SceneHierarchyPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.hierarchy"
    override val title: String get() = Ditto3dStrings.panelHierarchy()
    override val icon: ImageVector get() = Icons.Scene
    override val side: PanelSide = PanelSide.LEFT

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        val type = LocalType.current

        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.panel)
                .padding(8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CompactActionButton("+ Cube") { doc.actions.addPrimitive("cube") }
                CompactActionButton("+ Sphere") { doc.actions.addPrimitive("sphere") }
                CompactActionButton("+ Grid") { doc.actions.addPrimitive("grid") }
            }
            Spacer(Modifier.height(4.dp))
            if (doc.state.order.isEmpty()) {
                Hint(Ditto3dStrings.hierarchyEmpty())
            } else {
                for (id in doc.state.order) {
                    val obj = doc.state.objectById(id) ?: continue
                    val selected = id in doc.state.selectedIds
                    val rowShape = RoundedCornerShape(4.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(if (selected) colors.selection else colors.panel)
                            .clickable { doc.actions.selectObject(id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            text = obj.name,
                            style = type.body.copy(color = if (obj.visible) colors.text else colors.textMuted),
                            modifier = Modifier.weight(1f),
                        )
                        BasicText(
                            text = if (obj.visible) "V" else "-",
                            style = type.small.copy(color = colors.textSecondary),
                            modifier = Modifier
                                .clickable { doc.actions.toggleVisibility(id) }
                                .padding(horizontal = 6.dp),
                        )
                        BasicText(
                            text = if (obj.locked) "L" else "U",
                            style = type.small.copy(color = colors.textSecondary),
                            modifier = Modifier
                                .clickable { doc.actions.toggleLock(id) }
                                .padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Inspector panel following strict "controls before calculations" ordering.
 */
class InspectorPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.inspector"
    override val title: String get() = Ditto3dStrings.panelInspector()
    override val icon: ImageVector get() = Icons.Tools
    override val side: PanelSide = PanelSide.RIGHT

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        val active = doc.state.activeObject()

        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.panel)
                .padding(8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Controls strictly precede read-only readouts.
            InspectorHeading(Ditto3dStrings.inspectorSectionDisplay())
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ShadingChip(Ditto3dStrings.shadingStudio(), doc.state.viewportPrefs.shading == ShadingMode.StudioPbr) {
                    doc.view.updateShading(ShadingMode.StudioPbr)
                }
                ShadingChip(Ditto3dStrings.shadingMatcap(), doc.state.viewportPrefs.shading == ShadingMode.MatCap) {
                    doc.view.updateShading(ShadingMode.MatCap)
                }
                ShadingChip(Ditto3dStrings.shadingWireframe(), doc.state.viewportPrefs.shading == ShadingMode.Wireframe) {
                    doc.view.updateShading(ShadingMode.Wireframe)
                }
                ShadingChip(Ditto3dStrings.shadingXray(), doc.state.viewportPrefs.shading == ShadingMode.XRay) {
                    doc.view.updateShading(ShadingMode.XRay)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ShadingChip(Ditto3dStrings.inspectorFieldGrid(), doc.state.viewportPrefs.showGrid) {
                    doc.view.toggleGrid()
                }
                ShadingChip(Ditto3dStrings.inspectorFieldWireframe(), doc.state.viewportPrefs.showWireframeOverlay) {
                    doc.view.toggleWireframeOverlay()
                }
            }

            if (active == null) {
                Hint(Ditto3dStrings.inspectorNoSelection())
            } else {
                InspectorHeading(Ditto3dStrings.inspectorSectionTransform())
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CompactActionButton(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide())) {
                        doc.actions.subdivideActive()
                    }
                    CompactActionButton(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDuplicate())) {
                        doc.actions.duplicateActive()
                    }
                    CompactActionButton(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionFrameSelection())) {
                        doc.view.frameSelection()
                    }
                }
                KeyValueRow(
                    Ditto3dStrings.inspectorFieldLocation(),
                    NumberFormatter.coordinates(active.location, doc.state.viewportPrefs.lengthUnit),
                )

                // Read-only telemetry strictly after editable controls.
                InspectorHeading(Ditto3dStrings.inspectorSectionReadouts())
                KeyValueRow(Ditto3dStrings.inspectorReadoutVertices(), NumberFormatter.count(active.vertexCount))
                KeyValueRow(Ditto3dStrings.inspectorReadoutTriangles(), NumberFormatter.count(active.triangleCount))
                KeyValueRow(Ditto3dStrings.inspectorReadoutEdges(), NumberFormatter.count(active.edgeCount))
            }
        }
    }

    companion object {
        val SECTION_ORDER: List<String> = listOf("controls", "readouts")
    }
}

class MaterialLayersPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.materials"
    override val title: String get() = Ditto3dStrings.panelMaterials()
    override val icon: ImageVector get() = Icons.Layers
    override val side: PanelSide = PanelSide.RIGHT

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        PlaceholderPanelBody(Ditto3dStrings.materialsEmpty(), modifier)
    }
}

class UvViewportPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.uv"
    override val title: String get() = Ditto3dStrings.panelUv()
    override val icon: ImageVector get() = Icons.Texture
    override val side: PanelSide = PanelSide.BOTTOM

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        PlaceholderPanelBody(Ditto3dStrings.uvEmpty(), modifier)
    }
}

class TimelineNlaPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.timeline"
    override val title: String get() = Ditto3dStrings.panelTimeline()
    override val icon: ImageVector get() = Icons.Animation
    override val side: PanelSide = PanelSide.BOTTOM

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        PlaceholderPanelBody(Ditto3dStrings.timelineEmpty(), modifier)
    }
}

class NodeGraphPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.nodes"
    override val title: String get() = Ditto3dStrings.panelNodes()
    override val icon: ImageVector get() = Icons.Spline
    override val side: PanelSide = PanelSide.BOTTOM

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        PlaceholderPanelBody(Ditto3dStrings.nodesEmpty(), modifier)
    }
}

@Composable
private fun PlaceholderPanelBody(hintText: String, modifier: Modifier) {
    val colors = LocalColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.panel)
            .padding(12.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        Hint(hintText)
    }
}

@Composable
private fun CompactActionButton(label: String, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        BasicText(text = label, style = type.small.copy(color = colors.text))
    }
}

@Composable
private fun ShadingChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.accent else colors.panelRaised)
            .border(1.dp, if (selected) colors.accentStrong else colors.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
    ) {
        BasicText(text = label, style = type.small.copy(color = colors.text))
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    val colors = LocalColors.current
    val type = LocalType.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = label, style = type.label.copy(color = colors.textSecondary), modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        BasicText(text = value, style = type.mono.copy(color = colors.text))
    }
}
