package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import toolkit.ui.LocalTextFocus

/**
 * Tells the toolkit's `TextFocus` about every text field in [content], so that the app's keys rest while one is typed
 * in. The toolkit's own fields tell it themselves, and those of compose-lib do not know it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TypingWatch(content: @Composable () -> Unit) {
    val focus = LocalTextFocus.current
    val interceptor = remember(focus) {
        val token = Any()
        PlatformTextInputInterceptor { request, next ->
            if (focus?.typing == false) focus.entered(token)
            try {
                next.startInputMethod(request)
            } finally {
                focus?.left(token)
            }
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}

/** Where the focused thing within a [holdsFocused] modifier stands, in that modifier's own coordinates. */
class FocusedPlace {
    internal var node: FocusedPlaceNode? = null

    fun contains(x: Float, y: Float): Boolean = node?.rect()?.contains(Offset(x, y)) == true
}

fun Modifier.holdsFocused(place: FocusedPlace): Modifier = this then FocusedPlaceElement(place)

private data class FocusedPlaceElement(val place: FocusedPlace) : ModifierNodeElement<FocusedPlaceNode>() {
    override fun create() = FocusedPlaceNode(place)

    override fun update(node: FocusedPlaceNode) {
        node.moveTo(place)
    }
}

internal class FocusedPlaceNode(private var place: FocusedPlace) : DelegatingNode() {
    private val target = delegate(FocusTargetModifierNode(Focusability.Never))

    fun rect(): Rect? = target.getFocusedRect()

    fun moveTo(next: FocusedPlace) {
        place.node = null
        place = next
        next.node = this
    }

    override fun onAttach() {
        place.node = this
    }

    override fun onDetach() {
        place.node = null
    }
}
