package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatBridge
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind

fun Ditto3dDocumentActions.rotateActiveTo(rxDeg: Float, ryDeg: Float, rzDeg: Float) = doc.rotateActiveTo(rxDeg, ryDeg, rzDeg)

fun Ditto3dDocumentActions.scaleActiveTo(sx: Float, sy: Float, sz: Float) = doc.scaleActiveTo(sx, sy, sz)

fun Ditto3dDocumentActions.applyNumericTransform(mode: GizmoMode, axis: Char?, value: Float) = doc.applyNumericTransform(mode, axis, value)

/** Loads a material preset into the active paint brush (never overwrites the whole mesh unexpectedly). */
fun Ditto3dStudioActions.applyMaterialPreset(material: DittoMatData) {
    doc.paint.loadPresetIntoBrush(material)
}

fun Ditto3dStudioActions.exportSmartGroupToMaterialEditor() {
    val targetId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val current = DittoMatRegistry.findByName(doc.state.activeMaterialName)
    val extraLayers = doc.materialLayers.mapIndexed { idx, item ->
        MatLayer(
            id = "paint-$idx-${item.id}",
            name = item.name,
            kind = if (item.kind == "Fill") MatLayerKind.Fill else MatLayerKind.Paint,
            visible = item.visible,
            opacity = item.opacity,
        )
    }
    val bridge = DittoMatBridge(doc.context)
    bridge.exportSmartGroup(
        groupName = Ditto3dStrings.inputSmartGroup(current.name),
        layers = current.layers + extraLayers,
    ) { updated, tex ->
        doc.state = doc.state.copy(activeMaterialName = updated.name)
        if (targetId != null) {
            doc.texturesByMesh = doc.texturesByMesh + (targetId to listOf(tex))
            doc.requestRender()
        }
    }
    doc.announce(Ditto3dStrings.paintExportSmartGroup())
}
