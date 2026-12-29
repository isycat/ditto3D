@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.substance.SubstanceReader
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes
import kotlinx.coroutines.await
import kotlin.js.Promise

/** Reads `.sbsar` files in a worker of the page. */
object BrowserSubstanceReader : SubstanceReader {
    override suspend fun ask(question: ByteArray, file: ByteArray, onStep: (done: Int, all: Int) -> Unit): ByteArray? {
        val asked = SubstanceQuestion(question.toJsBytes(), file.toJsBytes(), onStep)
        return try {
            asked.answer.await<JsAny?>()?.toBytes()
        } finally {
            asked.stop()
        }
    }
}

@JsModule("./substance-reader.mjs")
@JsName("SubstanceQuestion")
private external class SubstanceQuestion(question: JsAny, file: JsAny, onStep: (Int, Int) -> Unit) {
    val answer: Promise<JsAny?>
    fun stop()
}
