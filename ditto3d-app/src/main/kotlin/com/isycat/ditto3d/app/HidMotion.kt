package com.isycat.ditto3d.app

import com.isycat.ditto3d.core.MotionLayout
import com.isycat.ditto3d.core.parseMotionDescriptor
import com.isycat.ditto3d.viewport.MotionInput
import org.hid4java.HidDevice
import org.hid4java.HidManager
import org.hid4java.HidServices
import org.hid4java.HidServicesSpecification
import kotlin.concurrent.thread

/**
 * Six-axis SpaceMouse HID reader ported directly from dittoCAD's `HidMotion.kt`.
 * Runs on a daemon thread, automatically connects/reconnects 3Dconnexion and standard HID
 * multi-axis controllers, parses the device's own HID report descriptor (falling back to
 * [MotionLayout.THREE_D_CONNEXION]), and overwrites [MotionInput]'s latest deflection.
 */
internal object HidMotion {
    @Volatile
    private var stopping: Boolean = false

    fun stop() {
        stopping = true
    }

    fun started(): MotionInput = MotionInput().also { input ->
        stopping = false
        thread(isDaemon = true, name = "ditto3d-spacemouse") {
            runCatching { readLoop(input) }.onFailure { err ->
                System.err.println("ditto3d SpaceMouse HID reader stopped: ${err.message}")
            }
        }
    }

    private fun readLoop(input: MotionInput) {
        val spec = HidServicesSpecification().apply {
            isAutoStart = false
            isAutoShutdown = false
        }
        val services = HidManager.getHidServices(spec)
        while (!stopping) {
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
        val descriptor = ByteArray(DESCRIPTOR_BYTES).let { it.copyOf(device.getReportDescriptor(it).coerceAtLeast(0)) }
        val layout = parseMotionDescriptor(descriptor) ?: MotionLayout.THREE_D_CONNEXION
        input.connected(device.product?.takeIf { it.isNotBlank() } ?: device.manufacturer ?: DEFAULT_DEVICE)
        val report = ByteArray(REPORT_BYTES)
        try {
            while (!stopping) {
                val read = device.read(report, READ_TIMEOUT_MILLIS)
                if (read < 0) break
                if (read > 0) input.report(layout.decode(report.copyOf(read), input.motion()))
            }
        } finally {
            runCatching { device.close() }
            input.connected(null)
        }
    }

    private const val USAGE_MASK = 0xFFFF
    private const val RESCAN_MILLIS = 2000L
    private const val READ_TIMEOUT_MILLIS = 500
    private const val DESCRIPTOR_BYTES = 4096
    private const val REPORT_BYTES = 64
    private const val DEFAULT_DEVICE = "3D mouse"
}
