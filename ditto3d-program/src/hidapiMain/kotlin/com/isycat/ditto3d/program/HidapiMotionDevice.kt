@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.program.hidapi.hid_close
import com.isycat.ditto3d.program.hidapi.hid_device
import com.isycat.ditto3d.program.hidapi.hid_get_product_string
import com.isycat.ditto3d.program.hidapi.hid_get_report_descriptor
import com.isycat.ditto3d.program.hidapi.hid_open_path
import com.isycat.ditto3d.program.hidapi.hid_read_timeout
import com.isycat.ditto3d.viewport.MotionDevice
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.posix.wchar_tVar

private const val NAME_CHARS = 128
private const val DESCRIPTOR_BYTES = 4096

/** Opens the controller at [path], as the system names it, through hidapi; null where it is gone or refused. */
internal fun openHidapiDevice(path: String): MotionDevice? = hid_open_path(path)?.let(::HidapiMotionDevice)

private class HidapiMotionDevice(private val device: CPointer<hid_device>) : MotionDevice {
    override val name: String? = memScoped {
        val text = allocArray<wchar_tVar>(NAME_CHARS)
        if (hid_get_product_string(device, text, NAME_CHARS.convert()) == 0) readText(text) else null
    }

    /** A `wchar_t` is 16 bits wide on Windows and 32 on macOS, for which Kotlin has no `toKString`. */
    private fun readText(text: CPointer<wchar_tVar>): String = buildString {
        for (index in 0 until NAME_CHARS) {
            val code = text[index].toInt()
            if (code == 0) break
            append(code.toChar())
        }
    }

    override val descriptor: ByteArray = ByteArray(DESCRIPTOR_BYTES).let { bytes ->
        val length = bytes.usePinned { hid_get_report_descriptor(device, it.addressOf(0).reinterpret(), bytes.size.convert()) }
        bytes.copyOf(length.coerceAtLeast(0))
    }

    override fun read(report: ByteArray, timeoutMillis: Int): Int =
        report.usePinned { hid_read_timeout(device, it.addressOf(0).reinterpret(), report.size.convert(), timeoutMillis) }

    override fun close() = hid_close(device)
}
