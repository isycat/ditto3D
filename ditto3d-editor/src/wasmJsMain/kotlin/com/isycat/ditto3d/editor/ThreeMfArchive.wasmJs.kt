@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.await
import com.isycat.ditto3d.core.exchange.Parsed3mfMesh
import com.isycat.ditto3d.core.toFloats
import com.isycat.ditto3d.core.toInts
import com.isycat.ditto3d.core.toJsBytes
import toolkit.files.FilePath
import kotlin.js.Promise

@JsModule("./three-mf.mjs")
@JsName("ThreeMfWorker")
private external class ThreeMfWorker {
    fun parse(name: String, bytes: JsAny): Promise<JsArray<BrowserThreeMfMesh>>
    fun close()
}

private external interface BrowserThreeMfMesh : JsAny {
    val name: String
    val positions: JsAny
    val indices: JsAny
    val colors: JsAny?
}

internal actual suspend fun parseThreeMf(name: String, bytes: ByteArray, source: FilePath?): List<Parsed3mfMesh> {
    val worker = ThreeMfWorker()
    return try {
        val result = worker.parse(name, bytes.toJsBytes()).await<JsArray<BrowserThreeMfMesh>>()
        List(result.length) { index ->
            val mesh = checkNotNull(result[index])
            Parsed3mfMesh(mesh.name, mesh.positions.toFloats(), mesh.indices.toInts(), mesh.colors?.toInts())
        }
    } finally {
        worker.close()
    }
}
