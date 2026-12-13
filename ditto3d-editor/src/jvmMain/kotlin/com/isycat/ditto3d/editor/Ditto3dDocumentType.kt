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

    override val extensions: List<String> = listOf("ditto3d")

    override val imports: List<String> = listOf("glb", "gltf", "usd", "usda", "fbx", "obj", "3mf", "stl")

    override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
        val srcPath = java.nio.file.Path.of(file.text)
        val bytes = if (file.extension.equals("3mf", ignoreCase = true) && java.nio.file.Files.isRegularFile(srcPath)) {
            ByteArray(0)
        } else {
            context.files.read(file)
        }
        val doc = Ditto3dDocument(
            context = context,
            initialFile = file,
            isUntitled = false,
        )
        doc.loadBytesSync(file.extension, file.nameWithoutExtension, bytes, sourcePath = srcPath)
        return doc
    }

    override fun new(context: DocumentContext): EditorDocument =
        Ditto3dDocument.createEmpty(context).also { it.loadInitialPrimitive("quadsphere") }
}
