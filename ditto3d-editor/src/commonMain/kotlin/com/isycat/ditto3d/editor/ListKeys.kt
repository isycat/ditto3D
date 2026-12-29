package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent

/** What a list does with a key while it has the keyboard. */
internal class ListKeys(val hears: (KeyEvent) -> Boolean)

/** Has [hears] asked before the shortcuts of the view, while the keyboard is in here. */
@Composable
internal fun Modifier.hearsKeysFirst(doc: SceneEditorDocument, hears: (KeyEvent) -> Boolean): Modifier {
    val now by rememberUpdatedState(hears)
    val keys = remember { ListKeys { now(it) } }
    fun leave() {
        if (doc.listKeys === keys) doc.listKeys = null
    }
    DisposableEffect(keys) { onDispose(::leave) }
    return onFocusChanged { if (it.hasFocus) doc.listKeys = keys else leave() }
}
