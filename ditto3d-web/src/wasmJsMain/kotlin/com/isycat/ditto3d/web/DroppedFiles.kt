package com.isycat.ditto3d.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.isycat.ditto3d.app.takeDropped
import com.isycat.ditto3d.app.wantedOf
import com.isycat.ditto3d.core.await
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.frame.ComputerFile
import com.isycat.editormodule.frame.PageDrops
import com.isycat.editormodule.host.HostDocuments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import toolkit.files.FilePath
import kotlin.js.Promise

/** Takes the files that are dropped on the page. The browser would otherwise leave the page and show them itself. */
@Composable
internal fun DroppedFiles(documents: HostDocuments, files: BrowserDocumentFiles) {
    val scope = rememberCoroutineScope()
    DisposableEffect(documents) {
        val stop = PageDrops { dropped -> scope.launch { take(dropped, documents, files) } }.listen()
        onDispose { stop() }
    }
}

private suspend fun take(dropped: List<ComputerFile>, documents: HostDocuments, files: BrowserDocumentFiles) {
    val named = dropped.associateBy { FilePath.of("/${it.name}") }
    val wanted = documents.wantedOf(named.keys.toList())
    if (wanted.isEmpty()) {
        documents.openDropped(named.keys.toList())
        return
    }
    val unread = ArrayList<String>()
    val kept = wanted.mapNotNull { path ->
        try {
            files.keep(path.name, bytesOf(named.getValue(path)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            unread += path.name
            null
        }
    }
    if (kept.isNotEmpty()) documents.takeDropped(kept)
    if (unread.isNotEmpty()) documents.problem = Ditto3dStrings.imageUnreadable(unread.joinToString())
}

@OptIn(ExperimentalWasmJsInterop::class)
private external interface FileHandle : JsAny {
    fun arrayBuffer(): Promise<ArrayBuffer>
}

@OptIn(ExperimentalWasmJsInterop::class)
private suspend fun bytesOf(file: ComputerFile): ByteArray =
    Int8Array(file.handle.unsafeCast<FileHandle>().arrayBuffer().await<ArrayBuffer>()).toByteArray()
