@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.exchange.Parsed3mfMesh
import com.isycat.ditto3d.core.toJsBytes
import kotlinx.coroutines.await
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
    val positions: JsArray<JsNumber>
    val indices: JsArray<JsNumber>
    val colors: JsArray<JsNumber>?
}

internal actual suspend fun parseThreeMf(name: String, bytes: ByteArray, source: FilePath?): List<Parsed3mfMesh> {
    val worker = ThreeMfWorker()
    return try {
        val result = worker.parse(name, bytes.toJsBytes()).await<JsArray<BrowserThreeMfMesh>>()
        List(result.length) { index ->
            val mesh = checkNotNull(result[index])
            Parsed3mfMesh(mesh.name, floats(mesh.positions), ints(mesh.indices), mesh.colors?.let(::floats))
        }
    } finally {
        worker.close()
    }
}

private fun floats(values: JsArray<JsNumber>): FloatArray =
    FloatArray(values.length) { index -> checkNotNull(values[index]).toDouble().toFloat() }

private fun ints(values: JsArray<JsNumber>): IntArray = IntArray(values.length) { index -> checkNotNull(values[index]).toInt() }
