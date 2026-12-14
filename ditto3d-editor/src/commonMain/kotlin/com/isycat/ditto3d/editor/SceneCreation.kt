package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.createPrimitiveInfo
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit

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
    context.scope.launch {
        val label = "${primitiveDisplayName(kind)} ${state.stats.objectCount + 1}"
        val info = primitives.createPrimitiveInfo(kind, label)
        undo.perform(
            object : Edit {
                override val name: String = "Add ${info.name}"
                override fun apply() {
                    state = state.withAddedObject(info, select = true)
                    requestRender()
                    refreshUvPreview()
                }

                override fun revert() {
                    state = state.withRemovedObject(info.id)
                    requestRender()
                }
            },
        )
        announce("Add ${info.name}")
    }
}

private fun primitiveDisplayName(kind: String): String = when (kind) {
    "quadsphere" -> "Quad Sphere"
    else -> kind.replaceFirstChar { it.uppercase() }
}
