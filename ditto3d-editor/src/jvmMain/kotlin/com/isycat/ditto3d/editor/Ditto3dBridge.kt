package com.isycat.ditto3d.editor

import com.isycat.editormodule.extension.DocumentContext

data class CadTessellationInput(
    val name: String,
    val bodyId: Long,
    val positionsXyz: FloatArray,
    val normalsXyz: FloatArray? = null,
    val triIndices: IntArray,
    val triCadFaceIds: IntArray,
)

/**
 * In-process bridge service registered on `EditorExtensionHost` so sibling host apps
 * (`dittoCAD`, `moonshine`) can hand tessellated meshes directly into an embedded [Ditto3dDocument]
 * without disk round-trips.
 */
class Ditto3dBridge(private val documents: DocumentContext) {
    fun openCadTessellation(input: CadTessellationInput): Ditto3dDocument {
        val doc = Ditto3dDocument.createEmpty(documents, titleOverride = input.name)
        doc.actions.ingestCadTessellation(input)
        documents.show(doc)
        return doc
    }
}
