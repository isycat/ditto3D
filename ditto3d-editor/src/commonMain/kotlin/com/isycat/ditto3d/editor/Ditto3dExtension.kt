package com.isycat.ditto3d.editor

import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.ShortcutLine
import toolkit.ui.IconButton
import toolkit.ui.Icons

/**
 * Host callbacks wired by standalone `ditto3d-app` or host shells (`dittoCAD`, `moonshine`) so
 * the `+` tab action creates a new 3D scene cleanly.
 */
object Ditto3dHostHooks {
    var onNewScene: (() -> Unit)? = null
    var onPickImportFile: (suspend () -> toolkit.files.FilePath?)? = null
    var onPickImageFile: (suspend () -> toolkit.files.FilePath?)? = null
    var onPickMaterialFile: (suspend () -> toolkit.files.FilePath?)? = null
    var onPickExport3mfFile: (suspend (suggestedName: String) -> toolkit.files.FilePath?)? = null
}

/**
 * Standard `com.isycat` editor module for ditto3D.
 *
 * Registers ZERO global dock panels so the Home Page stays a clean file/project selector and
 * macro modes (`Model`, `UV`, `Nodes`, `Rig`) stay strictly isolated inside `Ditto3dDocument`.
 */
class Ditto3dExtension : EditorExtension {
    override val id: String = "com.isycat.ditto3d"

    override val name: String get() = Ditto3dStrings.appName()

    override val apiVersion: String = EditorModuleApi.VERSION

    override fun install(host: EditorExtensionHost) {
        host.files(Ditto3dDocumentType())

        host.keys(Ditto3dKeys.declarations)
        host.shortcuts(
            Ditto3dStrings.shortcutsGroup(),
            Ditto3dKeys.declarations.map { ShortcutLine.Key(it) } +
                listOf(
                    ShortcutLine.Gesture(Ditto3dStrings.gestureOrbitInput(), Ditto3dStrings.gestureOrbit()),
                    ShortcutLine.Gesture(Ditto3dStrings.gesturePanInput(), Ditto3dStrings.gesturePan()),
                    ShortcutLine.Gesture(Ditto3dStrings.gestureZoomInput(), Ditto3dStrings.gestureZoom()),
                ),
        )

        Ditto3dPreferencesPages.all().forEach(host::preferences)

        host.service(Ditto3dBridge::class) { docs -> Ditto3dBridge(docs as DocumentContext) }

        host.barItem {
            IconButton(
                icon = Icons.Plus,
                tooltip = "${Ditto3dStrings.startNewScene()}  Ctrl+N",
                size = 26.dp,
                iconSize = 15.dp,
                onClick = { Ditto3dHostHooks.onNewScene?.invoke() },
            )
        }
    }
}
