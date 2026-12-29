@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.viewport.MotionDevice
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.O_CLOEXEC
import platform.posix.O_RDONLY
import platform.posix.POLLIN
import platform.posix.close
import platform.posix.closedir
import platform.posix.ioctl
import platform.posix.open
import platform.posix.opendir
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.readdir

private const val DEVICES = "/dev"
private const val DEVICE_PREFIX = "hidraw"

/** The start of a multi-axis controller's descriptor: usage page Generic Desktop (0x01), usage Multi-axis Controller (0x08). */
private val MULTI_AXIS_START = byteArrayOf(0x05, 0x01, 0x09, 0x08)

// linux/hidraw.h: the descriptor's size, the descriptor (a 32-bit size, then up to 4096 bytes) and the device's name.
private const val HIDIOCGRDESCSIZE = 0x80044801uL
private const val HIDIOCGRDESC = 0x90044802uL
private const val HIDIOCGRAWNAME = 0x80804804uL
private const val NAME_BYTES = 128
private const val SIZE_BYTES = 4
private const val DESCRIPTOR_BYTES = 4096
private const val BYTE_MASK = 0xFF
private const val BYTE_BITS = 8

/** The first multi-axis controller the kernel's hidraw offers and lets this person open. */
internal actual fun openMotionDevice(): MotionDevice? = hidrawNames().firstNotNullOfOrNull { name ->
    val file = open("$DEVICES/$name", O_RDONLY or O_CLOEXEC)
    if (file < 0) return@firstNotNullOfOrNull null
    val descriptor = readDescriptor(file)
    if (descriptor.size >= MULTI_AXIS_START.size && descriptor.copyOf(MULTI_AXIS_START.size).contentEquals(MULTI_AXIS_START)) {
        HidrawDevice(file, descriptor)
    } else {
        close(file)
        null
    }
}

/** Raising a thread's priority takes a privilege on Linux, so it stays as it is. */
internal actual fun raiseThreadPriority() = Unit

private fun hidrawNames(): List<String> {
    val directory = opendir(DEVICES) ?: return emptyList()
    return try {
        generateSequence { readdir(directory) }
            .map { it.pointed.d_name.toKString() }
            .filter { it.startsWith(DEVICE_PREFIX) }
            .sorted()
            .toList()
    } finally {
        closedir(directory)
    }
}

private fun readDescriptor(file: Int): ByteArray = memScoped {
    val size = alloc<IntVar>()
    if (ioctl(file, HIDIOCGRDESCSIZE, size.ptr) < 0 || size.value !in 1..DESCRIPTOR_BYTES) return ByteArray(0)
    val request = ByteArray(SIZE_BYTES + DESCRIPTOR_BYTES)
    repeat(SIZE_BYTES) { request[it] = (size.value shr (it * BYTE_BITS) and BYTE_MASK).toByte() }
    val answered = request.usePinned { ioctl(file, HIDIOCGRDESC, it.addressOf(0)) }
    if (answered < 0) ByteArray(0) else request.copyOfRange(SIZE_BYTES, SIZE_BYTES + size.value)
}

private class HidrawDevice(private val file: Int, override val descriptor: ByteArray) : MotionDevice {
    override val name: String? = ByteArray(NAME_BYTES).let { bytes ->
        if (bytes.usePinned { ioctl(file, HIDIOCGRAWNAME, it.addressOf(0)) } < 0) null else bytes.toKString()
    }

    override fun read(report: ByteArray, timeoutMillis: Int): Int = memScoped {
        val waiting = alloc<pollfd>()
        waiting.fd = file
        waiting.events = POLLIN.toShort()
        when (poll(waiting.ptr, 1u, timeoutMillis)) {
            0 -> 0
            1 -> {
                val size = report.usePinned { platform.posix.read(file, it.addressOf(0), report.size.convert()) }.toInt()
                if (size > 0) size else -1
            }
            else -> -1
        }
    }

    override fun close() {
        platform.posix.close(file)
    }
}
