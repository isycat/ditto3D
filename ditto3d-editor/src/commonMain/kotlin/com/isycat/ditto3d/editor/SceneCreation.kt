package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.createPrimitiveInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.launch

fun SceneEditorDocument.loadInitialPrimitive(kind: String = "cube") {
    context.scope.launch {
        val info = primitives.createPrimitiveInfo(kind, primitiveDisplayName(kind))
        val framed = camera.frameBounds(info.bounds)
        camera = framed
        state = state.withAddedObject(info, select = true).copy(camera = framed)
        navigation.recordCurrent()
        requestRender()
        refreshUvPreview()
    }
}

fun SceneEditorDocument.ingestCadTessellation(input: CadTessellationInput) {
    context.scope.launch {
        val id = primitives.ingestCadTessellation(
            input.bodyId,
            input.positionsXyz,
            input.normalsXyz,
            input.triIndices,
            input.triCadFaceIds,
        )
        val info = primitives.objectInfo(id, input.name)
        val framed = camera.frameBounds(info.bounds)
        camera = framed
        state = state.withAddedObject(info, select = true).copy(camera = framed)
        requestRender()
    }
}

internal fun SceneEditorDocument.addPrimitive(kind: String) {
    val name = "${primitiveDisplayName(kind)} ${state.stats.objectCount + 1}"
    val label = Ditto3dStrings.objectAdd(name)
    history.edit(label, EditScope()) { addObjects(listOf(primitives.createPrimitiveInfo(kind, name)), label) }
}

private fun primitiveDisplayName(kind: String): String = when (kind) {
    "quadsphere" -> "Quad sphere"
    else -> kind.replaceFirstChar { it.uppercase() }
}
