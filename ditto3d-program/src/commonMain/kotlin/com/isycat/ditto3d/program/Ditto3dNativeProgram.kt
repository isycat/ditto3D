package com.isycat.ditto3d.program

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.app.Ditto3dStartPage
import com.isycat.ditto3d.app.buildDitto3dProgram
import com.isycat.ditto3d.editor.Ditto3dDocumentType
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.dittomat.DittoMatHostHooks
import com.isycat.editormodule.Command
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostSettings
import toolkit.files.FilePath
import toolkit.files.Preferences

/** [version] is a release's number, and empty in any other build, which is never updated. */
internal fun nativeDitto3dProgram(
    kernelAbiVersion: Int,
    version: String,
    picture: suspend (FilePath) -> ImageBitmap?,
    notices: @Composable () -> Unit,
): EditorProgram {
    check(kernelAbiVersion > 0) { "Invalid dittomesh ABI version: $kernelAbiVersion" }
    return buildDitto3dProgram(version, Ditto3dNativeBrand.updates) { program, documents ->
        SideEffect { wireNativeHostHooks(documents) }
        Ditto3dStartPage(documents, program, picture, notices)
    }
}

private fun wireNativeHostHooks(documents: HostDocuments) {
    DittoMatHostHooks.onOpenDocument = documents::show
    val scenes = documents.extensions.files.filterIsInstance<Ditto3dDocumentType>().firstOrNull() ?: return
    Ditto3dHostHooks.onNewScene = { documents.new(scenes) }
}

internal fun nativeDitto3dSettings(program: EditorProgram, shared: Preferences?): HostSettings<Command> = HostSettings(
    shared,
    Command.STANDARD + Command.LEFT_PANELS,
    program.keyScopes,
    program.mainView,
).also {
    Ditto3dHostHooks.interfaceSettings = it.interfaceSettings
    Ditto3dHostHooks.keymap = it.keymap
}
