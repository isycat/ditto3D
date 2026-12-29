@file:OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.viewport.HostMotion
import com.isycat.ditto3d.viewport.Motion
import com.isycat.ditto3d.viewport.MotionDevice
import com.isycat.ditto3d.viewport.MotionInput
import com.isycat.ditto3d.viewport.MotionReader
import platform.posix.usleep
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

/** The six-axis controller plugged in now, opened for reading; null where there is none or the system refuses it. */
internal expect fun openMotionDevice(): MotionDevice?

/** Puts the calling thread ahead of the program's others, so a busy computer never delays its reports. */
internal expect fun raiseThreadPriority()

/** Flies the camera with a 3Dconnexion SpaceMouse, read on a thread of its own for as long as the program runs. */
internal object SpaceMouse {
    private const val RESCAN_MICROS = 2_000_000u

    fun start() {
        val input = MotionInput()
        HostMotion.motion = Motion(input)
        Worker.start(name = "ditto3d-spacemouse").execute(TransferMode.SAFE, { input }) { readForever(it) }
    }

    private fun readForever(input: MotionInput) {
        raiseThreadPriority()
        val reader = MotionReader(input)
        while (true) {
            openMotionDevice()?.let(reader::readFrom)
            usleep(RESCAN_MICROS)
        }
    }
}
