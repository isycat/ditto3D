package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.PenPoint
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SPACING = 0.015f
private const val FRAME = 16_666_667L

class StrokeSamplingTest {
    private val pen = PaintPen(1f, isStylus = true, isEraser = false)

    private fun ray(x: Float) = RayQuery(x, 0f, 4f, 0f, 0f, -1f)

    private fun sample(x: Float, pen: PaintPen = this.pen) = PaintSample(ray(x), pen, radius = 0.06f, spacing = SPACING)

    private fun hit(x: Float, z: Float) = RayHit(0f, 0, 0, x, 0f, z, 0f, 0f, 1f)

    private fun trace(samples: List<PaintSample>, everyDab: Boolean = true, surface: (Float) -> Float?) =
        tracePaintPath(PaintPathEnd(ray(-0.5f), surface(-0.5f)?.let { Vec3(-0.5f, 0f, it) }), samples, everyDab) { at ->
            surface(at.ox)?.let { hit(at.ox, it) }
        }

    private fun PaintTrace.dabs() = runs.flatMap { it.points }

    @Test
    fun dabsAreAsFarApartHoweverThePullIsReported() {
        val quick = trace(listOf(sample(0.5f))) { 0f }.dabs()
        val slow = trace(List(100) { sample(-0.5f + (it + 1) / 100f) }) { 0f }.dabs()
        assertEquals(quick.size, slow.size)
        assertTrue(quick.zip(slow).all { (a, b) -> (a - b).length() < 1e-3f })
        assertTrue(slow.zipWithNext().all { (a, b) -> abs((b - a).length() - SPACING) < 1e-3f })
    }

    @Test
    fun noDabHangsBetweenTwoParts() {
        val dabs = trace(listOf(sample(0.5f))) { if (it < 0f) 1f else 0f }.dabs()
        assertTrue(dabs.all { it.z == 0f || it.z == 1f })
        assertTrue(dabs.any { it.x < -0.4f } && dabs.any { it.x > 0.4f })
    }

    @Test
    fun steepSurfaceIsStillOneStroke() {
        val runs = trace(listOf(sample(0.5f))) { it * 6f }.runs
        assertEquals(1, runs.size)
        assertTrue(runs.single().points.size > 180, "${runs.single().points.size} dabs")
    }

    @Test
    fun aFastStrokeOfATinyBrushHasNoGapsAndLiesOnTheSurface() {
        fun height(x: Float) = 0.1f * sin(40f * x)
        val radius = 0.001f
        val fast = listOf(PaintSample(ray(0.5f), pen, radius, spacing = radius * 0.08f))
        val dabs = trace(fast, surface = ::height).dabs()
        assertTrue(dabs.zipWithNext().all { (a, b) -> (b - a).length() < radius * 0.7f })
        assertTrue(dabs.all { abs(it.z - height(it.x)) < radius })
        assertTrue(dabs.last().x > 0.499f && dabs.size < 5000, "${dabs.size} dabs up to ${dabs.last()}")
    }

    @Test
    fun strokeStopsOffTheMeshAndLandsAgain() {
        val hole = trace(listOf(sample(0f), sample(0.5f))) { if (abs(it) < 0.2f) null else 0f }
        assertTrue(hole.dabs().none { abs(it.x) < 0.2f })
        assertTrue(hole.dabs().any { it.x in 0.2f..0.23f }, "No dab where the stroke lands")
        assertNull(trace(listOf(sample(0f))) { if (it > -0.2f) null else 0f }.end.hit)
    }

    @Test
    fun aDabThatLandsKnowsTheWayOfThePointer() {
        val jump = trace(listOf(sample(0.5f))) { if (it < 0f) 1f else 0f }.runs.single()
        val (index, way) = jump.landings.entries.single()
        assertEquals(listOf(1f, 0f), jump.points.subList(index - 1, index + 1).map { it.z })
        assertTrue(way.x > 0f && way.z == 0f, "Not through the air: $way")
        val landed = trace(listOf(sample(0f), sample(0.201f))) { if (it < 0.2f) null else 0f }.runs.single()
        assertEquals(1, landed.points.size)
        assertTrue(landed.landings.getValue(0).x > 0f, "${landed.landings}")
    }

    @Test
    fun eachPenPaintsItsOwnRun() {
        val firm = pen.copy(pressure = 0.5f)
        val runs = trace(listOf(sample(-0.2f), sample(0f), sample(0.3f, firm))) { 0f }.runs
        assertEquals(listOf(pen, firm), runs.map { it.pen })
        assertEquals(runs[0].points.last(), runs[1].from)
    }

    @Test
    fun toolThatActsOnceDoesSoWhereThePathEnds() {
        val points = trace(listOf(sample(0f), sample(0.5f)), everyDab = false) { 0f }.dabs()
        assertEquals(1, points.size)
        assertTrue(points.single().x > 0.45f)
    }

    @Test
    fun smoothingFeelsTheSameAtAnyRefreshRate() {
        fun after(frames: Int, nanos: Long): Float {
            val smoother = StrokeSmoother().apply { begin(PenPoint(0f, 0f), 0L) }
            return (1..frames).map { smoother.follow(listOf(PenPoint(100f, 0f)), 0.6f, it * nanos) }.last().last().x
        }
        assertEquals(after(6, FRAME), after(24, FRAME / 4), 0.5f)
    }

    @Test
    fun smoothedStrokeCatchesUpOnce() {
        val smoother = StrokeSmoother().apply { begin(PenPoint(0f, 0f), 0L) }
        smoother.follow(listOf(PenPoint(100f, 0f)), 0.6f, FRAME)
        assertEquals(100f, smoother.catchUp()?.x)
        assertNull(smoother.catchUp())
    }

    @Test
    fun dabsOnTheTextureAreEvenAndStayOnIt() {
        val path = Paint2dPath()
        val brush = Brush2d(radius = 0.1f, spacing = 0.02f)
        val dabs = listOf(0.1f, 0.45f, 1.4f).flatMap { path.lineTo(it, 0.5f, brush, 1, 1) }
        assertTrue(dabs.zipWithNext().all { (a, b) -> abs(b.first - a.first - 0.02f) < 1e-3f })
        assertTrue(dabs.all { it.first in 0f..1f } && dabs.last().first > 0.97f)
        path.end()
        assertEquals(listOf(0.3f to 0.2f), path.lineTo(0.3f, 0.2f, brush, 1, 1))
    }
}
