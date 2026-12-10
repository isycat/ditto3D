package com.isycat.ditto3d.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.tan

/** One of a six-axis controller's axes (3Dconnexion SpaceMouse), in HID order. */
enum class MotionAxis { TX, TY, TZ, RX, RY, RZ }

/**
 * Six-axis controller cap deflection in `[-1, 1]`, matching dittoCAD's `SixAxis.kt` conventions.
 */
data class SixAxis(
    val tx: Double = 0.0,
    val ty: Double = 0.0,
    val tz: Double = 0.0,
    val rx: Double = 0.0,
    val ry: Double = 0.0,
    val rz: Double = 0.0,
) {
    operator fun get(axis: MotionAxis): Double = when (axis) {
        MotionAxis.TX -> tx
        MotionAxis.TY -> ty
        MotionAxis.TZ -> tz
        MotionAxis.RX -> rx
        MotionAxis.RY -> ry
        MotionAxis.RZ -> rz
    }

    fun with(axis: MotionAxis, value: Double): SixAxis = when (axis) {
        MotionAxis.TX -> copy(tx = value)
        MotionAxis.TY -> copy(ty = value)
        MotionAxis.TZ -> copy(tz = value)
        MotionAxis.RX -> copy(rx = value)
        MotionAxis.RY -> copy(ry = value)
        MotionAxis.RZ -> copy(rz = value)
    }

    val still: Boolean get() = MotionAxis.entries.all { abs(this[it]) < DEAD_ZONE }

    companion object {
        val STILL: SixAxis = SixAxis()
        const val DEAD_ZONE: Double = 0.04
    }
}

enum class FlightMode { MOVES_MODEL, MOVES_CAMERA }

data class Flight(
    val mode: FlightMode = FlightMode.MOVES_MODEL,
    val panZoomSpeed: Double = 1.0,
    val turnSpeed: Double = 1.0,
    val dominantOnly: Boolean = false,
    val reversed: Set<MotionAxis> = emptySet(),
    val off: Set<MotionAxis> = emptySet(),
) {
    companion object {
        const val TURN_RATE: Double = PI
        const val PAN_RATE: Double = 1.0
        const val ZOOM_RATE: Double = 1.5
    }
}

/**
 * Moves [OrbitCamera] by a 6-axis controller deflection [motion] held for [seconds] about [pivot],
 * matching dittoCAD's `Flight.kt` feel in ditto3D's Y-up coordinate frame.
 */
fun OrbitCamera.flown(motion: SixAxis, seconds: Double, pivot: Vec3, flight: Flight = Flight()): OrbitCamera {
    val pushed = MotionAxis.entries.fold(SixAxis.STILL) { m, axis -> m.with(axis, flight.taken(axis, motion[axis])) }
        .let { if (flight.dominantOnly) dominantAxis(it) else it }
    val sense = if (flight.mode == FlightMode.MOVES_MODEL) -1.0 else 1.0
    val turn = (sense * Flight.TURN_RATE * flight.turnSpeed * seconds).toFloat()
    val pan = (sense * Flight.PAN_RATE * flight.panZoomSpeed * seconds).toFloat()
    val zoom = sense * Flight.ZOOM_RATE * flight.panZoomSpeed * seconds

    val turned = if (pushed.rz == 0.0 && pushed.rx == 0.0) {
        this
    } else {
        orbitAbout(pivot, (pushed.rz * turn).toFloat(), (pushed.rx * turn).toFloat())
    }
    val depth = turned.depthOf(pivot).takeIf { it > OrbitCamera.MIN_DISTANCE } ?: turned.distance
    val worldHeight = 2f * (if (turned.isOrthographic) turned.distance else depth) *
        tan(turned.fovDegrees * OrbitCamera.HALF * OrbitCamera.DEG_TO_RAD)
    val across = if (pushed.tx == 0.0) turned else turned.pan(-(pushed.tx * pan).toFloat() * worldHeight, 0f)
    val panned = if (pushed.tz == 0.0) {
        across
    } else {
        across.copy(target = across.target + Vec3.UNIT_Y * (pushed.tz * pan).toFloat() * worldHeight)
    }
    if (pushed.ty == 0.0) return panned
    val factor = exp(-pushed.ty * zoom).toFloat()
    val clampedDist = (panned.distance * factor).coerceIn(OrbitCamera.MIN_DISTANCE, OrbitCamera.MAX_DISTANCE)
    val eff = clampedDist / panned.distance.coerceAtLeast(OrbitCamera.EPSILON)
    return panned.copy(target = pivot + (panned.target - pivot) * eff, distance = clampedDist)
}

private fun Flight.taken(axis: MotionAxis, value: Double): Double = when (axis) {
    in off -> 0.0
    in reversed -> -beyondDeadZone(value)
    else -> beyondDeadZone(value)
}

private fun beyondDeadZone(value: Double): Double =
    if (abs(value) < SixAxis.DEAD_ZONE) 0.0 else sign(value) * (abs(value) - SixAxis.DEAD_ZONE) / (1.0 - SixAxis.DEAD_ZONE)

private fun dominantAxis(motion: SixAxis): SixAxis =
    MotionAxis.entries.filter { it != MotionAxis.RY }.maxBy { abs(motion[it]) }.let { SixAxis.STILL.with(it, motion[it]) }

/** HID report layout decoder ported directly from dittoCAD's `MotionReports.kt` (supports 3Dconnexion SpaceMouse). */
data class AxisField(
    val axis: MotionAxis,
    val reportId: Int,
    val bitOffset: Int,
    val bitSize: Int,
    val logicalMin: Int,
    val logicalMax: Int,
) {
    fun valueIn(data: ByteArray): Double? {
        if (bitOffset + bitSize > data.size * Byte.SIZE_BITS) return null
        val raw = (0 until bitSize).fold(0L) { bits, i ->
            val at = bitOffset + i
            bits or ((data[at / Byte.SIZE_BITS].toLong() shr (at % Byte.SIZE_BITS) and 1L) shl i)
        }
        val value = if (logicalMin < 0 && raw and (1L shl (bitSize - 1)) != 0L) raw - (1L shl bitSize) else raw
        return normalised(value.toDouble())
    }

    private fun normalised(value: Double): Double = when {
        logicalMin < 0 && logicalMax > 0 -> value / if (value >= 0) logicalMax.toDouble() else -logicalMin.toDouble()
        logicalMax > logicalMin -> 2.0 * (value - logicalMin) / (logicalMax - logicalMin) - 1.0
        else -> 0.0
    }.coerceIn(-1.0, 1.0)
}

data class MotionLayout(val fields: List<AxisField>, val numbered: Boolean) {
    fun decode(reportId: Int, data: ByteArray, previous: SixAxis): SixAxis =
        fields.filter { it.reportId == reportId }.fold(previous) { motion, field ->
            field.valueIn(data)?.let { motion.with(field.axis, it) } ?: motion
        }

    fun decode(report: ByteArray, previous: SixAxis): SixAxis = when {
        !numbered -> decode(0, report, previous)
        report.isEmpty() -> previous
        else -> decode(report[0].toInt() and BYTE_MASK, report.copyOfRange(1, report.size), previous)
    }

    companion object {
        const val GENERIC_DESKTOP: Int = 0x01
        const val MULTI_AXIS_CONTROLLER: Int = 0x08
        private const val WORD = 16
        private const val FULL_SCALE = 350
        private const val BYTE_MASK = 0xFF

        val THREE_D_CONNEXION: MotionLayout = MotionLayout(
            MotionAxis.entries.mapIndexed { i, axis -> AxisField(axis, 1, i * WORD, WORD, -FULL_SCALE, FULL_SCALE) } +
                listOf(MotionAxis.RX, MotionAxis.RY, MotionAxis.RZ).mapIndexed { i, axis ->
                    AxisField(axis, 2, i * WORD, WORD, -FULL_SCALE, FULL_SCALE)
                },
            numbered = true,
        )
    }
}
