@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import kotlinx.cinterop.ExperimentalForeignApi
import platform.windows.FALSE
import platform.windows.ShowCursor
import platform.windows.TRUE

internal actual fun setSystemPointerHidden(hidden: Boolean) {
    ShowCursor(if (hidden) FALSE else TRUE)
}
