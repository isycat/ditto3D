package com.isycat.ditto3d.editor

import androidx.compose.foundation.text.BasicText
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.ShortcutLine
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

/**
 * Standard `com.isycat` editor module for ditto3D.
 *
 * Discovered automatically via `ServiceLoader` (`META-INF/services`) by `ditto3d-app`, `dittoCAD`,
 * and `moonshine-editor`. Never creates its own window, title bar, or keymap store.
 */
class Ditto3dExtension : EditorExtension {
    override val id: String = "com.isycat.ditto3d"

    override val name: String get() = Ditto3dStrings.appName()

    override fun install(host: EditorExtensionHost) {
        host.files(Ditto3dDocumentType())

        host.keys(Ditto3dKeys.declarations)
        host.shortcuts(
            Ditto3dStrings.shortcutsGroup(),
            Ditto3dKeys.declarations.map { ShortcutLine.Key(it) } +
                listOf(
                    ShortcutLine.Gesture("Middle-drag / Alt+Drag", "Orbit viewport"),
                    ShortcutLine.Gesture("Shift + Middle-drag", "Pan viewport"),
                    ShortcutLine.Gesture("Scroll wheel", "Zoom viewport"),
                ),
        )

        host.panel(SceneHierarchyPanel())
        host.panel(InspectorPanel())
        host.panel(MaterialLayersPanel())
        host.panel(HistoryPanel())
        host.panel(UvViewportPanel())
        host.panel(TimelineNlaPanel())
        host.panel(NodeGraphPanel())

        Ditto3dPreferencesPages.all().forEach(host::preferences)

        host.service(Ditto3dBridge::class) { docs -> Ditto3dBridge(docs) }

        host.barItem {
            val colors = LocalColors.current
            val type = LocalType.current
            BasicText(
                text = Ditto3dStrings.appName(),
                style = type.small.copy(color = colors.textMuted),
            )
        }
    }
}
