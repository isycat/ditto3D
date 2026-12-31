package com.isycat.ditto3d.app

import com.isycat.ditto3d.editor.Ditto3dDocumentType
import com.isycat.ditto3d.editor.Ditto3dExtension
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.ditto3d.editor.Ditto3dPreferencesPages
import com.isycat.ditto3d.editor.IMAGE_EXTENSIONS
import com.isycat.ditto3d.editor.SBSAR_EXTENSION
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatExtension
import com.isycat.dittomat.DittoMatHostHooks
import com.isycat.dittomat.SBS_EXTENSION
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.SessionHome
import kotlinx.coroutines.CoroutineScope
import toolkit.files.FilePath
import toolkit.files.Preferences

/** Installed by every standalone ditto3D host. Embedded hosts can also discover each extension independently. */
fun ditto3dEditors(additional: Iterable<EditorExtension> = emptyList()): List<EditorExtension> =
    (listOf(Ditto3dExtension(), DittoMatExtension()) + additional).distinctBy { it.id }

class Ditto3dApplication(additional: Iterable<EditorExtension> = emptyList(), preferences: Preferences? = Preferences.shared()) {
    val program: EditorProgram = buildDitto3dProgram()
    private val modules = ditto3dEditors(additional)
    private val settings = HostSettings(preferences, Command.STANDARD + Command.LEFT_PANELS, program.keyScopes, program.mainView).also {
        Ditto3dHostHooks.interfaceSettings = it.interfaceSettings
        Ditto3dHostHooks.keymap = it.keymap
    }

    init {
        preferences?.let(Ditto3dPreferencesPages::keepIn)
    }

    fun documents(
        scope: CoroutineScope,
        dialogs: HostDialogs,
        home: SessionHome,
        platform: HostPlatform,
        onQuit: () -> Unit,
    ): HostDocuments = EditorSession(
        program,
        modules,
        scope,
        dialogs,
        home,
        onQuit,
        platform,
        shared = settings,
        makeDocuments = EditorSession::documentsKeptAgainstCrashes,
    ).documents.also {
        bindDitto3dDocuments(it, dialogs)
    }
}

private fun bindDitto3dDocuments(documents: HostDocuments, dialogs: HostDialogs) {
    suspend fun pick(title: String, extensions: List<String>) = dialogs.openFile(title, null, extensions.map { "*.$it" }, title)
    val scenes = documents.extensions.files.filterIsInstance<Ditto3dDocumentType>().single()
    Ditto3dHostHooks.onNewScene = { documents.new(scenes) }
    DittoMatHostHooks.onOpenDocument = documents::show
    Ditto3dHostHooks.onPickImportFile = { pick(Ditto3dStrings.pickImportMesh(), scenes.extensions + scenes.imports) }
    Ditto3dHostHooks.onPickImageFile =
        { pick(Ditto3dStrings.pickAlphaImage(), IMAGE_EXTENSIONS + SBSAR_EXTENSION) }
    Ditto3dHostHooks.onPickPictureFile = { pick(Ditto3dStrings.pickPicture(), IMAGE_EXTENSIONS) }
    Ditto3dHostHooks.onPickMaterialFile =
        { pick(Ditto3dStrings.paintImportMaterialTitle(), listOf("dittomat", "mtlx", SBS_EXTENSION, SBSAR_EXTENSION)) }
    Ditto3dHostHooks.onPickExportFile = { title, suggested, patterns, description ->
        dialogs.saveFile(
            title = title,
            suggested = FilePath.of(suggested),
            patterns = patterns,
            description = description,
        )
    }
    Ditto3dHostHooks.onPickExport3mfFile = { suggested ->
        dialogs.saveFile(
            title = Ditto3dStrings.export3mfTitle(),
            suggested = FilePath.of(suggested),
            patterns = listOf("*.3mf"),
            description = Ditto3dStrings.export3mfFilter(),
        )
    }
}
