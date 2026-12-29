package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The smallest radius of any brush, a hundredth of a millimetre. What it touches is at least a texel or an edge of the mesh wide. */
internal const val MIN_BRUSH_RADIUS = 0.00001f
internal const val MAX_PAINT_RADIUS = 2.5f
internal const val DEFAULT_MAX_SCULPT_RADIUS = 3.0f
internal const val SCULPT_RADIUS_DIAMETER_SCALE = 2.0f
internal const val MIN_BRUSH_STRENGTH = 0.05f

private const val DYNAMICS_EPS = 1e-4f
private const val MIN_RADIUS_SCALE = 0.15f
private const val MIN_STRENGTH_SCALE = 0.15f
private const val TANGENT_NORMAL_EPS = 1e-5f
private const val TANGENT_REF_Y_THRESHOLD = 0.99f
private const val TWO_PI_F = (2.0 * PI).toFloat()

private const val HASH_SEED_X = -1640531527
private const val HASH_SEED_Y = -1028477387
private const val HASH_SEED_Z = 668265263
private const val HASH_SEED_INDEX = 374761393
private const val HASH_SALT_STRENGTH = 0x27D4EB2D
private const val HASH_SALT_ANGLE = 0x165667B1
private const val HASH_SALT_DIST = 0x9E3779B9.toInt()
private const val HASH_MIX_SHIFT_A = 16
private const val HASH_MIX_SHIFT_B = 13
private const val HASH_MIX_MUL_A = -2048144789
private const val HASH_MIX_MUL_B = -1028477379
private const val HASH_UNIT_SHIFT = 8
private const val HASH_UNIT_SCALE = 1f / 16777215f
private const val LONG_HIGH_SHIFT = 32

internal data class SculptDabInput(val pos: Vec3, val normal: Vec3, val radius: Float, val strength: Float, val dabIndex: Long = 0L)

internal data class SculptDabDynamics(val pos: Vec3, val radius: Float, val strength: Float)

internal fun maxSculptRadiusForBounds(bounds: BoundingBox?): Float {
    val diameter = bounds?.size?.length() ?: 0f
    return if (diameter.isFinite() && diameter > 0f) {
        maxOf(DEFAULT_MAX_SCULPT_RADIUS, diameter * SCULPT_RADIUS_DIAMETER_SCALE)
    } else {
        DEFAULT_MAX_SCULPT_RADIUS
    }
}

internal fun maxSculptRadiusFor(doc: Ditto3dDocument): Float = maxSculptRadiusForBounds(doc.state.activeObject()?.bounds)

internal fun applySculptBrushDynamics(input: SculptDabInput, prefs: BrushPreferencesState): SculptDabDynamics {
    val sizeJit = prefs.sizeJitter.coerceIn(0f, 1f)
    val strengthJit = prefs.strengthJitter.coerceIn(0f, 1f)
    val scatter = prefs.scatter.coerceIn(0f, 1f)
    if (sizeJit <= DYNAMICS_EPS && strengthJit <= DYNAMICS_EPS && scatter <= DYNAMICS_EPS) {
        return SculptDabDynamics(pos = input.pos, radius = input.radius, strength = input.strength)
    }

    val baseHash = mixSculptDabSeed(input.pos, input.dabIndex)
    val radiusScale = if (sizeJit > DYNAMICS_EPS) {
        val uRadius = hashToUnitFloat(baseHash)
        (1f - sizeJit * uRadius).coerceAtLeast(MIN_RADIUS_SCALE)
    } else {
        1f
    }
    val strengthScale = if (strengthJit > DYNAMICS_EPS) {
        val uStrength = hashToUnitFloat(baseHash xor HASH_SALT_STRENGTH)
        (1f - strengthJit * uStrength).coerceAtLeast(MIN_STRENGTH_SCALE)
    } else {
        1f
    }

    val scatteredPos = if (scatter > DYNAMICS_EPS) {
        val uAngle = hashToUnitFloat(baseHash xor HASH_SALT_ANGLE)
        val uDist = hashToUnitFloat(baseHash xor HASH_SALT_DIST)
        val theta = uAngle * TWO_PI_F
        val offsetDist = sqrt(uDist) * input.radius * scatter
        val (tangentU, tangentV) = tangentBasisForNormal(input.normal)
        input.pos + tangentU * (cos(theta) * offsetDist) + tangentV * (sin(theta) * offsetDist)
    } else {
        input.pos
    }

    val nextRadius = (input.radius * radiusScale).coerceAtLeast(MIN_BRUSH_RADIUS)
    val nextStrength = (input.strength * strengthScale).coerceIn(MIN_BRUSH_STRENGTH, 1f)
    return SculptDabDynamics(pos = scatteredPos, radius = nextRadius, strength = nextStrength)
}

private fun tangentBasisForNormal(normal: Vec3): Pair<Vec3, Vec3> {
    val n = normal.normalized().takeIf { it.length() > TANGENT_NORMAL_EPS } ?: Vec3.UNIT_Y
    val ref = if (abs(n.y) < TANGENT_REF_Y_THRESHOLD) Vec3.UNIT_Y else Vec3.UNIT_X
    val tangentU = n.cross(ref).normalized()
    val tangentV = n.cross(tangentU).normalized()
    return tangentU to tangentV
}

private fun mixSculptDabSeed(pos: Vec3, dabIndex: Long): Int {
    val idxMix = (dabIndex xor (dabIndex ushr LONG_HIGH_SHIFT)).toInt()
    var h = pos.x.toRawBits() * HASH_SEED_X
    h = h xor (pos.y.toRawBits() * HASH_SEED_Y)
    h = h xor (pos.z.toRawBits() * HASH_SEED_Z)
    h = h xor (idxMix * HASH_SEED_INDEX)
    return avalanche32(h)
}

private fun avalanche32(seed: Int): Int {
    var x = seed
    x = (x xor (x ushr HASH_MIX_SHIFT_A)) * HASH_MIX_MUL_A
    x = (x xor (x ushr HASH_MIX_SHIFT_B)) * HASH_MIX_MUL_B
    return x xor (x ushr HASH_MIX_SHIFT_A)
}

private fun hashToUnitFloat(hash: Int): Float = (avalanche32(hash) ushr HASH_UNIT_SHIFT).toFloat() * HASH_UNIT_SCALE
