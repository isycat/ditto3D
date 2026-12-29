package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.MotionLayout
import com.isycat.ditto3d.core.SixAxis
import com.isycat.ditto3d.core.parseMotionDescriptor

/** An open six-axis controller (3Dconnexion SpaceMouse), as the system's HID layer reads it. */
interface MotionDevice : AutoCloseable {
    val name: String?

    /** Its HID report descriptor, empty where the system does not give it. */
    val descriptor: ByteArray

    /** Reads one report into [report] and returns its length: 0 after [timeoutMillis] without one, negative once it is unplugged. */
    fun read(report: ByteArray, timeoutMillis: Int): Int
}

/**
 * Hands a [MotionDevice]'s reports to [input], for a thread of its own: it takes the newest of the reports that queued
 * up, and resets to [SixAxis.STILL] after a silence, so the camera never drifts when a busy computer drops the report
 * that says the cap was let go.
 */
class MotionReader(private val input: MotionInput) {
    /** Reads [device] until it is unplugged, then closes it. */
    fun readFrom(device: MotionDevice) {
        val layout = parseMotionDescriptor(device.descriptor) ?: MotionLayout.THREE_D_CONNEXION
        input.connected(device.name?.takeIf { it.isNotBlank() } ?: DEFAULT_NAME)
        try {
            readReports(device, layout)
        } finally {
            device.close()
            input.connected(null)
        }
    }

    private fun readReports(device: MotionDevice, layout: MotionLayout) {
        val report = ByteArray(REPORT_BYTES)
        while (true) {
            val read = device.read(report, READ_TIMEOUT_MILLIS)
            if (read < 0) return
            if (read == 0) {
                // A pushed cap reports at 62.5 to 125 Hz, so silence means that it is at rest.
                if (input.moving) input.report(SixAxis.STILL)
            } else {
                input.report(newest(device, layout, report, layout.decode(report.copyOf(read), input.motion())))
            }
        }
    }

    private fun newest(device: MotionDevice, layout: MotionLayout, report: ByteArray, first: SixAxis): SixAxis {
        var latest = first
        repeat(MAX_QUEUED_REPORTS) {
            val read = device.read(report, 0)
            if (read <= 0) return latest
            latest = layout.decode(report.copyOf(read), latest)
        }
        return latest
    }

    private companion object {
        const val DEFAULT_NAME = "3D mouse"
        const val READ_TIMEOUT_MILLIS = 120
        const val MAX_QUEUED_REPORTS = 32
        const val REPORT_BYTES = 64
    }
}
