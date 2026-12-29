package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.i18n.Ditto3dStrings

internal fun applyBrushPreset(doc: Ditto3dDocument, preset: BrushPreset) {
    doc.activeBrushPresetName = preset.name
    doc.paint.updateBrush { preset.applyTo(it) }
    val savedAlpha = preset.stroke.customAlphaName?.let { name -> doc.paint.loadedAlphas.firstOrNull { it.fileName == name } }
    if (savedAlpha != null) {
        doc.paint.selectLoadedPaintAlpha(savedAlpha)
    } else {
        doc.paint.applyPaintAlpha(preset.stroke.alphaPreset, preset.stroke.angleDeg)
    }
    val link = preset.materialRef?.let { MaterialLink(preset.materialId, it) }
    val material = link?.let(doc.paint.materials::find)
    if (material != null) doc.paint.loadPresetIntoBrush(material)
    if (link != null && material == null) {
        doc.notice(Ditto3dStrings.paintMaterialMissing(link.name))
    } else {
        doc.announce(Ditto3dStrings.paintBrushChosen(preset.name))
    }
}
