package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.core.ModelToolMode

/** What is selected and how, in the order in which it is worked with. */
internal fun meshEditPanels(doc: Ditto3dDocument): List<PanelSpec> {
    val active = doc.state.activeObject()
    val mesh = active?.takeIf { it.isMesh }?.id
    return listOfNotNull(
        active?.let { transformPanel(doc, it) },
        mesh?.let { organicPanel(doc, it) },
        mesh?.let { modifiersPanel(doc, it) },
        faceGroupsPanel(doc, ModelToolMode.MeshEdit),
    )
}
