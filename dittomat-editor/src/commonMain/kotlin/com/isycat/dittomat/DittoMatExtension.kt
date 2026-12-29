package com.isycat.dittomat

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.dittomat.i18n.DittoMatStrings
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import toolkit.files.FilePath
import toolkit.ui.Icons

/**
 * Standalone Substance-style Material Editor module (`.dittomat`).
 *
 * Registers ZERO global dock panels so it never pollutes the Home Page or non-material tabs.
 */
class DittoMatExtension : EditorExtension {
    override val id: String = "com.isycat.dittomat"
    override val name: String get() = DittoMatStrings.matModuleName()
    override val apiVersion: String = EditorModuleApi.VERSION

    override fun install(host: EditorExtensionHost) {
        host.files(DittoMatDocumentType())
        host.service(DittoMatBridge::class) { ctx -> DittoMatBridge(ctx as DocumentContext) }
    }
}

class DittoMatDocumentType : FileDocumentType {
    override val id: String = "com.isycat.dittomat.material"
    override val name: String get() = DittoMatStrings.matDocType()
    override val icon: ImageVector get() = Icons.Layers
    override val extensions: List<String> = listOf("dittomat")
    override val imports: List<String> = listOf(SBS_EXTENSION)

    override fun new(context: DocumentContext): EditorDocument = DittoMatDocument(
        context = context,
        initialFile = FilePath.of("Untitled.dittomat"),
        isUntitled = true,
        initialData = DittoMatData.defaultPresets().first().independentCopy(DittoMatStrings.matUntitled()),
    )

    override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
        if (file.extension.equals(SBS_EXTENSION, ignoreCase = true)) return import(context, file)
        val raw = context.files.read(file).decodeToString()
        val parsed = DittoMatData.fromJson(raw)
        DittoMatRegistry.register(parsed)
        return DittoMatDocument(
            context = context,
            initialFile = file,
            isUntitled = false,
            initialData = parsed,
        )
    }

    /** Opens as a new material, so that the imported file is never written to. */
    private suspend fun import(context: DocumentContext, file: FilePath): EditorDocument {
        val imported = readSbsMaterial(context.files.read(file), file.nameWithoutExtension)
        return DittoMatDocument(
            context = context,
            initialFile = FilePath.of("${file.nameWithoutExtension}.dittomat"),
            isUntitled = true,
            initialData = imported.material,
        ).also {
            it.importNotes = imported.notes
            it.recoveredUnsaved = true
        }
    }

    override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument {
        val raw = context.files.read(copy).decodeToString()
        val parsed = DittoMatData.fromJson(raw)
        DittoMatRegistry.register(parsed)
        return DittoMatDocument(
            context = context,
            initialFile = file ?: FilePath.of("Untitled.dittomat"),
            isUntitled = file == null,
            initialData = parsed,
        ).also { it.recoveredUnsaved = true }
    }
}
