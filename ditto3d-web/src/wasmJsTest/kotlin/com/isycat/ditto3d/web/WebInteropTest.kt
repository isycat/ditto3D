@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.web

import com.isycat.ditto3d.core.JsFailure
import com.isycat.ditto3d.core.WasmBinaryBufferView
import com.isycat.ditto3d.core.await
import com.isycat.ditto3d.viewport.PerFrameCoalescer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.promise
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class WebInteropTest {
    @Test
    fun borrowedRangeSurvivesMemoryGrowth() {
        val memory = makeMemory()
        val view = WasmBinaryBufferView(memory, 32u, 8)
        writeValues(memory)
        assertEquals(0x04030201, view.getInt(0))
        assertEquals(0x0302.toShort(), view.getShort(1))
        grow(memory)
        assertEquals(1.toByte(), view.getByte(0))
        assertEquals(2.5f, view.getFloat(4))
        assertFails { view.getFloat(5) }
    }

    @Test
    fun mergesAllReportsIntoOneFrame() {
        val input = PerFrameCoalescer()
        repeat(40_000) {
            input.recordMove(it.toFloat(), 0f, 1f, 0f, 1)
            input.recordWheel(it.toFloat(), 0f, 1f)
        }
        val step = checkNotNull(input.flushFrame())
        assertEquals(40_000f, step.deltaX)
        assertEquals(40_000f, step.wheelDeltaY)
        assertNull(input.flushFrame())
    }

    /** A file that can't be read, for one, comes back from the worker like this. */
    @Test
    fun aRejectedPromiseIsAFailureThatIsCaught(): Promise<JsAny?> = CoroutineScope(Dispatchers.Unconfined).promise {
        assertEquals("not a model", assertFailsWith<JsFailure> { rejected("not a model").await<JsAny?>() }.message)
        assertEquals("not a model", assertFailsWith<JsFailure> { rejected("Error: not a model").await<JsAny?>() }.message)
        assertFailsWith<CancellationException> { closed().await<JsAny?>() }
        null
    }
}

private fun rejected(message: String): Promise<JsAny?> = js("Promise.reject(Error(message))")
private fun closed(): Promise<JsAny?> = js("Promise.reject(Object.assign(Error('closed'), { name: 'AbortError' }))")

private fun makeMemory(): JsAny = js("new WebAssembly.Memory({initial:1, maximum:2})")
private fun writeValues(memory: JsAny): Unit =
    js("{ const view=new DataView(memory.buffer,32,8); view.setInt32(0,0x04030201,true); view.setFloat32(4,2.5,true); }")
private fun grow(memory: JsAny): Unit = js("{ memory.grow(1); }")
