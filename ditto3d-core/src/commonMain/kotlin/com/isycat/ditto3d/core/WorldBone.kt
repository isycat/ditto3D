package com.isycat.ditto3d.core

import kotlin.math.PI

private const val DEGREES_PER_RADIAN = (180.0 / PI).toFloat()

/** Where a bone is in the pose it has now, and its roll at rest. */
data class WorldBone(val head: Vec3, val tail: Vec3, val rollDeg: Float) {
    /** The roll in radians, as the kernel counts it. */
    val roll: Float get() = rollDeg / DEGREES_PER_RADIAN

    companion object {
        fun fromKernel(head: Vec3, tail: Vec3, roll: Float) = WorldBone(head, tail, roll * DEGREES_PER_RADIAN)
    }
}
