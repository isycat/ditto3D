@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.core.SceneWork
import com.isycat.ditto3d.kernel.GraphicsPanics
import com.isycat.ditto3d.kernel.cinterop.dm_fail_on_purpose
import com.isycat.editormodule.host.EditorSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.posix.sleep
import toolkit.crash.CrashKind
import toolkit.crash.Crashes
import kotlin.time.Duration.Companion.seconds

private const val PANIC = 1u
private const val PANIC_THAT_ENDS = 2u
private const val NO_MEMORY = 3u
private const val BAD_WRITE = 4u
private const val STACK_OVERFLOW = 5u
private const val LONG_CALL = 6u
private const val FREEZE_SECONDS = 25u

/** Ways to fail for `--fail <kind>`, with which agents check that each leaves its report. The app never shows or uses them. */
internal enum class FailOnPurpose(val fail: suspend () -> Unit) {
    KernelPanic({ dm_fail_on_purpose(PANIC) }),
    KernelAbort({ dm_fail_on_purpose(PANIC_THAT_ENDS) }),
    KernelMemory({ dm_fail_on_purpose(NO_MEMORY) }),
    KernelWrite({ dm_fail_on_purpose(BAD_WRITE) }),
    KernelStack({ dm_fail_on_purpose(STACK_OVERFLOW) }),
    GraphicsPanic({ GraphicsPanics.panicOnPurpose() }),
    Abort({ Crashes.crashOnPurpose(CrashKind.Abort) }),
    Coroutine({ CoroutineScope(Dispatchers.IO).launch { error("failed on purpose, in the background") } }),
    Interface({ error("failed on purpose, in the interface") }),
    Overflow({ overflow(1) }),
    FrozenScene({ CoroutineScope(Dispatchers.IO).launch { SceneWork.during { dm_fail_on_purpose(LONG_CALL) } } }),
    FrozenWindow({ sleep(FREEZE_SECONDS) }),
    ;

    fun start(session: EditorSession) {
        session.scope.launch {
            delay(3.seconds)
            fail()
        }
    }

    companion object {
        const val FLAG = "--fail"

        fun of(name: String): FailOnPurpose? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

private fun overflow(depth: Long): Long = overflow(depth + 1) + depth
