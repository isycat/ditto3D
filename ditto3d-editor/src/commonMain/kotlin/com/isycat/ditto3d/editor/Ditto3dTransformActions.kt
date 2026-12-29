package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatBridge
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind

fun Ditto3dDocumentActions.rotateActiveTo(rxDeg: Float, ryDeg: Float, rzDeg: Float) = doc.rotateActiveTo(rxDeg, ryDeg, rzDeg)

fun Ditto3dDocumentActions.scaleActiveTo(sx: Float, sy: Float, sz: Float) = doc.scaleActiveTo(sx, sy, sz)

/** Loads a material preset into the active paint brush (never overwrites the whole mesh unexpectedly). */
fun Ditto3dStudioActions.applyMaterialPreset(material: DittoMatData) {
    doc.paint.loadPresetIntoBrush(material)
}

fun Ditto3dStudioActions.exportSmartGroupToMaterialEditor() {
    val targetId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val current = doc.paint.materials.find(doc.state.activeMaterial) ?: return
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
    ) { updated, textures ->
        doc.state = doc.state.copy(activeMaterial = updated.link())
        if (targetId != null && textures != null) {
            doc.paint.attachTexture(doc.paintSet(targetId), textures)
        }
    }
    doc.announce(Ditto3dStrings.paintExportSmartGroup())
}
