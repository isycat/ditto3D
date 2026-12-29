package com.isycat.ditto3d.web

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.isycat.ditto3d.app.Ditto3dApplication
import com.isycat.ditto3d.core.substance.Substances
import com.isycat.ditto3d.editor.BrowserSubstanceReader
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.editormodule.frame.BrowserScreen
import com.isycat.editormodule.host.sessionHome
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.w3c.dom.events.Event
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.LocalAppIcon
import toolkit.ui.LocalInterfaceSize

fun main() {
    Substances.reader = BrowserSubstanceReader
    penAsMouse()
    focusCanvasOnPress()
    // The fonts come first, so that no text is drawn twice.
    MainScope().launch {
        loadDittoFonts()
        showApp()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun showApp() {
    val app = Ditto3dApplication()
    ComposeViewport(checkNotNull(document.body)) {
        val scope = rememberCoroutineScope()
        val documents = remember {
            val files = BrowserDocumentFiles()
            val home = sessionHome(FilePath.of("/"), app.program.id, scope)
            app.documents(scope, files, home, files, onQuit = {})
        }
        if (documents.documents.any { documents.unsaved(it) }) {
            DisposableEffect(Unit) {
                val warn: (Event) -> Unit = { it.preventDefault() }
                window.addEventListener("beforeunload", warn)
                onDispose { window.removeEventListener("beforeunload", warn) }
            }
        }
        CompositionLocalProvider(
            LocalAppIcon provides rememberAppMark(),
            LocalInterfaceSize provides documents.settings.interfaceSize.toFloat(),
        ) {
            Ditto3dTheme { EditorTheme { BrowserScreen(documents, app.program) } }
        }
    }
}

// A press that first transfers focus to Compose can otherwise be lost after a file dialog.
@OptIn(ExperimentalWasmJsInterop::class)
private fun focusCanvasOnPress(): Unit = js(
    """{
        window.addEventListener('pointerdown', event => {
            const canvas = event.composedPath().find(node => node instanceof HTMLCanvasElement);
            if (canvas && canvas.getRootNode().activeElement !== canvas) canvas.focus({preventScroll: true});
        }, {capture: true});
    }""",
)

/**
 * A pen handed to Compose as a mouse, which it is but for its pressure. Compose otherwise takes a pen for a finger: its
 * buttons are dropped and its hovering counts as a finger held down. The viewport reads the pen itself from `isPen`
 * and the event's pressure (systemPen).
 */
@OptIn(ExperimentalWasmJsInterop::class)
private fun penAsMouse(): Unit = js(
    """{
        const type = Object.getOwnPropertyDescriptor(PointerEvent.prototype, 'pointerType').get;
        Object.defineProperties(PointerEvent.prototype, {
            isPen: { configurable: true, get() { return type.call(this) === 'pen'; } },
            pointerType: {
                configurable: true,
                enumerable: true,
                get() { return this.isPen ? 'mouse' : type.call(this); },
            },
        });
    }""",
)
