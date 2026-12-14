package com.isycat.ditto3d.app

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatDocument
import com.isycat.editormodule.host.HostDocuments
import toolkit.files.FilePath

internal fun desktopStartActions() = StartPageActions(
    openNewMaterial = ::openNewMaterial,
    openSculptSample = ::openSculptSample,
    openHardSurfaceSample = ::openHardSurfaceSample,
)

private fun openNewMaterial(documents: HostDocuments) {
    val doc = DittoMatDocument(
        context = documents.documentContext,
        initialFile = FilePath.of("Brushed_Copper.dittomat"),
        isUntitled = true,
        initialData = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" },
    )
    documents.show(doc)
}

private fun openSculptSample(documents: HostDocuments) {
    val doc = Ditto3dDocument.createEmpty(documents.documentContext, titleOverride = Ditto3dStrings.startSampleSculpt())
    documents.show(doc)
    doc.actions.loadInitialPrimitive("quadsphere")
    doc.studio.setToolMode(ModelToolMode.Sculpt)
}

private fun openHardSurfaceSample(documents: HostDocuments) {
    val doc = Ditto3dDocument.createEmpty(documents.documentContext, titleOverride = Ditto3dStrings.startSampleHardsurface())
    documents.show(doc)
    doc.loadInitialPrimitive("cube")
}
