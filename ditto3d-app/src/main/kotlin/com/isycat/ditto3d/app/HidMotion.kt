package com.isycat.ditto3d.app

import com.isycat.ditto3d.core.MotionLayout
import com.isycat.ditto3d.core.SixAxis
import com.isycat.ditto3d.core.parseMotionDescriptor
import com.isycat.ditto3d.viewport.MotionInput
import org.hid4java.HidDevice
import org.hid4java.HidManager
import org.hid4java.HidServices
import org.hid4java.HidServicesSpecification
import kotlin.concurrent.thread

/**
 * Six-axis SpaceMouse HID reader ported directly from dittoCAD's `HidMotion.kt`.
 * Runs on a high-priority daemon thread so heavy CPU load never starves HID reads or drops
 * release-to-zero reports, drains queued HID backlog to the newest packet, and resets to
 * [SixAxis.STILL] on idle timeout so the camera never drifts under load.
 */
internal object HidMotion {
    @Volatile
    private var stopping: Boolean = false

    fun stop() {
        stopping = true
    }

    fun started(): MotionInput = MotionInput().also(::start)

    fun start(input: MotionInput) {
        stopping = false
        thread(isDaemon = true, name = "ditto3d-spacemouse", priority = Thread.MAX_PRIORITY) {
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
            pollReports(device, layout, report, input)
        } finally {
            runCatching { device.close() }
            input.connected(null)
        }
    }

    private fun pollReports(device: HidDevice, layout: MotionLayout, report: ByteArray, input: MotionInput) {
        while (!stopping) {
            val read = device.read(report, READ_TIMEOUT_MILLIS)
            if (read < 0) return
            if (read == 0) {
                // A held SpaceMouse streams at 62.5–125 Hz; silence means the cap is at rest and a
                // trailing zero packet was dropped under load, so force STILL immediately to prevent drift.
                if (input.moving) input.report(SixAxis.STILL)
                continue
            }
            val latest = drainBacklog(device, layout, report, layout.decode(report.copyOf(read), input.motion()))
            input.report(latest)
        }
    }

    private fun drainBacklog(device: HidDevice, layout: MotionLayout, report: ByteArray, initial: SixAxis): SixAxis {
        var latest = initial
        var drained = 0
        while (drained < MAX_BACKLOG_DRAIN && !stopping) {
            val more = device.read(report, 0)
            if (more <= 0) break
            latest = layout.decode(report.copyOf(more), latest)
            drained++
        }
        return latest
    }

    private const val USAGE_MASK = 0xFFFF
    private const val RESCAN_MILLIS = 2000L
    private const val READ_TIMEOUT_MILLIS = 120
    private const val MAX_BACKLOG_DRAIN = 32
    private const val DESCRIPTOR_BYTES = 4096
    private const val REPORT_BYTES = 64
    private const val DEFAULT_DEVICE = "3D mouse"
}
