package com.isycat.ditto3d.app

import com.isycat.ditto3d.core.MotionLayout
import com.isycat.ditto3d.viewport.MotionInput
import org.hid4java.HidDevice
import org.hid4java.HidManager
import org.hid4java.HidServices
import org.hid4java.HidServicesSpecification
import kotlin.concurrent.thread

/**
 * Six-axis SpaceMouse HID reader ported directly from dittoCAD's `HidMotion.kt`.
 * Runs on a daemon thread, automatically connects/reconnects 3Dconnexion and standard HID
 * multi-axis controllers, and overwrites [MotionInput]'s latest deflection without blocking the UI.
 */
internal object HidMotion {
    fun started(): MotionInput = MotionInput().also { input ->
        thread(isDaemon = true, name = "ditto3d-spacemouse") {
            runCatching { readLoop(input) }
        }
    }

    private fun readLoop(input: MotionInput) {
        val services = HidManager.getHidServices(HidServicesSpecification().apply { isAutoStart = false })
        while (true) {
            val device = findMultiAxis(services)?.takeIf { it.open() }
            if (device == null) {
                Thread.sleep(RESCAN_MILLIS)
                continue
            }
            readFrom(device, input)
        }
    }

    private fun findMultiAxis(services: HidServices): HidDevice? = services.attachedHidDevices.firstOrNull {
        it.usagePage and USAGE_MASK == MotionLayout.GENERIC_DESKTOP &&
            it.usage and USAGE_MASK == MotionLayout.MULTI_AXIS_CONTROLLER
    }

    private fun readFrom(device: HidDevice, input: MotionInput) {
        val layout = MotionLayout.THREE_D_CONNEXION
        input.connected(device.product?.takeIf { it.isNotBlank() } ?: device.manufacturer ?: DEFAULT_DEVICE)
        val report = ByteArray(REPORT_BYTES)
        try {
            while (true) {
                val read = device.read(report, READ_TIMEOUT_MILLIS)
                if (read < 0) break
                if (read > 0) input.report(layout.decode(report.copyOf(read), input.motion()))
            }
        } finally {
            device.close()
            input.connected(null)
        }
    }

    private const val USAGE_MASK = 0xFFFF
    private const val RESCAN_MILLIS = 2000L
    private const val READ_TIMEOUT_MILLIS = 500
    private const val REPORT_BYTES = 64
    private const val DEFAULT_DEVICE = "3D mouse"
}
