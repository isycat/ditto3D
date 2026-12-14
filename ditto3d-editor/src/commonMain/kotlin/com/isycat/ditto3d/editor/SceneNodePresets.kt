package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

fun Ditto3dStudioActions.evaluateNodePreset(preset: String) {
    val title = when (preset) {
        "helix" -> Ditto3dStrings.nodeHelixPipe()
        "scatter" -> Ditto3dStrings.nodeScatterCubes()
        else -> Ditto3dStrings.nodeNoiseSphere()
    }
    doc.context.scope.launch {
        val id = doc.primitives.evaluateNodes(preset)
        val info = doc.primitives.objectInfo(id, title)
        doc.state = doc.state.withAddedObject(info, select = true)
            .let { it.copy(camera = it.camera.frameBounds(info.bounds)) }
        doc.announce(info.name)
        doc.requestRender()
        refreshUvPreview()
    }
}
