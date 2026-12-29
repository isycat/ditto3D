@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import platform.windows.CallNextHookEx
import platform.windows.CallWindowProcW
import platform.windows.DefWindowProcW
import platform.windows.GWLP_WNDPROC
import platform.windows.GetCurrentThreadId
import platform.windows.GetMessageExtraInfo
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HWND
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.MSG
import platform.windows.SetWindowLongPtrW
import platform.windows.SetWindowsHookExW
import platform.windows.WH_GETMESSAGE
import platform.windows.WM_MOUSEFIRST
import platform.windows.WM_MOUSELAST
import platform.windows.WM_NCDESTROY
import platform.windows.WNDPROC
import platform.windows.WPARAM

internal actual fun openPenReader(): PenReader? = WindowsPen.takeIf { it.start() }

private typealias PenInfoCall = CFunction<(UInt, COpaquePointer) -> Int>

/**
 * The pen in Windows' pointer messages, which a window gets before the mouse messages made of them.
 *
 * Those messages are read as they reach a window, in front of its own procedure. A hook on the thread's message queue
 * finds the windows that a pen points at.
 */
private object WindowsPen : PenReader {
    private val penInfo: CPointer<PenInfoCall>? by lazy {
        GetProcAddress(GetModuleHandleW("user32.dll"), "GetPointerPenInfo")?.reinterpret()
    }
    private val state = PenState()

    /** The procedure of each window that a pen has pointed at. */
    private val procedures = HashMap<Long, WNDPROC?>()
    private var madeByPen = false

    override fun reading(): StylusReading? = if (madeByPen) state.reading() else null

    fun start(): Boolean = penInfo != null &&
        SetWindowsHookExW(WH_GETMESSAGE, staticCFunction(::onQueuedMessage), null, GetCurrentThreadId()) != null

    fun watch(window: HWND) {
        val key = window.toLong()
        if (key in procedures) return
        procedures[key] = SetWindowLongPtrW(window, GWLP_WNDPROC, staticCFunction(::onWindowMessage).toLong()).toCPointer()
    }

    /** Takes note of a message on its way to [window], and gives the window's own procedure for it. */
    fun note(window: HWND?, message: Int, pointerId: UInt): WNDPROC? {
        when (message) {
            WM_POINTERUPDATE, WM_POINTERDOWN -> readPen(pointerId)
            in WM_MOUSEFIRST..WM_MOUSELAST -> madeByPen = isMadeByPen(GetMessageExtraInfo())
            WM_NCDESTROY -> return procedures.remove(window.toLong())
        }
        return procedures[window.toLong()]
    }

    private fun readPen(pointerId: UInt) = memScoped {
        val info = allocArray<ByteVar>(PEN_INFO_BYTES)
        if (penInfo?.invoke(pointerId, info) != 0) state.read(info.reinterpret())
    }
}

/** Reads the fields of a POINTER_PEN_INFO, which are 32 bits each. */
internal fun PenState.read(info: CPointer<UIntVar>) {
    isEraser = info[PEN_FLAGS] and PEN_ERASES != 0u
    if (info[POINTER_FLAGS] and POINTER_IN_CONTACT == 0u) return
    val knowsPressure = info[PEN_MASK] and PEN_HAS_PRESSURE != 0u
    touched(if (knowsPressure) info[PEN_PRESSURE].toFloat() / MAX_PEN_PRESSURE else 1f)
}

/** Whether Windows made a mouse message of a pen's, by the message's extra information. A finger's has one bit more. */
internal fun isMadeByPen(extra: Long): Boolean = extra and PEN_OR_TOUCH_MASK == MADE_BY_PEN

private fun onQueuedMessage(code: Int, wParam: WPARAM, lParam: LPARAM): LRESULT {
    val message = lParam.toCPointer<MSG>()?.pointed
    if (code >= 0 && message != null && message.message.toInt() in WM_POINTERUPDATE..WM_POINTERUP) {
        message.hwnd?.let(WindowsPen::watch)
    }
    return CallNextHookEx(null, code, wParam, lParam)
}

private fun onWindowMessage(window: HWND?, message: UInt, wParam: WPARAM, lParam: LPARAM): LRESULT {
    val own = WindowsPen.note(window, message.toInt(), wParam.convert<UInt>() and POINTER_ID_MASK)
        ?: return DefWindowProcW(window, message, wParam, lParam)
    return CallWindowProcW(own, window, message, wParam, lParam)
}

// Windows 8's pointer messages, which the headers of Kotlin/Native leave out.
private const val WM_POINTERUPDATE = 0x0245
private const val WM_POINTERDOWN = 0x0246
private const val WM_POINTERUP = 0x0247
private const val POINTER_ID_MASK = 0xFFFFu

private const val PEN_INFO_BYTES = 120
private const val POINTER_FLAGS = 3
private const val POINTER_IN_CONTACT = 0x4u
private const val PEN_FLAGS = 24
private const val PEN_MASK = 25
private const val PEN_PRESSURE = 26

/** The pen is upside down (PEN_FLAG_INVERTED), or touches with its eraser (PEN_FLAG_ERASER). */
private const val PEN_ERASES = 0x6u
private const val PEN_HAS_PRESSURE = 0x1u
private const val MAX_PEN_PRESSURE = 1024f

private const val PEN_OR_TOUCH_MASK = 0xFFFFFF80L
private const val MADE_BY_PEN = 0xFF515700L
