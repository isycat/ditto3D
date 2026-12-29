package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.kernel.shapeKeyCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ClosingSceneTest {
    @Test
    fun workThatWaitsWhenASceneClosesNeverReachesIt() = runBlocking {
        val actor = JvmSceneActor()
        val id = actor.sphere()
        var ran = false
        var waiting: Deferred<Int>? = null
        actor.close {
            // Both come into the queue behind the closing, as a render or a stroke does.
            actor.postOnKernel { ran = true }
            waiting = async(start = CoroutineStart.UNDISPATCHED) { actor.runOnKernel { it.shapeKeyCount(id) } }
        }
        assertFailsWith<CancellationException> { checkNotNull(waiting).await() }
        assertFalse(ran)
    }
}
