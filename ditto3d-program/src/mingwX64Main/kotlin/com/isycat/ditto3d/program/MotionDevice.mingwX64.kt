@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.core.MotionLayout
import com.isycat.ditto3d.viewport.MotionDevice
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.windows.GetCurrentThread
import platform.windows.GetRawInputDeviceInfoW
import platform.windows.GetRawInputDeviceList
import platform.windows.HANDLE
import platform.windows.RAWINPUTDEVICELIST
import platform.windows.RIDI_DEVICEINFO
import platform.windows.RIDI_DEVICENAME
import platform.windows.RID_DEVICE_INFO
import platform.windows.RIM_TYPEHID
import platform.windows.SetThreadPriority
import platform.windows.THREAD_PRIORITY_HIGHEST
import platform.windows.WCHARVar

/**
 * Found through Windows' own list of input devices, which opens none of them: hidapi's search opens every HID device at
 * each look, mice and keyboards included.
 */
internal actual fun openMotionDevice(): MotionDevice? = motionDevicePath()?.let(::openHidapiDevice)

internal actual fun raiseThreadPriority() {
    SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_HIGHEST.convert())
}

private fun motionDevicePath(): String? = memScoped {
    val entryBytes = sizeOf<RAWINPUTDEVICELIST>().convert<UInt>()
    val count = alloc<UIntVar>()
    if (GetRawInputDeviceList(null, count.ptr, entryBytes) != 0u || count.value == 0u) return null
    val devices = allocArray<RAWINPUTDEVICELIST>(count.value.toInt())
    val listed = GetRawInputDeviceList(devices, count.ptr, entryBytes).toInt()
    (0 until listed)
        .filter { devices[it].dwType == RIM_TYPEHID.convert<UInt>() }
        .firstNotNullOfOrNull { index -> devices[index].hDevice?.takeIf { isMotionDevice(it) }?.let { pathOf(it) } }
}

private fun MemScope.isMotionDevice(device: HANDLE): Boolean {
    val info = alloc<RID_DEVICE_INFO>()
    val size = alloc<UIntVar>()
    size.value = sizeOf<RID_DEVICE_INFO>().convert()
    info.cbSize = size.value
    if (GetRawInputDeviceInfoW(device, RIDI_DEVICEINFO.convert(), info.ptr, size.ptr).toInt() <= 0) return false
    return info.hid.usUsagePage.toInt() == MotionLayout.GENERIC_DESKTOP && info.hid.usUsage.toInt() == MotionLayout.MULTI_AXIS_CONTROLLER
}

private fun MemScope.pathOf(device: HANDLE): String? {
    val length = alloc<UIntVar>()
    if (GetRawInputDeviceInfoW(device, RIDI_DEVICENAME.convert(), null, length.ptr) != 0u || length.value == 0u) return null
    val path = allocArray<WCHARVar>(length.value.toInt() + 1)
    return if (GetRawInputDeviceInfoW(device, RIDI_DEVICENAME.convert(), path, length.ptr).toInt() > 0) path.toKString() else null
}
