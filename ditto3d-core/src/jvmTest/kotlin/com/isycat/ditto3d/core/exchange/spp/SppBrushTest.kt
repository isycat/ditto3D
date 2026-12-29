package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.brushes.stockTip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The numbers that are expected here were measured on the other program, and stand in the description of the format. */
class SppBrushTest {
    private val pixels = 256

    private fun objectOf(value: Thing): SppObject = checkNotNull(SppObjectReader.read(ObjectWriter().file(value)).root)

    private fun brush(tip: SppTip, emitter: List<Pair<String, Value>>, vararg settings: Pair<String, Value>) = SppBrush(
        objectOf(
            thing(
                "DataBrush",
                "stampsEmitter" to one(thing("DataEmitterStroke", *emitter.toTypedArray())),
                *settings,
            ),
        ),
        tip,
    )

    /** A stroke on the flat texture along the middle, with [pressure] rising evenly from its first to its last number. */
    private fun stroke(vararg pressure: Float) = objectOf(
        thing(
            "DataStroke",
            "points" to structures(
                listOf(0.2f, 0.8f).mapIndexed { i, x ->
                    thing("DataStrokeKey", "position" to float(x, 0.5f), "time" to float(i.toFloat()))
                },
            ),
            "pressure" to structures(
                pressure.mapIndexed { i, value -> thing("DataTimelineKey", "x" to float(i.toFloat()), "value" to float(value)) },
            ),
        ),
    )

    private fun stampsOf(brush: SppBrush, stroke: SppObject): List<SppStamp> = buildList {
        SppStrokePath(SppTextureGround(scale = 2f), brush, stroke).walk { add(it) }
    }

    private fun averageOf(tip: SppTip): Float {
        fun place(at: Int) = (at * 2 + 1f) / pixels - 1f
        return (0 until pixels * pixels).sumOf { tip.strength(place(it % pixels), place(it / pixels), 0f).toDouble() }.toFloat() /
            (pixels * pixels)
    }

    @Test
    fun theRoundTipFallsOffAsMeasured() {
        val soft = SppTip.round(0f)
        val expected = mapOf(0.2f to 1f, 0.3f to 0.957f, 0.4f to 0.844f, 0.6f to 0.5f, 0.8f to 0.156f, 0.9f to 0.043f)
        for ((distance, value) in expected) assertEquals(value, soft.strength(distance, 0f, 0f), 1e-3f)
        assertEquals(1f, SppTip.round(0.5f).strength(0.6f, 0f, 0f), 2e-3f)
        assertEquals(1f, SppTip.round(1f).strength(0f, 0.985f, 0f))
        assertEquals(0f, SppTip.round(1f).strength(0f, 1.01f, 0f))
        // One version of the tip has a rim about 0.03 wide.
        val rim = SppTip.round(1f, SppTip.SOFT_RIM)
        assertEquals(1f, rim.strength(0.96f, 0f, 0f))
        assertTrue(rim.strength(0.98f, 0f, 0f) in 0.2f..0.6f)
        // Small ones are read from smaller pictures, which stay close to the shape while it is soft.
        for ((distance, value) in expected) assertEquals(value, soft.strength(distance, 0f, 0.1f), 6e-3f)
    }

    @Test
    fun aStrokeEndsWithAStampWhereItsLengthIsAWholeNumberOfSteps() {
        // The way is 0.6 long and a step 0.01 or 0.04, which rounding must not cut short.
        for ((spacing, count) in listOf(0.05f to 61, 0.2f to 16)) {
            val stamps = stampsOf(
                brush(SppTip.Square, listOf("spacing" to float(spacing)), "brushSize" to float(0.2f), "brushSizeSpace" to choice(2)),
                stroke(),
            )
            assertEquals(count, stamps.size)
            assertEquals(0.8f, stamps.last().center.x, 1e-4f)
        }
    }

    @Test
    fun theLeastWayOfABrushThatFollowsItCountsInTheView() {
        // Drawn on a slope, where the way on the surface is three times as long.
        val flat = SppTextureGround(scale = 1f)
        val slope = object : SppStrokeGround by flat {
            override fun hit(x: Float, y: Float) = SurfaceHit(Vec3(x, y, x * 2.828f), Vec3.UNIT_Z, x, y, textureScale = 1f)
        }
        val brush = brush(SppTip.Square, listOf("spacing" to float(0.5f), "followPath" to flag(true)), "brushSize" to float(0.2f))

        fun isLeftOut(length: Float) = slope.isTooShort(listOf(ViewPoint(0.3f, 0.5f, 0f), ViewPoint(0.3f + length, 0.5f, 1f)), brush)
        assertTrue(isLeftOut(0.048f))
        assertFalse(isLeftOut(0.052f))
    }

    @Test
    fun aLazyBrushHangsBehindThePointer() {
        val pointer = listOf(0f to 0f, 0.03f to 0f, 0.06f to 0f, 0.1f to 0f, 0.1f to 0.03f, 0.1f to 0.08f)
        fun pathWith(lag: Float) = pathOf(
            objectOf(
                thing(
                    "DataStroke",
                    "lazyDistance" to float(lag),
                    "points" to structures(
                        pointer.mapIndexed { i, (x, y) ->
                            thing("DataStrokeKey", "position" to float(x, y), "time" to float(i.toFloat()))
                        },
                    ),
                ),
            ),
        )
        val expected = listOf(0f to 0f, 0.02f to 0f, 0.06f to 0f, 0.068f to 0.006f, 0.08412f to 0.04329f)
        val path = pathWith(0.04f)
        assertEquals(expected.size, path.size)
        for ((place, point) in expected.zip(path)) {
            assertEquals(place.first, point.x, 1e-5f)
            assertEquals(place.second, point.y, 1e-5f)
        }
        // It waits for the second point, and goes on with the third.
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f), path.map { it.time })
        assertEquals(pointer, pathWith(0f).map { it.x to it.y })
        assertEquals(1, pathWith(1f).size)
    }

    @Test
    fun rotationTurnsClockwise() {
        val emitter = listOf("rotation" to float(PI.toFloat() / 2))
        val stamp = stampsOf(brush(SppTip.Square, emitter, "brushSizeSpace" to choice(2)), stroke()).first()
        assertEquals(1f, stamp.pose.up.x, 1e-5f)
        assertEquals(-1f, stamp.pose.right.y, 1e-5f)
    }

    @Test
    fun stampsOfAStrokeAddUpAsMeasured() = runBlocking {
        val brush = brush(
            SppTip.round(0f),
            listOf("spacing" to float(0.1f)),
            "brushSize" to float(0.2f),
            "flow" to float(0.3f),
            "brushSizeSpace" to choice(2),
        )
        val stamper = SppStamper(SppSurface(SppTriangles(ball())), 0, pixels, pixels)
        stamper.add(stampsOf(brush, stroke()), brush)
        var middle = 0f
        stamper.finish { pixel, amount -> if (pixel == pixels / 2 * pixels + pixels / 2) middle = amount }
        assertEquals(0.874f, middle, 2e-3f)
    }

    @Test
    fun theNextStampIsAsFarAwayAsThisOneIsLarge() {
        val emitter = listOf("spacing" to float(0.5f), "pressureSizeEnabled" to flag(true), "pressureSizeMinimum" to float(0.5f))
        val brush = brush(SppTip.Square, emitter, "brushSize" to float(0.2f), "brushSizeSpace" to choice(2))
        val stamps = stampsOf(brush, stroke(0f, 1f))
        assertEquals(0.05f, stamps[0].radius, 1e-5f)
        for ((one, next) in stamps.zipWithNext()) assertEquals(one.radius, next.center.x - one.center.x, 1e-4f)
        assertTrue(stamps.last().radius > 0.09f)
    }

    /** The stamps of a stroke from [from] to [to] on a square, seen straight on, as in the measured rows. */
    private fun rowOf(from: Float, to: Float, emitter: List<Pair<String, Value>>, size: Float, vararg pressure: Float): List<SppStamp> {
        val view = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0.285714f, 0f, -1.70199f, 1f)
        return rowOf(view, listOf(Vec3(from, 0f, 0f), Vec3(to, 0f, 0f)), emitter, size, *pressure)
    }

    private fun square(): SppScene {
        val corners = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)
        val mesh = SppSceneMesh(
            "Square",
            0,
            corners.flatMap { listOf(it.first, it.second, 0f) }.toFloatArray(),
            corners.flatMap { listOf(0f, 0f, 1f) }.toFloatArray(),
            corners.flatMap { listOf((it.first + 1) / 2, (it.second + 1) / 2) }.toFloatArray(),
            intArrayOf(0, 1, 2, 0, 2, 3),
        )
        return SppScene(listOf(mesh), listOf(SppSceneMaterial("Square", 0)), FloatArray(3), 1f)
    }

    private fun rowOf(
        view: FloatArray,
        way: List<Vec3>,
        emitter: List<Pair<String, Value>>,
        size: Float,
        vararg pressure: Float,
        model: SppScene = square(),
    ): List<SppStamp> {
        val zoom = 2.1445069f
        val projection = floatArrayOf(zoom, 0f, 0f, 0f, 0f, zoom, 0f, 0f, 0f, 0f, -1.0006285f, -1f, 0f, 0f, -0.02079114f, 0f)
        val ground = SppModelGround(SppSurface(SppTriangles(model)), checkNotNull(StrokeCamera.of(view, projection)))
        val seen = Matrix4(view) * Matrix4(projection)
        val stroke = objectOf(
            thing(
                "DataStroke",
                "points" to structures(
                    way.mapIndexed { i, place ->
                        val at = checkNotNull(seen.transform(place.x.toDouble(), place.y.toDouble(), place.z.toDouble()))
                        val inView = float((at[0].toFloat() + 1) / 2, (at[1].toFloat() + 1) / 2)
                        thing("DataStrokeKey", "position" to inView, "time" to float(i.toFloat()))
                    },
                ),
                "pressure" to structures(
                    pressure.mapIndexed { i, value -> thing("DataTimelineKey", "x" to float(i.toFloat()), "value" to float(value)) },
                ),
            ),
        )
        return buildList {
            val brush = brush(SppTip.Square, emitter, "brushSize" to float(size))
            SppStrokePath(ground, brush, stroke).walk { add(it) }
        }
    }

    private fun assertPlaces(expected: List<Float>, stamps: List<SppStamp>, from: Float) =
        expected.zip(stamps).forEach { (place, stamp) -> assertEquals(place, stamp.center.x - from, 2e-4f) }

    @Test
    fun stepsAreShortWhereTheSurfaceComesNearer() {
        val view = floatArrayOf(
            0.62160997f, 0f, 0.78332691f, 0f, 0f, 1f, 0f, 0f, -0.78332691f, 0f, 0.62160997f, 0f, 0.17760284f, 0f, -2.27619232f, 1f,
        )
        val from = Vec3(-0.6428571f, 0.3571429f, 0f)
        val stamps = rowOf(view, listOf(from, Vec3(0.0714286f, 0.3571429f, 0f)), listOf("spacing" to float(1.5f)), size = 0.03f)
        val measured = listOf(0f, 0.044818f, 0.089597f, 0.134289f, 0.178954f, 0.223696f, 0.268418f, 0.313071f, 0.357838f, 0.402496f) +
            listOf(0.447098f, 0.491823f, 0.53661f, 0.581385f, 0.626032f, 0.670717f)
        assertEquals(measured.size, stamps.size)
        // Even steps of 0.045 would be 0.0043 too far at the end.
        measured.zip(stamps).forEach { (place, stamp) -> assertEquals(place, stamp.center.x - from.x, 7e-4f) }
    }

    @Test
    fun stepsFollowThePlaneThatTouchesABall() {
        val front = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -4f, 1f)
        val behind = floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -4f, 1f)
        val ball = ball(rows = 96)

        fun distances(view: FloatArray, way: Pair<Vec3, Vec3>) =
            rowOf(view, way.toList(), listOf("spacing" to float(1.5f)), size = 0.08f, model = ball)
                .zipWithNext { one, next -> (next.center - one.center).length() }

        fun assertAlike(expected: List<Float>, found: List<Float>) {
            assertEquals(expected.size, found.size)
            expected.zip(found).forEach { (one, other) -> assertEquals(one, other, 2e-3f) }
        }
        assertAlike(
            listOf(0.1167f, 0.1182f, 0.1196f, 0.1215f, 0.1228f),
            distances(behind, Vec3(0.3f, 0.1f, -0.9487f) to Vec3(-0.3f, 0.1f, -0.9487f)),
        )
        val across = distances(front, Vec3(-0.8f, -0.3f, 0.5196f) to Vec3(0.8f, 0.3f, 0.5196f))
        assertAlike(listOf(0.1037f, 0.1083f, 0.1081f, 0.112f, 0.1128f, 0.1145f, 0.116f, 0.1173f), across.take(8))
        assertAlike(listOf(0.1415f, 0.1344f, 0.1311f, 0.1277f, 0.1257f, 0.1235f, 0.1223f), across.reversed().take(7))
        // The path ends beside the ball. Close to its outline, a step on the plane is a long way on the surface.
        val outwards = distances(front, Vec3(0f, 0.2f, 1f) to Vec3(1.5f, 0.2f, 1f))
        assertAlike(listOf(0.1205f, 0.1225f, 0.1243f, 0.1265f, 0.1288f, 0.1322f, 0.1368f), outwards.take(7))
        assertEquals(0.1477f, outwards[7], 3e-3f)
        // The other program sets one more, 0.2108 further and almost on the outline. Here that step ends just beside the ball.
        assertTrue(outwards.size in 8..9)
    }

    @Test
    fun aStepGoesRoundACornerOnThePlaneOfItsStamp() {
        val eye = Vec3(0f, 0f, 4f)
        val front = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -eye.z, 1f)

        fun centers(way: List<Vec3>) =
            rowOf(front, way, listOf("spacing" to float(1.5f)), size = 0.08f, model = ball(rows = 96)).map { it.center }

        // Points on a straight way make no difference.
        val from = Vec3(0f, 0.2f, 1f)
        val straight = centers(listOf(from, Vec3(0.75f, 0.2f, 1f)))
        val dense = centers(List(51) { Vec3(it * 0.015f, 0.2f, 1f) })
        assertEquals(straight.size, dense.size)
        for ((one, other) in straight.zip(dense)) assertEquals(0f, (one - other).length(), 1e-4f)

        val corner = Vec3(0.55f, 0.2f, 1f)
        val stamps = centers(listOf(Vec3(0.5f, 0.2f, 1f), corner, Vec3(0.55f, 0.8f, 1f)))
        val start = stamps[0]
        val normal = start.normalized()

        fun onPlane(seen: Vec3) = eye + (seen - eye) * ((start - eye).dot(normal) / (seen - eye).dot(normal))
        val bend = onPlane(corner)
        val step = 0.12f
        val nearer = (eye.z - start.z - (bend - start).normalized().z * step) / (eye.z - start.z)
        val way = (bend - start).length() + (onPlane(stamps[1]) - bend).length()
        assertEquals(step * (1 + (nearer - 1) / 2), way, 1e-3f)
    }

    /** The path leaves the ball at its side in small zigzags, as a recorded one does, and comes back on a straight way below. */
    @Test
    fun aTipThatFollowsItsPathLaysItsTopIntoTheSurface() {
        val eye = 4f
        val front = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -eye, 1f)
        val out = List(41) { Vec3(it * 0.03f, if (it % 2 == 0) 0.1f else 0.13f, 1f) }
        val back = listOf(Vec3(1.2f, -0.3f, 1f), Vec3(0f, -0.1f, 1f))

        fun stamps(vararg emitter: Pair<String, Value>) =
            rowOf(front, out + back, listOf("spacing" to float(1f), *emitter), size = 0.08f, model = ball(rows = 96))

        fun onScreen(place: Vec3) = Vec3(place.x / (eye - place.z), place.y / (eye - place.z), 0f)

        fun assertPose(top: Vec3, stamp: SppStamp) {
            val pose = stamp.pose
            val up = (top - pose.normal * top.dot(pose.normal)).normalized()
            assertEquals(0f, (up - pose.up).length(), 1e-2f, "$up instead of ${pose.up} at ${stamp.center}")
            assertEquals(0f, (up.cross(pose.normal) - pose.right).length(), 1e-2f)
        }
        val following = stamps("followPath" to flag(true))
        val again = following.indexOfFirst { it.center.y < 0f }
        assertTrue(again in 8..<following.size - 5)
        // The first stamp has only its piece of the path to go by, and so has the first one after the gap beside the ball.
        assertPose(out[1] - out[0], following.first())
        assertPose(back[1] - back[0], following[again])
        for ((at, pair) in following.zipWithNext().withIndex()) {
            val direction = (onScreen(pair.second.center) - onScreen(pair.first.center)).normalized()
            if (at + 1 != again) assertPose(direction, pair.second)
        }
        // Close to the outline, a way straight out goes down into the depth.
        val outwards = listOf(Vec3(0f, 0f, 1f), Vec3(1.5f, 0f, 1f))
        val last = rowOf(
            front,
            outwards,
            listOf("spacing" to float(1f), "followPath" to flag(true)),
            size = 0.08f,
            model = ball(rows = 96),
        ).last()
        assertTrue(last.pose.up.z < -0.8f)

        val turned = stamps()
        assertEquals(following.map { it.center }, turned.map { it.center })
        for (stamp in turned) {
            val right = (Vec3.UNIT_X - stamp.pose.normal * stamp.pose.normal.x).normalized()
            assertEquals(0f, (right - stamp.pose.right).length(), 1e-3f)
        }
    }

    @Test
    fun stampsStandWhereTheyWereMeasured() {
        val start = -0.9285714f
        val end = start + 0.6f

        fun spaced(vararg settings: Pair<String, Value>) = listOf("spacing" to float(1.1f)) + settings
        val even = rowOf(start, 0.3571429f, listOf("spacing" to float(1.25f)), size = 0.05f)
        assertEquals(21, even.size)
        assertPlaces(List(21) { it * 0.0625f }, even, start)
        // Without any pressure there is no stamp, and the next try is a part of the view further.
        val flow = rowOf(start, end, spaced("pressureFlowEnabled" to flag(true), "pressureFlowMinimum" to float(0f)), 0.05f, 0f, 1f)
        assertPlaces(listOf(0.07936f, 0.13434f, 0.18932f, 0.24431f), flow, start)
        listOf(0.132f, 0.224f, 0.316f, 0.407f).zip(flow).forEach { (peak, stamp) -> assertEquals(peak, stamp.strength, 1e-3f) }
        val size = rowOf(start, end, spaced("pressureSizeEnabled" to flag(true), "pressureSizeMinimum" to float(0f)), 0.05f, 0f, 1f)
        assertPlaces(listOf(0.11271f, 0.12303f, 0.13431f, 0.14662f, 0.16005f, 0.17472f, 0.19073f, 0.2082f), size.drop(4), start)
        // A stroke that begins beside the model tries again in the same way.
        val outside = rowOf(-1.15f, 0f, listOf("spacing" to float(1f)), size = 0.05f)
        assertEquals(-1.15f + 0.05f * 2 * 1.5873f, outside.first().center.x, 1e-3f)
    }

    @Test
    fun triesBeginAnewWhereThePathTurnsBack() {
        // The square ends at -1, beside the corner of the path.
        val path = listOf(Vec3(-0.857143f, 0.214286f, 0f), Vec3(-1.142857f, 0.178571f, 0f), Vec3(-0.857143f, 0.142857f, 0f))
        val view = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0.285714f, 0f, -1.70199f, 1f)
        val stamps = rowOf(view, path, listOf("spacing" to float(1.5f)), size = 0.03f)
        val expected = listOf(-0.857129f, -0.901778f, -0.946413f, -0.991f, -0.9839f, -0.93926f, -0.894631f)
        assertEquals(expected.size, stamps.size)
        expected.zip(stamps).forEach { (place, stamp) -> assertEquals(place, stamp.center.x, 5e-4f) }
        assertEquals(0.158692f, stamps[4].center.y, 5e-4f)
    }

    @Test
    fun jitterStaysWithinItsLimits() {
        val emitter = listOf("spacing" to float(0.05f), "positionJitter" to float(0.5f), "rotationJitter" to float(0.3f))
        val settings = arrayOf(
            "brushSize" to float(0.02f),
            "brushSizeSpace" to choice(2),
            "flowJitter" to float(1f),
            "brushSizeJitter" to float(0.5f),
        )
        val brush = brush(SppTip.Square, emitter, *settings)
        val stamps = stampsOf(brush, stroke())
        assertEquals(0.5f, stamps.map { it.strength }.average().toFloat(), 0.05f)
        assertTrue(stamps.all { it.radius in 0.005f..0.01f && abs(it.center.y - 0.5f) <= 0.01f && it.pose.up.y >= cos(0.3f) - 1e-4f })
        assertTrue(stamps.any { abs(it.center.y - 0.5f) > 0.008f })
        assertEquals(stamps.map { it.center }, stampsOf(brush, stroke()).map { it.center })
    }

    @Test
    fun surfacesThatFaceAwayAreCulledAsMeasured() {
        fun share(culling: Float, degrees: Int): Float {
            val brush = brush(SppTip.Square, emptyList(), "cullingEnabled" to flag(true), "cullingAngle" to float(culling))
            return brush.shareAt(cos(degrees * PI.toFloat() / 180))
        }
        val quarter = mapOf(20 to 0.996f, 30 to 0.912f, 40 to 0.676f, 60 to 0.022f)
        val half = mapOf(80 to 0.937f, 92 to 0.398f, 100 to 0.06f)
        for ((degrees, value) in quarter) assertEquals(value, share(0.25f, degrees), 5e-3f)
        for ((degrees, value) in half) assertEquals(value, share(0.5f, degrees), 5e-3f)
        assertEquals(1f, brush(SppTip.Square, emptyList()).shareAt(-1f))
        val straight = SppStampPose(Vec3.UNIT_Z, Vec3.UNIT_X, Vec3.UNIT_Y)
        assertEquals(0.6f, straight.facing(Vec3(0.8f, 0f, 0.6f)), 1e-6f)
        // A camera stamp counts the angle on its slanted tip, here with the eye at 45 degrees to the side.
        val slanted = SppStampPose(Vec3(0f, 0f, sqrt(2f)), Vec3(1f, 0f, -1f), Vec3.UNIT_Y)
        assertEquals(sqrt(2f / 3), slanted.facing(Vec3.UNIT_Z), 1e-6f)
    }

    /** How strong a square stamp on the front of the ball is at some angles to the side. */
    private suspend fun onBall(laying: SppLaying, radius: Float, degrees: List<Float>): List<Float> {
        val stamper = SppStamper(SppSurface(SppTriangles(ball())), 0, pixels, pixels)
        val pose = SppStampPose(Vec3.UNIT_Z, Vec3.UNIT_X, Vec3.UNIT_Y)
        stamper.add(listOf(SppStamp(Vec3.UNIT_Z, pose, radius, strength = 1f, laying)), brush(SppTip.Square, emptyList()))
        val row = FloatArray(pixels)
        stamper.finish { pixel, amount -> if (pixel / pixels == pixels / 2) row[pixel % pixels] = amount }
        return degrees.map { row[((it / 360 + 0.5f) * pixels).toInt()] }
    }

    @Test
    fun flatStampsFadeWithDepthAndWrappedOnesKeepTheirLength() = runBlocking {
        // As far as the surface lies behind the tip, in half widths of the tip, so much is lost.
        val (near, far) = onBall(SppLaying.Tangent, 0.8f, listOf(20f, 40f))
        assertEquals(1.0093f - (1 - cos(20 * PI.toFloat() / 180)) / 0.8f, near, 0.02f)
        assertEquals(1.0093f - (1 - cos(40 * PI.toFloat() / 180)) / 0.8f, far, 0.02f)
        assertEquals(1f, onBall(SppLaying.Camera, 0.8f, listOf(1f)).single())
        // The edge was seen at 73.3 degrees, and 1.3 along the surface are 74.5.
        assertEquals(listOf(1f, 0f), onBall(SppLaying.Wrapped, 1.3f, listOf(71f, 77f)))
        assertEquals(1f, onBall(SppLaying.Wrapped, 0.8f, listOf(40f)).single())
    }

    @Test
    fun severalCoresPaintTheSameAsOne() = runBlocking(Dispatchers.Default) {
        val colors = RawPicture(8, 8, 3, Samples.Bits8, ByteArray(8 * 8 * 3) { it.toByte() }, bottomFirst = false)
        val strokes = listOf(SppTip.round(0.3f) to null, ownTip() to colors)
        val surface = SppSurface(SppTriangles(ball()))
        for (laying in SppLaying.entries) {
            for ((tip, picture) in strokes) {
                val stamps = List(12) { i ->
                    val normal = Vec3(sin(i * 0.1f), 0.2f, cos(i * 0.1f)).normalized()
                    val right = Vec3(normal.z, 0f, -normal.x).normalized()
                    val middle = if (laying == SppLaying.Texture) Vec3(i / 12f, 0.5f, 0f) else normal
                    SppStamp(middle, SppStampPose(normal, right, normal.cross(right)), 0.3f, 0.4f, laying)
                }
                val (one, several) = listOf(1, 5).map { cores ->
                    val stamper = SppStamper(surface, 0, pixels, pixels, cores)
                    stamper.add(stamps, brush(tip, emptyList()), picture?.let { SppSampler(it, SppReading.Vector, 3) })
                    val painted = HashMap<Int, List<Float>>()
                    stamper.finish { pixel, amount ->
                        painted[pixel] =
                            List(if (picture == null) 0 else 3) { stamper.color(pixel, it) } + amount
                    }
                    painted
                }
                assertTrue(one.size > 1000)
                assertEquals(one, several)
            }
        }
    }

    @Test
    fun aRayMeetsTheNearSideOfTheModel() {
        val surface = SppSurface(SppTriangles(ball()))
        val straight = listOf(Vec3.UNIT_X, Vec3.UNIT_Y, Vec3.UNIT_Z).flatMap { listOf(it, it * -1f) }
        val slanted = List(100) { Vec3(sin(it * 1.7f), cos(it * 2.3f), sin(it * 0.9f + 1f)).normalized() }
        for (direction in straight + slanted) {
            val hit = checkNotNull(surface.cast(direction * -3f, direction))
            assertTrue((hit.position + direction).length() < 0.01f, "$direction")
            assertTrue(hit.normal.dot(direction) < -0.99f, "$direction")
            val beside = direction.cross(if (abs(direction.x) < 0.5f) Vec3.UNIT_X else Vec3.UNIT_Y).normalized() * 1.1f
            assertEquals(null, surface.cast(direction * -3f + beside, direction))
            assertEquals(null, surface.cast(direction * 3f, direction))
        }
    }

    @Test
    fun cameraStampsComeDownAlongTheView() = runBlocking {
        // The eye is far to the side, so that a place behind the middle counts as further to that side.
        val eye = Vec3(1f, 0f, 1f).normalized()
        val stamper = SppStamper(SppSurface(SppTriangles(ball())), 0, pixels, pixels)
        val pose = SppStampPose(Vec3(0f, 0f, 1f / eye.z), Vec3(1f, 0f, -eye.x / eye.z), Vec3.UNIT_Y)
        stamper.add(listOf(SppStamp(Vec3.UNIT_Z, pose, 0.5f, strength = 1f, SppLaying.Camera)), brush(SppTip.Square, emptyList()))
        val row = FloatArray(pixels)
        stamper.finish { pixel, amount -> if (pixel / pixels == pixels / 2) row[pixel % pixels] = amount }

        fun at(degrees: Float) = row[((degrees / 360 + 0.5f) * pixels).toInt()]
        // At 24 degrees to the right it is 0.41 to the side and 0.09 deep, and to the left it reaches further.
        assertEquals(0f, at(28f))
        assertTrue(at(-28f) > 0.5f)
    }

    private fun ownTip() = SppTip.Picture(256, 256, checkNotNull(stockTip("alpha_dirt_03", mapOf("hardness" to 0.5f), 256)), isOwn = true)

    /** The tip of a brush that a graph with some [settings] draws. */
    private fun stockTipOf(graph: String, vararg settings: Pair<String, Float>): SppTip? {
        val source = thing(
            "DataSourceProcedural",
            "procedural" to one(
                thing(
                    "DataProcedural",
                    "urlToSbsRes" to text("resource://shelf/$graph/$graph?version="),
                    "tweaks" to many(
                        settings.map { (name, value) -> thing("DataTweakFloat", "identifier" to text(name), "value" to float(value)) },
                    ),
                ),
            ),
        )
        return SppSources.stockTipOf(objectOf(source))
    }

    @Test
    fun tipsThatGraphsDrawAreDittosOwn() {
        assertEquals(0.45f, averageOf(checkNotNull(stockTipOf("alpha_dirt_03"))), 0.03f)
        assertEquals(0f, averageOf(checkNotNull(stockTipOf("alpha_dirt_03", "hardness" to 0f))))
        assertEquals(0.064f, averageOf(checkNotNull(stockTipOf("alpha_scratches_01"))), 0.008f)
        // Thin lines cover less, and no setting of a damaged file gets in the way.
        assertTrue(averageOf(checkNotNull(stockTipOf("alpha_scratches_01", "size_x" to 0.05f))) < 0.04f)
        assertTrue(averageOf(checkNotNull(stockTipOf("alpha_scratches_01", "size_x" to -5f, "number" to 1e30f))) in 0f..1f)
        assertNull(stockTipOf("unknown"))
    }

    @Test
    fun smallStampsOfAPictureShowItsAverage() {
        val stripes = SppTip.Picture(64, 64, FloatArray(64 * 64) { if (it % 2 == 0) 1f else 0f })
        assertEquals(0.5f, stripes.strength(0.1f, 0.1f, 0.25f), 1e-3f)
        assertEquals(1f, stripes.strength(1 / 64f, 0f, 0f), 1e-3f)
        val drawn = ownTip()
        val middles = List(40) { (it * 2 + 1f) / 40 - 1f }
        val small = middles.sumOf { x -> middles.sumOf { y -> drawn.strength(x, y, 1 / 20f).toDouble() } } / (40 * 40)
        assertEquals(averageOf(drawn), small.toFloat(), 0.01f)
    }

    @Test
    fun roundTipsAreTheSameReadAlongALineOrAllAround() {
        for ((hardness, size) in listOf(0f to 0.049f, 0.5f to 0.024f, 1f to 0.1f)) {
            val texel = SppTexel.upright(size)
            val round = SppTip.round(hardness) as SppTip.Round
            val picture = round.picture.shownOn(texel)
            val shown = round.shownOn(texel)
            for (place in -60..60) {
                val x = place / 50f
                // The disc itself lies a hundredth of a pixel further to the right and down.
                val expected = picture.strength(x - 0.0085f * size, 0.3f + 0.01f * hardness * size)
                assertEquals(expected, shown.strength(x, 0.3f), 1e-3f)
            }
        }
    }

    @Test
    fun picturesAreReadInEightPlacesAroundThePixel() {
        // The brightness of each pixel tells its place, so that the average of the places comes out.
        val slope = RawPicture(64, 64, 1, Samples.Bits8, ByteArray(64 * 64) { (it % 64 + 3 * (it / 64)).toByte() }, bottomFirst = false)
        val sampler = SppSampler(slope, SppReading.Vector, 1)
        fun brightness(texel: SppTexel): Float {
            sampler.sampleStamp(0f, 0f, texel)
            return sampler.color[0] * 255
        }
        val middle = 31.5f * 4
        assertEquals(middle, brightness(SppTexel.upright(1.01f / 32)), 1e-3f)
        // Without the lower right corner, the average lies a 48th of a pixel to the upper left.
        assertEquals(middle - 4 * 6 / 48f, brightness(SppTexel.upright(6 / 32f)), 1e-3f)
        assertEquals(middle + 2 * 6 / 48f, brightness(SppTexel(acrossX = 0f, acrossY = 6 / 32f, downX = 6 / 32f, downY = 0f)), 1e-3f)
        assertEquals(1f, sampler.alpha, 1e-5f)
    }

    private fun canvas(width: Int, vararg values: Float) = SppCanvas(width, values.size / width, 1).also { canvas ->
        values.copyInto(canvas.values)
        canvas.coverage.fill(1f)
    }

    private fun filter(name: String, vararg settings: Pair<String, Float>): SppFilter = checkNotNull(
        SppFilter.of(
            objectOf(
                thing(
                    "DataActionFilterProcedural",
                    "procedural" to one(
                        thing(
                            "DataProcedural",
                            "urlToSbsRes" to text("resource://shelf/$name/$name?version=${"0".repeat(40)}.sbsar"),
                            "tweaks" to
                                many(settings.map { thing("DataTweakFloat", "identifier" to text(it.first), "value" to float(it.second)) }),
                        ),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun levelsBendAndStretchAsMeasured() {
        val from = listOf("inputMinimum" to 0.3f, "inputMaximum" to 0.6f, "gamma" to 2f, "outputMinimum" to 0.2f, "outputMaximum" to 0.7f)
        val levels = objectOf(thing("DataLevels", *from.map { it.first to float(it.second, it.second, it.second) }.toTypedArray()))
        val canvas = canvas(3, 0.2f, 0.5f, 0.7f)
        canvas.adjust(SppLevels(levels))
        listOf(0.144f, 0.422f, 1f).zip(canvas.values.toList()).forEach { (expected, value) -> assertEquals(expected, value, 1e-3f) }
        // Red, green and blue each have their own numbers.
        val green = SppLevels(objectOf(thing("DataLevels", "outputMaximum" to float(1f, 0.5f, 1f))))
        assertEquals(listOf(0.8f, 0.4f, 0.8f), List(3) { green.of(0.8f, it) })
    }

    @Test
    fun filtersChangeSinglePixels() = runBlocking {
        val steep = canvas(3, 0.4f, 0.5f, 0.9f).also {
            it.apply(filter("contrast_luminosity", "Contrast" to 0.5f), isColor = false, opacity = 1f)
        }
        listOf(0.3f, 0.5f, 1f).zip(steep.values.toList()).forEach { (expected, value) -> assertEquals(expected, value, 1e-5f) }
        val red = SppCanvas(1, 1, 3).also {
            it.values[0] = 1f
            it.coverage[0] = 1f
        }
        // A third of the circle leads from red to green.
        red.apply(filter("hsl_perceptive", "hue" to 0.5f + 1 / 6f), isColor = true, opacity = 1f)
        listOf(0f, 1f, 0f).zip(red.values.toList()).forEach { (expected, value) -> assertEquals(expected, value, 1e-4f) }
    }

    @Test
    fun blursSpreadAPixelAsFarAsMeasured() = runBlocking {
        suspend fun spreadOf(intensity: Float): Float {
            val size = 256
            val canvas = SppCanvas(size, size, 1).also { it.coverage.fill(1f) }
            canvas.values[size * size / 2 + size / 2] = 1f
            canvas.apply(filter("blur", "Intensity" to intensity), isColor = false, opacity = 1f)
            assertEquals(1f, canvas.values.sum(), 1e-3f)
            return sqrt(
                canvas.values.indices.sumOf {
                    canvas.values[it].toDouble() * (it % size - size / 2) * (it % size - size / 2)
                },
            ).toFloat()
        }
        assertEquals(1.8f, spreadOf(3f), 0.02f)
        assertEquals(12f, spreadOf(20f), 0.1f)
        val size = 256
        val line = SppCanvas(size, size, 1).also { it.coverage.fill(1f) }
        line.values[size * 100 + 100] = 1f
        line.apply(filter("blur_directional", "Intensity" to 2f), isColor = false, opacity = 1f)
        val expected = listOf(0f, 0.125f, 0.25f, 0.25f, 0.25f, 0.125f, 0f)
        assertEquals(expected, (97..103).map { line.values[size * 100 + it] })
    }

    @Test
    fun projectionsLayPicturesOnAllSides() {
        // Red tells the place from left to right, and green the one from bottom to top.
        val side = 64
        val bytes = ByteArray(side * side * 3) { at ->
            val pixel = at / 3
            when (at % 3) {
                0 -> (pixel % side * 4 + 2).toByte()
                1 -> ((side - 1 - pixel / side) * 4 + 2).toByte()
                else -> 0
            }
        }
        val picture = RawPicture(side, side, 3, Samples.Bits8, bytes, bottomFirst = false)

        fun at(kind: Int, place: Vec3, normal: Vec3): Pair<Float, Float> {
            val fill = objectOf(thing("DataActionFill", "projection" to choice(kind), "dddSize" to float(1f, 1f, 1f)))
            val projection = checkNotNull(SppProjection.of(fill, SppSampler(picture, SppReading.Vector, 3), 3))
            projection.sample(place, normal, 0f)
            return projection.color[0] to projection.color[1]
        }

        fun check(u: Float, v: Float, found: Pair<Float, Float>) {
            assertEquals(u, found.first, 0.01f)
            assertEquals(v, found.second, 0.01f)
        }
        check(0.6f, 0.7f, at(2, Vec3(0.2f, 0.4f, 1f), Vec3.UNIT_Z))
        check(0.4f, 0.7f, at(2, Vec3(0.2f, 0.4f, -1f), Vec3.UNIT_Z * -1f))
        check(0.4f, 0.7f, at(2, Vec3(1f, 0.4f, 0.2f), Vec3.UNIT_X))
        check(0.6f, 0.4f, at(2, Vec3(0.2f, 1f, 0.2f), Vec3.UNIT_Y))
        check(0.6f, 0.7f, at(1, Vec3(0.2f, 0.4f, -1f), Vec3.UNIT_X))
        check(0.5f, 0.7f, at(4, Vec3(1f, 0.4f, 0f), Vec3.UNIT_X))
        check(0.25f, 0.75f, at(3, Vec3(0f, 1f, 1f), Vec3.UNIT_Z))
    }
}
