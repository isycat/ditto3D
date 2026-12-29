package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import kotlin.math.cos
import kotlin.math.sin

internal fun identityMat4(): FloatArray = floatArrayOf(
    1f, 0f, 0f, 0f,
    0f, 1f, 0f, 0f,
    0f, 0f, 1f, 0f,
    0f, 0f, 0f, 1f,
)

internal fun translationMat4(dx: Float, dy: Float, dz: Float): FloatArray = floatArrayOf(
    1f, 0f, 0f, 0f,
    0f, 1f, 0f, 0f,
    0f, 0f, 1f, 0f,
    dx, dy, dz, 1f,
)

internal fun rotationAroundPivotMat4(pivot: Vec3, axis: Vec3, angleRad: Float): FloatArray {
    val a = axis.normalized()
    val c = cos(angleRad)
    val s = sin(angleRad)
    val t = 1f - c
    val r00 = t * a.x * a.x + c
    val r01 = t * a.x * a.y - s * a.z
    val r02 = t * a.x * a.z + s * a.y
    val r10 = t * a.x * a.y + s * a.z
    val r11 = t * a.y * a.y + c
    val r12 = t * a.y * a.z - s * a.x
    val r20 = t * a.x * a.z - s * a.y
    val r21 = t * a.y * a.z + s * a.x
    val r22 = t * a.z * a.z + c
    val tx = pivot.x - (r00 * pivot.x + r01 * pivot.y + r02 * pivot.z)
    val ty = pivot.y - (r10 * pivot.x + r11 * pivot.y + r12 * pivot.z)
    val tz = pivot.z - (r20 * pivot.x + r21 * pivot.y + r22 * pivot.z)
    return floatArrayOf(
        r00, r10, r20, 0f,
        r01, r11, r21, 0f,
        r02, r12, r22, 0f,
        tx, ty, tz, 1f,
    )
}

internal fun scaleAroundPivotMat4(pivot: Vec3, sx: Float, sy: Float, sz: Float): FloatArray = floatArrayOf(
    sx, 0f, 0f, 0f,
    0f, sy, 0f, 0f,
    0f, 0f, sz, 0f,
    pivot.x * (1f - sx), pivot.y * (1f - sy), pivot.z * (1f - sz), 1f,
)

/** Where [matrix], which holds one column after the other, puts this point. */
internal fun Vec3.movedBy(matrix: FloatArray): Vec3 = Vec3(
    x = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12],
    y = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13],
    z = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14],
)
