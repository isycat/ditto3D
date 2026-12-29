@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.RTLD_NOW
import platform.posix.dlopen
import platform.posix.dlsym
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal actual fun openPenReader(): PenReader? = XInputDevices.open()?.let(::X11Pen)

private typealias Bytes = CPointer<ByteVar>
private typealias CloseCall = CFunction<(COpaquePointer) -> Int>
private typealias AtomCall = CFunction<(COpaquePointer, Bytes, Int) -> ULong>
private typealias InputVersionCall = CFunction<(COpaquePointer, CPointer<IntVar>, CPointer<IntVar>) -> Int>
private typealias QueryCall = CFunction<(COpaquePointer, Int, CPointer<IntVar>) -> Bytes?>
private typealias FreeCall = CFunction<(COpaquePointer) -> Unit>

/** One of XInput's devices. X11's own pointer is one as well: it takes on the axes of the device that last moved it. */
private class XInputDevice(val id: Int, val isPointer: Boolean, val name: String, val pressure: PressureAxis?)

/** How hard the device [source] is pressed, from 0 to 1. */
private class PressureAxis(val source: Int, val value: Float)

/** Asks XInput, the X11 extension that knows pens, for its devices, on a connection of its own. */
private class XInputDevices(
    private val display: COpaquePointer,
    private val query: CPointer<QueryCall>,
    private val free: CPointer<FreeCall>,
    private val pressureLabel: ULong,
) {
    /** The devices of a [group], [ALL_DEVICES] or [ALL_MASTER_DEVICES]. */
    fun list(group: Int): List<XInputDevice> = memScoped {
        val count = alloc<IntVar>()
        val first = query(display, group, count.ptr) ?: return emptyList()
        val devices = List(count.value) { deviceAt(first.at(it * DEVICE_BYTES)) }
        free(first)
        devices
    }

    private fun deviceAt(at: Bytes) = XInputDevice(
        id = at.int(0),
        isPointer = at.int(DEVICE_USE) == MASTER_POINTER,
        name = at.pointer(DEVICE_NAME)?.toKString().orEmpty(),
        pressure = pressureOf(at),
    )

    private fun pressureOf(device: Bytes): PressureAxis? {
        val classes = device.pointer(DEVICE_CLASSES)?.reinterpret<CPointerVar<ByteVar>>() ?: return null
        val axis = (0 until device.int(DEVICE_CLASS_COUNT)).firstNotNullOfOrNull { i ->
            classes[i]?.takeIf { it.int(0) == VALUATOR_CLASS && it.ulong(AXIS_LABEL) == pressureLabel }
        } ?: return null
        val least = axis.double(AXIS_MIN)
        val range = axis.double(AXIS_MAX) - least
        return if (range > 0.0) PressureAxis(axis.int(CLASS_SOURCE), ((axis.double(AXIS_VALUE) - least) / range).toFloat()) else null
    }

    companion object {
        /** Null where the display or the extension is missing. */
        fun open(): XInputDevices? {
            val x11 = dlopen("libX11.so.6", RTLD_NOW) ?: return null
            val xi = dlopen("libXi.so.6", RTLD_NOW) ?: return null
            val connect = dlsym(x11, "XOpenDisplay")?.reinterpret<CFunction<(COpaquePointer?) -> COpaquePointer?>>()
            val atom = dlsym(x11, "XInternAtom")?.reinterpret<AtomCall>()
            val query = dlsym(xi, "XIQueryDevice")?.reinterpret<QueryCall>()
            val free = dlsym(xi, "XIFreeDeviceInfo")?.reinterpret<FreeCall>()
            if (connect == null || atom == null || query == null || free == null) return null
            val display = connect(null) ?: return null
            if (!answers(xi, display)) {
                dlsym(x11, "XCloseDisplay")?.reinterpret<CloseCall>()?.invoke(display)
                return null
            }
            return XInputDevices(display, query, free, memScoped { atom(display, "Abs Pressure".cstr.ptr, 0) })
        }

        /** Whether the display speaks XInput 2, which it has to be asked before anything else. */
        private fun answers(xi: COpaquePointer, display: COpaquePointer): Boolean = memScoped {
            val version = dlsym(xi, "XIQueryVersion")?.reinterpret<InputVersionCall>() ?: return false
            val major = alloc<IntVar>().apply { value = 2 }
            val minor = alloc<IntVar>()
            version(display, major.ptr, minor.ptr) == 0
        }
    }
}

/**
 * The pen that moves X11's pointer. Compose's window only hears where the pointer is, so the pointer's pressure is asked
 * for beside it.
 */
private class X11Pen(private val devices: XInputDevices) : PenReader {
    /** Every pen by its device's id. The eraser end of one is a device of its own. */
    private var pens = emptyMap<Int, PenState>()
    private var lookedAt = TimeSource.Monotonic.markNow()

    init {
        findPens()
    }

    override fun reading(): StylusReading? {
        // A display without a pen is only asked now and then whether one was plugged in.
        if (pens.isEmpty() && lookedAt.elapsedNow() < LOOK_AGAIN) return null
        if (pens.isEmpty()) findPens()
        if (pens.isEmpty()) return null
        val pressure = devices.list(ALL_MASTER_DEVICES).firstOrNull { it.isPointer }?.pressure ?: return null
        if (pressure.source !in pens) findPens()
        val pen = pens[pressure.source] ?: return null
        if (pressure.value > 0f) pen.touched(pressure.value)
        return pen.reading()
    }

    private fun findPens() {
        lookedAt = TimeSource.Monotonic.markNow()
        pens = devices.list(ALL_DEVICES).filter { !it.isPointer && it.pressure != null }.associate {
            it.id to (pens[it.id] ?: PenState(isEraser = it.name.contains("eraser", ignoreCase = true)))
        }
    }

    private companion object {
        val LOOK_AGAIN = 2.seconds
    }
}

private fun Bytes.at(offset: Int): Bytes = checkNotNull(plus(offset))
private fun Bytes.int(offset: Int): Int = at(offset).reinterpret<IntVar>()[0]
private fun Bytes.ulong(offset: Int): ULong = at(offset).reinterpret<ULongVar>()[0]
private fun Bytes.double(offset: Int): Double = at(offset).reinterpret<DoubleVar>()[0]
private fun Bytes.pointer(offset: Int): Bytes? = at(offset).reinterpret<CPointerVar<ByteVar>>()[0]

private const val ALL_DEVICES = 0
private const val ALL_MASTER_DEVICES = 1
private const val MASTER_POINTER = 1
private const val VALUATOR_CLASS = 2

// Where the fields that are read stand in XInput's 64-bit structures.
private const val DEVICE_BYTES = 40
private const val DEVICE_NAME = 8
private const val DEVICE_USE = 16
private const val DEVICE_CLASS_COUNT = 28
private const val DEVICE_CLASSES = 32
private const val CLASS_SOURCE = 4
private const val AXIS_LABEL = 16
private const val AXIS_MIN = 24
private const val AXIS_MAX = 32
private const val AXIS_VALUE = 40
