package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.FileDocumentType
import toolkit.files.FilePath

class Ditto3dDocumentType : FileDocumentType {
    override val id: String = "com.isycat.ditto3d.scene"

    override val name: String get() = Ditto3dStrings.documentTypeName()

    override val icon: ImageVector get() = Ditto3dActionIcons.organicMesh

    override val extensions: List<String> = listOf("ditto3d")

    override val imports: List<String> = listOf("glb", "gltf", "usd", "usda", "fbx", "obj", "3mf", "stl")

    override fun new(context: DocumentContext): EditorDocument =
        Ditto3dDocument.createEmpty(context).also { it.loadInitialPrimitive("quadsphere") }

    override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
        val bytes = readSceneFileBytes(context, file)
        val doc = Ditto3dDocument(context = context, initialFile = file, isUntitled = false, titleOverride = null)
        runCatching {
            doc.loadBytesSync(file.extension, file.nameWithoutExtension, bytes, sourcePath = file)
        }.onFailure { doc.close() }.getOrThrow()
        return doc
    }

    override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument {
        val bytes = readSceneFileBytes(context, copy)
        val initialFile = file ?: FilePath.of("Untitled.ditto3d")
        val doc = Ditto3dDocument(context = context, initialFile = initialFile, isUntitled = file == null, titleOverride = null)
        runCatching {
            doc.loadBytesSync(copy.extension, initialFile.nameWithoutExtension, bytes, sourcePath = file ?: copy)
        }.onFailure { doc.close() }.getOrThrow()
        doc.recoveredUnsaved = true
        return doc
    }

    fun sculptSample(context: DocumentContext): EditorDocument {
        val doc = Ditto3dDocument.createEmpty(context, titleOverride = Ditto3dStrings.startSampleSculpt())
        doc.loadInitialPrimitive("quadsphere")
        doc.setSceneToolMode(ModelToolMode.Sculpt)
        return doc
    }

    fun hardSurfaceSample(context: DocumentContext): EditorDocument {
        val doc = Ditto3dDocument.createEmpty(context, titleOverride = Ditto3dStrings.startSampleHardsurface())
        doc.loadInitialPrimitive("cube")
        return doc
    }
}
