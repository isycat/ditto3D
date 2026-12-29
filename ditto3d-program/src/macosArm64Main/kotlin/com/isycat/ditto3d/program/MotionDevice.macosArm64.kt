@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.core.MotionLayout
import com.isycat.ditto3d.program.hidapi.hid_enumerate
import com.isycat.ditto3d.program.hidapi.hid_free_enumeration
import com.isycat.ditto3d.viewport.MotionDevice
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import platform.posix.QOS_CLASS_USER_INTERACTIVE
import platform.posix.pthread_set_qos_class_self_np

private const val ANY_ID: UShort = 0u

internal actual fun openMotionDevice(): MotionDevice? {
    val devices = hid_enumerate(ANY_ID, ANY_ID) ?: return null
    val path = try {
        generateSequence(devices.pointed) { it.next?.pointed }
            .firstOrNull {
                it.usage_page.toInt() == MotionLayout.GENERIC_DESKTOP && it.usage.toInt() == MotionLayout.MULTI_AXIS_CONTROLLER
            }
            ?.path
            ?.toKString()
    } finally {
        hid_free_enumeration(devices)
    }
    return path?.let(::openHidapiDevice)
}

internal actual fun raiseThreadPriority() {
    pthread_set_qos_class_self_np(QOS_CLASS_USER_INTERACTIVE, 0)
}
