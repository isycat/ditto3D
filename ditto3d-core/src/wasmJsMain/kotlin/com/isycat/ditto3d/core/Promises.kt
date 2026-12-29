@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.Promise

/** Why something in JavaScript failed. */
class JsFailure(message: String) : Exception(message)

/**
 * Waits for a promise. One that is rejected throws a [JsFailure] with its message, or a [CancellationException] if what was asked has
 * been closed. The function of the same name in kotlinx.coroutines never returns when JavaScript rejects a promise.
 */
suspend fun <T : JsAny?> Promise<JsAny?>.await(): T = suspendCancellableCoroutine { waiting: CancellableContinuation<T> ->
    then(
        onFulfilled = { value ->
            waiting.resume(resultOf(value))
            null
        },
        onRejected = { reason ->
            waiting.resumeWithException(if (isClosed(reason)) CancellationException(messageOf(reason)) else JsFailure(messageOf(reason)))
            null
        },
    )
}

private fun <T : JsAny?> resultOf(value: JsAny?): T = js("value")

/** Workers send failures as text, which starts with the kind of the error. */
private fun messageOf(reason: JsAny): String = js("String(reason?.message || reason).replace(/^\\w*Error: /, '')")
private fun isClosed(reason: JsAny): Boolean = js("reason?.name === 'AbortError'")
