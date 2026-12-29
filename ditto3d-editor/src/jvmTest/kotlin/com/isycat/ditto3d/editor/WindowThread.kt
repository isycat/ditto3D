package com.isycat.ditto3d.editor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skiko.MainUIDispatcher

/**
 * Runs [test] on the thread that has the window in the app, for whatever draws a scene: Compose tidies its lists of what is
 * on screen there after a while, so a scene drawn on any other thread breaks now and then. Give the scene [MainUIDispatcher]
 * and its document [windowScope], or what changes while the kernel works is composed on the kernel's thread.
 */
internal fun onWindowThread(test: suspend CoroutineScope.() -> Unit) = runBlocking(MainUIDispatcher) { test() }

/** For a document that works on the window's thread, as in the app, so whenever a test on that thread waits. */
internal fun windowScope() = CoroutineScope(SupervisorJob() + MainUIDispatcher)
