package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.FileDocumentType
import toolkit.files.FilePath
import toolkit.ui.Icons

class Ditto3dDocumentType : FileDocumentType {
    override val id: String = "com.isycat.ditto3d.scene"

    override val name: String get() = Ditto3dStrings.documentTypeName()

    override val icon: ImageVector get() = Ditto3dActionIcons.brandMark

    override val extensions: List<String> = listOf("d3d")

    override val imports: List<String> = listOf("3mf", "stl", "fbx", "glb", "gltf", "obj", "usd", "usda")

    override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
        val bytes = context.files.read(file)
        val doc = Ditto3dDocument(
            context = context,
            initialFile = file,
            isUntitled = false,
        )
        doc.loadBytesSync(file.extension, file.nameWithoutExtension, bytes, sourcePath = java.nio.file.Path.of(file.text))
        return doc
    }

    override fun new(context: DocumentContext): EditorDocument =
        Ditto3dDocument.createEmpty(context).also { it.loadInitialPrimitive("quadsphere") }
}
