package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.window.PopupPositionProvider
import toolkit.ui.DesktopWidgets
import toolkit.ui.WidgetPlatform

/**
 * Service-loaded desktop [WidgetPlatform] overriding `toolkit-ui`'s default [DesktopWidgets]
 * so every toolkit popup, tooltip, dropdown, `PopupMenu`, `AddMenu`, `QuickSearchLayer`, and
 * the `HostScreen` hamburger menu renders in [Ditto3dTheme] instead of reverting to `EditorTheme` blue.
 */
class Ditto3dWidgetPlatform : WidgetPlatform {
    private val delegate = DesktopWidgets()

    override val acrossPointer: PointerIcon get() = delegate.acrossPointer

    override val upDownPointer: PointerIcon get() = delegate.upDownPointer

    override val popupShadows: Boolean get() = delegate.popupShadows

    @Composable
    override fun Tip(offset: DpOffset, pointer: Offset, onStray: () -> Unit, content: @Composable () -> Unit) {
        delegate.Tip(offset, pointer, onStray) {
            Ditto3dTheme(content)
        }
    }

    @Composable
    override fun Popup(
        placement: PopupPositionProvider,
        onDismissRequest: (() -> Unit)?,
        focusable: Boolean,
        onPreviewKeyEvent: ((KeyEvent) -> Boolean)?,
        content: @Composable () -> Unit,
    ) {
        delegate.Popup(placement, onDismissRequest, focusable, onPreviewKeyEvent) {
            Ditto3dTheme(content)
        }
    }
}
