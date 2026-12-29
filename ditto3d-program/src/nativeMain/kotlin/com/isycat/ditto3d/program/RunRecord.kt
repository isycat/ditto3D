@file:OptIn(ExperimentalForeignApi::class, ObsoleteWorkersApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.core.RunKeeper
import com.isycat.ditto3d.core.RunNotes
import com.isycat.ditto3d.core.SceneWork
import com.isycat.ditto3d.kernel.GraphicsPanics
import com.isycat.ditto3d.kernel.cinterop.dm_on_failure
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorSession
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.convert
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.staticCFunction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.posix.size_t
import platform.posix.usleep
import toolkit.crash.CrashContext
import toolkit.crash.Crashes
import toolkit.files.FilePath
import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicLong
import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.setUnhandledExceptionHook
import kotlin.time.Duration.Companion.seconds

/** How long the window or a scene may stand still before that is a freeze. */
private const val FREEZE_SECONDS = 10

/** Reports take a moment and some space, so a run that fails over and over writes only so many. */
private const val MOST_REPORTS = 8
private const val ACTIONS_KEPT = 40
private const val FAILURES_KEPT = 8
private const val HEAD_LINES = 2
private const val LOOK_MICROS = 1_000_000u
private const val KERNEL_PANIC = 1u

/**
 * What this run of ditto3D leaves behind for whoever looks into a crash or a freeze: what the person did last, reports of
 * what went wrong while the program went on, and in the log how the run started and ended. All of it stays on this computer,
 * in the program's own directory.
 */
internal object RunRecord : RunKeeper {
    private class LastActions(private val trail: CrashContext.Trail) {
        private val lock = SynchronizedObject()
        private var last = ""

        /** Moving a slider is the same action many times over, and would push out all others. */
        fun add(action: String) = synchronized(lock) {
            if (action != last) trail.add("${clock()}  $action")
            last = action
        }
    }

    private val build = Crashes.context.value("build")
    private val alive = Crashes.context.value(LAST_SIGN)
    private val graphics = Crashes.context.value("graphics card")
    private val actions = LastActions(Crashes.context.trail("last actions", ACTIONS_KEPT))
    private val failures = Crashes.context.trail("failures before this", FAILURES_KEPT)
    private val reports = AtomicInt(0)

    /** Goes up once a second for as long as the interface answers. */
    private val answers = AtomicLong(0L)

    @Volatile
    private var session: EditorSession? = null
    private val log: Log? get() = session?.log

    /** The reports of what is frozen now. */
    private val frozen = HashMap<Frozen, FilePath?>()
    private val lock = SynchronizedObject()

    /** Starts taking notes. Before the program's window opens. */
    fun begin() {
        build.set(BuildFacts.DESCRIPTION)
        RunNotes.keeper = this
        dm_on_failure(staticCFunction(::onKernelFailure))
        GraphicsPanics.tell { failedHere("The graphics library failed", "graphics", it) }
    }

    /** Goes on with the program's [session], on the interface's thread. */
    fun follow(session: EditorSession) {
        this.session = session
        session.log.info("ditto3D started: ${BuildFacts.DESCRIPTION}")
        logUncaught(session.log)
        session.scope.launch(Dispatchers.IO) { EarlierRuns.complete(session.log) }
        session.scope.launch {
            while (true) {
                answers.incrementAndGet()
                delay(1.seconds)
            }
        }
        watchForCloseRequests { how ->
            did("The window was $how")
            session.log.info("the window was $how")
        }
        val watch = FreezeWatch(FREEZE_SECONDS, ::sign, ::froze, ::thawed)
        Worker.start(name = "freeze watch").execute(TransferMode.SAFE, { watch }) {
            while (true) {
                alive.set(localTime())
                usleep(LOOK_MICROS)
                it.look()
            }
        }
    }

    /** What no code catches in the background doesn't end the program. The host reports it at the next start. */
    @OptIn(ExperimentalNativeApi::class)
    private fun logUncaught(log: Log) {
        val before = setUnhandledExceptionHook(null)
        setUnhandledExceptionHook { failure ->
            log.error("nothing caught an exception", failure)
            before?.invoke(failure)
        }
    }

    /** The program quits in the normal way. A freeze that it quits out of is shown at the next start. */
    fun quitting() {
        val still = synchronized(lock) { frozen.keys.toList() }
        if (still.isEmpty()) {
            log?.info("ditto3D quit normally")
        } else {
            log?.warning("ditto3D quit while something was frozen: ${still.joinToString { it.said }}")
        }
    }

    override fun did(action: String) = actions.add(action)

    override fun drawsWith(name: String) {
        graphics.set(name)
        log?.info("the 3D view draws with $name")
    }

    override fun graphicsFailed(what: String) {
        failures.add("${clock()}  $what")
        log?.error(what)
        // Off this thread, which holds the scene.
        Worker.start(name = "graphics report").run {
            execute(TransferMode.SAFE, { what }) { report("The graphics card failed", "graphics")?.let(Crashes::markSeen) }
            requestTermination()
        }
    }

    /** On the thread where it happened, before the kernel goes on or ends the process. */
    fun kernelFailed(kind: UInt, text: String) =
        failedHere(if (kind == KERNEL_PANIC) "The mesh kernel failed" else "ditto3D ran out of memory", "kernel", text)

    private fun failedHere(what: String, name: String, text: String) {
        // The rest is a stack, which its report has.
        failures.add("${clock()}  $what: ${text.lineSequence().take(HEAD_LINES).joinToString(" ") { it.trim() }}")
        val report = report(what, name, text)?.also(Crashes::markSeen)
        log?.error("$what: ${text.lineSequence().first()}${report?.let { ". Its report is $it" }.orEmpty()}")
    }

    private fun sign(part: Frozen): Long? = when (part) {
        Frozen.Interface -> answers.value
        Frozen.Scene -> SceneWork.oldest()
    }

    private fun froze(part: Frozen) {
        val what = "${part.said} stopped answering for $FREEZE_SECONDS seconds"
        val report = report(what, "frozen")
        synchronized(lock) { frozen[part] = report }
        log?.warning("$what${report?.let { ". Its report is $it" }.orEmpty()}")
    }

    private fun thawed(part: Frozen, seconds: Int) {
        log?.info("${part.said} answers again after $seconds seconds")
        // It ended well, so the next start says nothing about it.
        synchronized(lock) { frozen.remove(part) }?.let(Crashes::markSeen)
    }

    /** Writes down every thread's stack and what the person did, and returns where. */
    private fun report(what: String, name: String, detail: String? = null): FilePath? {
        if (reports.incrementAndGet() > MOST_REPORTS) return null
        val report = Crashes.report(what, name) ?: return null
        if (detail != null) EarlierRuns.append(report, "\n$detail\n")
        session?.scope?.launch(Dispatchers.IO) { runCatching { EarlierRuns.nameFunctions(report) } }
        return report
    }
}

private fun onKernelFailure(kind: UInt, text: CPointer<UByteVar>?, length: size_t) {
    val said = text?.readBytes(length.convert())?.decodeToString().orEmpty()
    // Nothing may be thrown through the kernel.
    runCatching { RunRecord.kernelFailed(kind, said) }
}
