package com.isycat.ditto3d.viewport

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

/**
 * Hides the pointer the system draws, or shows it again. The systems count these calls, so every hide needs its show.
 * Called on the main thread.
 */
internal expect fun setSystemPointerHidden(hidden: Boolean)

/**
 * Compose's native windows offer only the system's own pointer shapes, none of them empty, so the system is asked to
 * hide its pointer for as long as it is over the viewport.
 */
internal actual fun Modifier.hideBrushPointer(): Modifier = composed {
    val hover = remember { MutableInteractionSource() }
    val isOver by hover.collectIsHoveredAsState()
    DisposableEffect(isOver) {
        // Kept for the disposal, by when isOver has changed.
        val hidden = isOver
        if (hidden) setSystemPointerHidden(true)
        onDispose { if (hidden) setSystemPointerHidden(false) }
    }
    hoverable(hover)
}
