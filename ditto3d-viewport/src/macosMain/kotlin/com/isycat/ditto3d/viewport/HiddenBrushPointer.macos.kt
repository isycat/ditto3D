package com.isycat.ditto3d.viewport

import platform.AppKit.NSCursor

internal actual fun setSystemPointerHidden(hidden: Boolean) {
    if (hidden) NSCursor.hide() else NSCursor.unhide()
}
