package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** Evenly spread numbers from 0 to 1 that are the same each time for the same seed (SplitMix64). */
internal class SteadyRandom(seed: Int) {
    private var state = seed * STEP + 1

    fun next(): Float {
        val firstShift = 30
        val secondShift = 27
        val lastShift = 31
        state += STEP
        var mixed = state
        mixed = (mixed xor (mixed ushr firstShift)) * 0xBF58476D1CE4E5B9uL.toLong()
        mixed = (mixed xor (mixed ushr secondShift)) * 0x94D049BB133111EBuL.toLong()
        mixed = mixed xor (mixed ushr lastShift)
        val bits = 24
        return (mixed ushr (Long.SIZE_BITS - bits)) / (1 shl bits).toFloat()
    }

    /** Spread like the errors of a measurement, mostly between -1 and 1. */
    fun nextNormal(): Float {
        // After Box and Muller.
        val spread = -2f
        return sqrt(spread * ln(1f - next())) * cos(2 * PI.toFloat() * next())
    }

    /** From -1 to 1. */
    fun nextToBothSides(): Float = next() * 2 - 1

    private companion object {
        val STEP = 0x9E3779B97F4A7C15uL.toLong()
    }
}

/** What a stroke was painted on: the model as seen through a camera, or the flat texture. Strokes give their places from 0 to 1. */
internal interface SppStrokeGround {
    val right: Vec3
    val up: Vec3

    /** Towards the artist. */
    val back: Vec3
    val isMirrored: Boolean
    val isTexture: Boolean

    fun hit(x: Float, y: Float): SurfaceHit?

    /** The direction from [place] to the eye. */
    fun towardsEye(place: Vec3): Vec3

    /** Where [place] is seen, from 0 to 1 across and up. Null if it can't be. */
    fun seenAt(place: Vec3): Pair<Float, Float>?

    /** How wide the ground is that can be seen at the depth of [place]. */
    fun viewWidthAt(place: Vec3): Float

    /** The full width of a stamp of [brush] at [hit], as lengths count on this ground. */
    fun widthOf(brush: SppBrush, hit: SurfaceHit): Float
}

internal class SppModelGround(private val surface: SppSurface, private val camera: StrokeCamera) : SppStrokeGround {
    override val right: Vec3 get() = camera.right
    override val up: Vec3 get() = camera.up
    override val back: Vec3 get() = camera.back
    override val isMirrored: Boolean get() = camera.isMirrored
    override val isTexture: Boolean get() = false

    override fun hit(x: Float, y: Float): SurfaceHit? = camera.hit(surface, x, y)

    override fun towardsEye(place: Vec3): Vec3 = camera.towardsEye(place)

    override fun seenAt(place: Vec3): Pair<Float, Float>? = camera.seenAt(place)

    override fun viewWidthAt(place: Vec3): Float = camera.heightAt(place)

    override fun widthOf(brush: SppBrush, hit: SurfaceHit): Float = brush.size * when (brush.sizeSpace) {
        SppSizeSpace.Model -> 1f
        SppSizeSpace.View -> camera.heightAt(hit.position)
        SppSizeSpace.Texture -> hit.textureScale
    }
}

/** [scale] is how long a side of the texture is on the model. */
internal class SppTextureGround(private val scale: Float) : SppStrokeGround {
    override val right: Vec3 get() = Vec3.UNIT_X
    override val up: Vec3 get() = Vec3.UNIT_Y
    override val back: Vec3 get() = Vec3.UNIT_Z
    override val isMirrored: Boolean get() = false
    override val isTexture: Boolean get() = true

    override fun hit(x: Float, y: Float) = SurfaceHit(Vec3(x, y, 0f), Vec3.UNIT_Z, u = x, v = y, textureScale = 1f)

    override fun towardsEye(place: Vec3): Vec3 = back

    override fun seenAt(place: Vec3): Pair<Float, Float> = place.x to place.y

    override fun viewWidthAt(place: Vec3): Float = 1f

    override fun widthOf(brush: SppBrush, hit: SurfaceHit): Float =
        if (brush.sizeSpace == SppSizeSpace.Model) brush.size / scale else brush.size
}

/** A place in the view, both from 0 to 1, and when the stroke was there. */
internal class ViewPoint(val x: Float, val y: Float, val time: Float) {
    fun towards(other: ViewPoint, part: Float) =
        ViewPoint(x + (other.x - x) * part, y + (other.y - y) * part, time + (other.time - time) * part)

    fun distanceTo(other: ViewPoint): Float = sqrt((other.x - x) * (other.x - x) + (other.y - y) * (other.y - y))
}

/** Where the brush of a [stroke] went, without the points that a damaged file has nowhere. */
internal fun pathOf(stroke: SppObject): List<ViewPoint> {
    val points = stroke.structures("points") ?: return emptyList()
    val count = points.size
    val xField = points.floatField("position", 0)
    val yField = points.floatField("position", 1)
    val timeField = points.floatField("time")
    val pointer = ArrayList<ViewPoint>(count)
    for (index in 0 until count) {
        val x = xField.get(index)
        val y = yField.get(index)
        if (x.isFinite() && y.isFinite()) {
            val rawTime = timeField.get(index)
            pointer.add(ViewPoint(x, y, if (rawTime.isFinite()) rawTime else 0f))
        }
    }
    val lag = stroke.float("lazyDistance")?.takeIf { it.isFinite() && it > 0f } ?: return pointer
    return draggedBehind(pointer, lag)
}

/** The path of a brush that hangs on the [pointer] by a string of the length [lag]. It never gets to where the pointer ends. */
private fun draggedBehind(pointer: List<ViewPoint>, lag: Float): List<ViewPoint> {
    val path = ArrayList<ViewPoint>()
    for (point in pointer) {
        val brush = path.lastOrNull()
        val distance = brush?.distanceTo(point) ?: 0f
        when {
            brush == null -> path += point
            distance > lag -> path += brush.towards(point, 1f - lag / distance).let { ViewPoint(it.x, it.y, point.time) }
            // The brush waits here, and leaves only after this moment.
            else -> path[path.lastIndex] = ViewPoint(brush.x, brush.y, point.time)
        }
    }
    return path
}

/**
 * Whether [path] is too short to tell a [brush] that follows it where to turn. The other program paints nothing then, not even a single
 * dab.
 */
internal fun SppStrokeGround.isTooShort(path: List<ViewPoint>, brush: SppBrush): Boolean {
    if (!brush.followsPath) return false
    val first = path.firstNotNullOfOrNull { hit(it.x, it.y) } ?: return false
    // As it was drawn on the screen. Along a slanted surface it is longer, but that doesn't count.
    var inView = 0.0
    for (i in 1 until path.size) inView += path[i - 1].distanceTo(path[i]).toDouble()
    val length = inView * viewWidthAt(first.position)
    return length < widthOf(brush, first) * brush.spacing * LEAST_PART_OF_STEP
}

/** How much of the way to a second stamp a stroke needs, if its brush follows it. */
private const val LEAST_PART_OF_STEP = 0.5f

/** How hard the pen was pressed at each moment of a stroke, from 0 to 1. Without any [keys] it is pressed fully. */
internal class SppPressure(keys: SppStructures?) {
    /** Each with its time first. */
    val moments: List<Pair<Float, Float>> = readMoments(keys)

    private fun readMoments(keys: SppStructures?): List<Pair<Float, Float>> {
        if (keys == null || keys.size == 0) return emptyList()
        val xField = keys.floatField("x")
        val vField = keys.floatField("value")
        val out = ArrayList<Pair<Float, Float>>(keys.size)
        for (i in 0 until keys.size) {
            val x = xField.get(i)
            val v = vField.get(i)
            if (x.isFinite() && v.isFinite()) out.add(x to v)
        }
        out.sortBy { it.first }
        return out
    }

    fun at(time: Float): Float {
        if (moments.isEmpty()) return 1f
        val found = moments.binarySearch { it.first.compareTo(time) }
        val next = if (found >= 0) found else -found - 1
        val (from, before) = moments[(next - 1).coerceAtLeast(0)]
        val (to, after) = moments[next.coerceAtMost(moments.lastIndex)]
        val part = if (to > from) ((time - from) / (to - from)).coerceIn(0f, 1f) else 1f
        return (before + (after - before) * part).coerceIn(0f, 1f)
    }
}

/** Finds the stamps of a stroke along its path. */
internal class SppStrokePath(private val ground: SppStrokeGround, private val brush: SppBrush, stroke: SppObject) {
    private val places = pathOf(stroke)
    private val random = SteadyRandom(stroke.int("randomSeed") ?: 0)
    private val pressure = SppPressure(stroke.structures("pressure"))
    private var stamps = 0

    /** The way left to the next stamp, on the model. */
    private var untilNext = 0f

    /** The way left until the next try after one that set no stamp, in the view. Null while the stroke is under way. */
    private var untilTry: Float? = 0f
    private var lastStep = 0f

    /** Where in the view the last stamp is. Null at the start, and after the stroke has left the model. */
    private var lastSeen: ViewPoint? = null

    /**
     * Where the way to the next stamp begins: at the last stamp, or behind the last corner of the path after it. That corner lies on the
     * plane of the stamp too, and not on the surface.
     */
    private var foot = Foot(Vec3.ZERO, Vec3.ZERO)

    /** A place on the model, with the normal of the plane that touches it there. */
    private class Foot(val place: Vec3, val normal: Vec3)

    fun walk(stamp: (SppStamp) -> Unit) {
        var prevDx = 0f
        var prevDy = 0f
        var hasLeg = false
        for (i in 1 until places.size) {
            val from = places[i - 1]
            val to = places[i]
            val dx = to.x - from.x
            val dy = to.y - from.y
            if (dx == 0f && dy == 0f) continue
            // Where the path turns back, the tries begin anew.
            if (untilTry != null && hasLeg && prevDx * dx + prevDy * dy < 0f) untilTry = RETRY
            Leg(from, to).walk(stamp)
            prevDx = dx
            prevDy = dy
            hasLeg = true
        }
        val end = places.lastOrNull() ?: return
        // A single dab, or a stamp right on the end that must not get lost to rounding.
        val isDue = if (untilTry == null) untilNext <= lastStep * END_TOLERANCE else !hasLeg
        if (isDue && stamps < MAX_STAMPS) {
            val way = if (hasLeg) ground.right * prevDx + ground.up * prevDy else Vec3.ZERO
            ground.hit(end.x, end.y)?.let { place(it, way, aheadAt(end, way), end.time, stamp) }
        }
    }

    private fun directionOf(from: ViewPoint, to: ViewPoint): Vec3 = ground.right * (to.x - from.x) + ground.up * (to.y - from.y)

    /**
     * Where the stroke is heading at [point], as the artist sees it: away from the last stamp. Recorded points stand so close together
     * that a single [leg] zigzags, so only the first stamp takes the direction of its own.
     */
    private fun aheadAt(point: ViewPoint, leg: Vec3): Vec3 =
        lastSeen?.takeIf { it.x != point.x || it.y != point.y }?.let { directionOf(it, point) } ?: leg

    /** The straight way in the view from one point of the path to the next. */
    private inner class Leg(private val from: ViewPoint, private val to: ViewPoint) {
        private val acrossView = to.x - from.x
        private val upView = to.y - from.y

        /** How far the leg goes, counted across or up the view, whichever is more. */
        private val inView = maxOf(abs(acrossView), abs(upView))
        private val invInView = 1f / inView
        private val invLenSq = 1f / (acrossView * acrossView + upView * upView)
        private val direction = directionOf(from, to)

        /** Where on the leg the stroke has got to, from 0 to 1. */
        private var part = 0f

        fun walk(stamp: (SppStamp) -> Unit) {
            while (stamps < MAX_STAMPS && (if (untilTry == null) step() else skip())) tryAt(stamp)
        }

        /** Goes on over the view to the next try. False if that is after this leg. */
        private fun skip(): Boolean {
            val left = checkNotNull(untilTry)
            val next = part + left * invInView
            if (next > 1f) {
                untilTry = left - (1f - part) * inView
                return false
            }
            part = next
            return true
        }

        /**
         * Goes on to the next stamp. The other program steps along the plane that touches the surface at the last one, and takes what is
         * seen behind the place where that ends. False if that is after this leg.
         */
        private fun step(): Boolean {
            val way = wayFrom(foot)
            val next = foot.place + way * untilNext
            val reached = partAt(next).coerceAtLeast(part)
            if (reached <= 1f) {
                part = reached
                return true
            }
            // Things further away look smaller, so the end of the leg isn't at the same part of the way on the plane as in the view.
            val before = (1f - part) * ground.viewWidthAt(foot.place)
            val after = (reached - 1f) * ground.viewWidthAt(next)
            val done = if (before + after > 0f) before / (before + after) else 1f
            foot = Foot(foot.place + way * (untilNext * done), foot.normal)
            untilNext *= 1f - done
            return false
        }

        /** The direction of the leg along the plane at [from]. */
        private fun wayFrom(from: Foot): Vec3 {
            val eye = ground.towardsEye(from.place)
            return (direction - eye * (direction.dot(from.normal) / maxOf(eye.dot(from.normal), LEAST_ALONG))).normalized()
        }

        /** Where on the leg [place] is seen. */
        private fun partAt(place: Vec3): Float {
            val (x, y) = ground.seenAt(place) ?: return part
            return ((x - from.x) * acrossView + (y - from.y) * upView) * invLenSq
        }

        private fun tryAt(stamp: (SppStamp) -> Unit) {
            val point = from.towards(to, part)
            val hit = ground.hit(point.x, point.y)
            val here = hit?.let { Foot(it.position, it.normal) }
            val way = here?.let(::wayFrom) ?: direction
            val step = hit?.let { place(it, way, aheadAt(point, direction), point.time, stamp) }
            lastSeen = point.takeIf { step != null }
            if (here == null || step == null) {
                untilTry = RETRY
            } else {
                foot = here
                untilTry = null
                untilNext = seenFrom(here.place, way, step)
                lastStep = untilNext
            }
        }

        /**
         * The other program measures a step in two halves, each by the scale of the view where it begins. So its steps are a little short
         * where the surface comes nearer.
         */
        private fun seenFrom(place: Vec3, direction: Vec3, step: Float): Float {
            val width = ground.viewWidthAt(place)
            if (width <= 0f) return step
            val change = (ground.viewWidthAt(place + direction * step) / width - 1f) / 2
            return step * (1f + change.coerceIn(-MOST_CHANGE, MOST_CHANGE))
        }
    }

    /**
     * Sets a stamp at [hit], from where the stroke goes along [way] on the surface and [ahead] in the view, and tells how far away the
     * next one is. Null if there is no pressure for one.
     */
    private fun place(hit: SurfaceHit, way: Vec3, ahead: Vec3, time: Float, stamp: (SppStamp) -> Unit): Float? {
        stamps++
        val pressed = pressure.at(time)
        val full = ground.widthOf(brush, hit)
        val sizeLeft = brush.leastSize + (1f - brush.leastSize) * pressed
        val flowLeft = brush.leastFlow + (1f - brush.leastFlow) * pressed
        if (minOf(sizeLeft, flowLeft) <= 0f) return null
        val width = full * sizeLeft * (1f - brush.sizeJitter * random.next())
        val strength = brush.flow * flowLeft * (1f - brush.flowJitter * random.next())
        val angle = brush.rotation + brush.rotationJitter * random.nextToBothSides()
        val upright = poseAt(hit, ahead)
        val center = hit.position + jitterFrom(upright, way) * full
        if (width > 0f && strength > 0f) {
            // Clockwise, as the artist sees it.
            val c = cos(angle)
            val s = sin(angle)
            val ur = upright.right
            val uu = upright.up
            val right = Vec3(ur.x * c - uu.x * s, ur.y * c - uu.y * s, ur.z * c - uu.z * s)
            val up = Vec3(uu.x * c + ur.x * s, uu.y * c + ur.y * s, uu.z * c + ur.z * s)
            stamp(stampAt(hit, center, SppStampPose(upright.normal, right, up), width * HALF, strength))
        }
        return maxOf(width * brush.spacing, full * brush.spacing * SHORTEST_STEP, SHORTEST_WAY)
    }

    private fun stampAt(hit: SurfaceHit, center: Vec3, pose: SppStampPose, radius: Float, strength: Float): SppStamp {
        if (ground.isTexture) return SppStamp(center, pose, radius, strength, SppLaying.Texture)
        if (brush.laying != SppLaying.Texture) {
            val laid = if (brush.laying == SppLaying.Camera) alongView(pose, ground.towardsEye(hit.position)) else pose
            return SppStamp(center, laid, radius, strength, brush.laying)
        }
        // From the model onto the texture, where the tip stands upright.
        val scale = hit.textureScale
        if (scale <= 0f) return SppStamp(Vec3.ZERO, pose, 0f, 0f, SppLaying.Texture)
        val invScale = 1f / scale
        val moved = center - hit.position
        val place = Vec3(hit.u + moved.dot(ground.right) * invScale, hit.v + moved.dot(ground.up) * invScale, 0f)
        val flat = SppStampPose(
            Vec3.UNIT_Z,
            Vec3(pose.right.dot(ground.right), pose.right.dot(ground.up), 0f).normalized(),
            Vec3(pose.up.dot(ground.right), pose.up.dot(ground.up), 0f).normalized(),
        )
        return SppStamp(place, flat, radius * invScale, strength, SppLaying.Texture)
    }

    /** The tip stays flat to the screen, but comes down on the surface in the direction [towardsEye]. */
    private fun alongView(pose: SppStampPose, towardsEye: Vec3): SppStampPose {
        val along = towardsEye.dot(pose.normal)
        if (along < LEAST_ALONG) return pose
        val deep = pose.normal * (1f / along)
        return SppStampPose(deep, pose.right - deep * towardsEye.dot(pose.right), pose.up - deep * towardsEye.dot(pose.up))
    }

    /** How the tip lies before it is turned by the brush's own angle: with its right along the view's, or with its top ahead on the path. */
    private fun poseAt(hit: SurfaceHit, ahead: Vec3): SppStampPose {
        val normal = if (brush.laying == SppLaying.Camera || brush.laying == SppLaying.Texture) ground.back else hit.normal
        // On the other side of a mirrored stroke the tip is mirrored too.
        val side = if (ground.isMirrored) -1f else 1f
        val top = if (brush.followsPath) flat(ahead, normal) else Vec3.ZERO
        if (top != Vec3.ZERO) return SppStampPose(normal, top.cross(normal) * side, top)
        val level = flat(ground.right, normal)
        val right = if (level == Vec3.ZERO) normal.cross(if (abs(normal.x) < HALF) Vec3.UNIT_X else Vec3.UNIT_Y).normalized() else level
        return SppStampPose(normal, right, normal.cross(right) * side)
    }

    /** How far a stamp is off the path, in parts of the brush's width. */
    private fun jitterFrom(pose: SppStampPose, way: Vec3): Vec3 {
        val distance = if (brush.jittersNearby) random.nextNormal() * NEARBY else random.nextToBothSides()
        val angle = random.next() * PI.toFloat()
        if (brush.positionJitter == 0f) return Vec3.ZERO
        val across = flat(way, pose.normal).cross(pose.normal)
        val direction = if (brush.jittersAlongPath || across == Vec3.ZERO) pose.right * cos(angle) + pose.up * sin(angle) else across
        return direction * (distance * brush.positionJitter)
    }

    /** The part of [direction] that lies on the surface. */
    private fun flat(direction: Vec3, normal: Vec3): Vec3 = (direction - normal * direction.dot(normal)).normalized()

    private companion object {
        const val MAX_STAMPS = 200_000
        const val HALF = 0.5f

        /** The least way between two stamps on the model. */
        const val SHORTEST_WAY = 1e-7f

        /** The least way between two stamps, as a part of the usual one, so that the smallest stamps don't hold up the stroke. */
        const val SHORTEST_STEP = 1e-3f

        /** Where there is no surface or no pressure for a stamp, the next try is this much of the view further. */
        const val RETRY = 0.05f

        /** The most by which the view may change a step. */
        const val MOST_CHANGE = 0.25f

        /** How much a surface seen from the side at least faces the artist. */
        const val LEAST_ALONG = 0.05f

        /** How much of a step may be missing before the last stamp. */
        const val END_TOLERANCE = 1e-3f

        /** How far the stamps spread that mostly stay near the path. */
        const val NEARBY = 0.68f
    }
}
