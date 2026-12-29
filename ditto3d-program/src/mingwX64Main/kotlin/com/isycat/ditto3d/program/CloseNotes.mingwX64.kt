@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.windows.CWPSTRUCT
import platform.windows.CallNextHookEx
import platform.windows.CloseEventLog
import platform.windows.EVENTLOGRECORD
import platform.windows.EVENTLOG_BACKWARDS_READ
import platform.windows.EVENTLOG_SEQUENTIAL_READ
import platform.windows.GWL_STYLE
import platform.windows.GetCurrentThreadId
import platform.windows.GetWindowLongPtrW
import platform.windows.HWND
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.MSG
import platform.windows.OpenEventLogW
import platform.windows.PM_REMOVE
import platform.windows.ReadEventLogW
import platform.windows.SC_CLOSE
import platform.windows.SetWindowsHookExW
import platform.windows.WH_CALLWNDPROC
import platform.windows.WH_GETMESSAGE
import platform.windows.WM_CLOSE
import platform.windows.WM_ENDSESSION
import platform.windows.WM_SYSCOMMAND
import platform.windows.WPARAM
import platform.windows.WS_CAPTION

private var tell: (String) -> Unit = {}

/** Whether the next request to close follows from the window's own close button, which was told already. */
private var byButton = false

/** Hooks see messages that wait in the thread's queue, and those that are sent straight to a window. */
internal actual fun watchForCloseRequests(told: (String) -> Unit) {
    tell = told
    SetWindowsHookExW(WH_GETMESSAGE, staticCFunction(::onQueued), null, GetCurrentThreadId())
    SetWindowsHookExW(WH_CALLWNDPROC, staticCFunction(::onSent), null, GetCurrentThreadId())
}

private fun onQueued(code: Int, wParam: WPARAM, lParam: LPARAM): LRESULT {
    val message = lParam.toCPointer<MSG>()?.pointed
    if (code >= 0 && wParam.toInt() == PM_REMOVE && message != null) note(message.hwnd, message.message.toInt(), message.wParam)
    return CallNextHookEx(null, code, wParam, lParam)
}

private fun onSent(code: Int, wParam: WPARAM, lParam: LPARAM): LRESULT {
    val message = lParam.toCPointer<CWPSTRUCT>()?.pointed
    if (code >= 0 && message != null) note(message.hwnd, message.message.toInt(), message.wParam)
    return CallNextHookEx(null, code, wParam, lParam)
}

private fun note(window: HWND?, message: Int, wParam: WPARAM) {
    when (message) {
        WM_SYSCOMMAND -> if (wParam.toInt() and SYSTEM_COMMAND == SC_CLOSE && isMain(window)) {
            byButton = true
            tell("asked to close by its close button, Alt+F4 or the taskbar")
        }
        WM_CLOSE -> if (isMain(window)) {
            if (!byButton) tell("asked to close by another program or by Windows")
            byButton = false
        }
        WM_ENDSESSION -> if (wParam != 0uL) tell("ended by Windows, which is signing out, restarting or updating")
    }
}

/** The helper windows of drivers and of the system's own parts have no title bar. */
private fun isMain(window: HWND?) = GetWindowLongPtrW(window, GWL_STYLE) and WS_CAPTION.toLong() != 0L

private const val SYSTEM_COMMAND = 0xFFF0

private class SystemNote(val time: Long, val source: String, val id: Int, val strings: List<String>)

internal actual fun systemNotesOn(pid: Long, endedAt: Long): List<String> {
    val own = notesSince("Application", endedAt - BEFORE).filter { note ->
        note.source in REPORTERS && note.time <= endedAt + AFTER && note.strings.any { it.contains("ditto3D", ignoreCase = true) } &&
            (note.source != "Application Error" || note.pid == null || note.pid == pid)
    }
    val computer = notesSince("System", endedAt - BEFORE).filter { note ->
        note.time <= endedAt + AFTER && (note.source in DISPLAY || note.source in MEMORY || note.id == LOW_MEMORY_POPUP)
    }
    return (own + computer).sortedBy { it.time }.takeLast(MOST_NOTES).map { note ->
        val distance = note.time - endedAt
        val at = when {
            distance < 0 -> "${-distance} s before the last sign of life"
            distance > 0 -> "$distance s after the last sign of life"
            else -> "at the last sign of life"
        }
        "$at: ${note.source} (${note.id}): ${note.strings.joinToString(" | ").take(LONGEST_NOTE)}"
    }
}

/** An "Application Error" says the process's number as the ninth of its strings, in hexadecimal. */
private val SystemNote.pid: Long? get() = strings.getOrNull(PID_AT)?.removePrefix("0x")?.toLongOrNull(radix = 16)

/** What the event log [log] of Windows holds from [since] on, in seconds since 1970, newest first. */
private fun notesSince(log: String, since: Long): List<SystemNote> {
    val open = OpenEventLogW(null, log) ?: return emptyList()
    val notes = ArrayList<SystemNote>()
    val buffer = nativeHeap.allocArray<ByteVar>(BUFFER)
    try {
        memScoped {
            val read = alloc<UIntVar>()
            val needed = alloc<UIntVar>()
            val how = (EVENTLOG_SEQUENTIAL_READ or EVENTLOG_BACKWARDS_READ).convert<UInt>()
            var looked = 0
            while (looked < MOST_LOOKED_AT) {
                if (ReadEventLogW(open, how, 0u, buffer, BUFFER.convert(), read.ptr, needed.ptr) == 0) break
                var at = 0
                while (at < read.value.toInt()) {
                    val record = (buffer + at)!!.reinterpret<EVENTLOGRECORD>().pointed
                    val time = record.TimeGenerated.toLong()
                    if (time < since) return notes
                    notes += noteOf((buffer + at)!!, record, time)
                    at += record.Length.toInt()
                    looked++
                }
            }
        }
    } finally {
        nativeHeap.free(buffer)
        CloseEventLog(open)
    }
    return notes
}

/** The source's name follows the record's fields, and its strings are where the record says. All end in a zero. */
private fun noteOf(bytes: CPointer<ByteVar>, record: EVENTLOGRECORD, time: Long): SystemNote {
    var at = record.StringOffset.toInt()
    val strings = List(record.NumStrings.toInt()) {
        (bytes + at)!!.reinterpret<UShortVar>().toKString().also { at += (it.length + 1) * 2 }
    }
    val source = (bytes + RECORD_FIELDS)!!.reinterpret<UShortVar>().toKString()
    return SystemNote(time, source, (record.EventID and EVENT_NUMBER).toInt(), strings)
}

/** How long before and after the last sign of life, in seconds. Windows takes a while to write about a program that hung. */
private const val BEFORE = 15 * 60L
private const val AFTER = 5 * 60L

private const val BUFFER = 0x7ffff
private const val RECORD_FIELDS = 56
private const val EVENT_NUMBER = 0xFFFFu
private const val MOST_LOOKED_AT = 20_000
private const val MOST_NOTES = 30
private const val LONGEST_NOTE = 600
private const val PID_AT = 8

private val REPORTERS = setOf("Application Error", "Application Hang", "Windows Error Reporting")
private val DISPLAY = setOf("Display", "nvlddmkm", "amdkmdag", "amdwddmg", "igfx", "igfxn", "igfxCUIService")
private val MEMORY = setOf("Microsoft-Windows-Resource-Exhaustion-Detector")

/** "Application Popup", which is how Windows says that it is low on virtual memory. */
private const val LOW_MEMORY_POPUP = 26
