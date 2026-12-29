package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.archivePaint
import com.isycat.ditto3d.kernel.restorePaint
import com.isycat.ditto3d.kernel.samplePbrAtWorld
import com.isycat.ditto3d.viewport.PenPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The comparison scenes of docs/artist-comparison.md that need no artist or tablet: what a stroke leaves on the mesh. */
class ArtistScenesTest {
    private val sphere: suspend (Ditto3dDocument) -> Long = { it.primitives.icosphere(1f, subdivisions = 5) }

    private fun report(scene: String, result: String) = println("SCENE $scene: $result")

    @Test
    fun quickCircleStaysRound() = ArtistScene.paint(sphere) {
        val circle = List(49) { i ->
            val turn = 2 * PI * i / 48
            PenPoint(500f + 150f * cos(turn).toFloat(), 500f + 150f * sin(turn).toFloat(), 1f)
        }
        // A whole turn in a tenth of a second, from a pen that reports eight times a frame.
        withoutSmoothing { stroke(circle, Pen(reportsPerFrame = 8)) }
        val covered = circle.map { redAt(it.x, it.y) }
        report("quick circle", "least cover ${covered.min()}, missed ${covered.count { it < 0.5f }} of ${covered.size} places")
        assertTrue(covered.min() > 0.5f, "The stroke cut the corner of a quick circle: $covered")
    }

    @Test
    fun fastPullAcrossSeamsIsEven() = ArtistScene.paint(sphere) {
        brush { it.copy(radius = 0.03f) }
        val from = PenPoint(300f, 470f, 1f)
        val to = PenPoint(700f, 530f, 1f)
        stroke(line(from, to, reports = 2), Pen(isStylus = false, reportsPerFrame = 1))
        val covered = line(from, to, reports = 200).map { redAt(it.x, it.y) }
        report("fast pull across seams", "cover ${covered.min()} to ${covered.max()}")
        assertTrue(covered.min() > 0.8f, "A fast stroke left gaps: least cover ${covered.min()}")
    }

    @Test
    fun strokeWaitingOnTheKernelKeepsItsShape() = ArtistScene.paint(sphere) {
        val bend = line(PenPoint(350f, 400f), PenPoint(500f, 600f), 12) + line(PenPoint(500f, 600f), PenPoint(650f, 400f), 12).drop(1)
        withoutSmoothing { stroke(bend, kernelKeepsUp = false) }
        val covered = bend.map { redAt(it.x, it.y) }
        report("stroke waiting on the kernel", "missed ${covered.count { it < 0.5f }} of ${covered.size} places")
        assertTrue(covered.min() > 0.5f, "A stroke lost its bend while the kernel was busy: $covered")
    }

    @Test
    fun lightPenStartsLight() = ArtistScene.paint(sphere) {
        stroke(line(PenPoint(400f, 500f, 0.05f), PenPoint(600f, 500f, 1f), 40))
        val start = halfWidthAt(400f)
        val end = halfWidthAt(590f)
        report("light to firm pull", "half width $start px at the light end, $end px at the firm end")
        assertTrue(start < end * 0.6f, "The light end is $start px wide and the firm one $end")
    }

    private suspend fun ArtistScene.halfWidthAt(x: Float): Int = (0..60).takeWhile { redAt(x, 500f - it) > 0.1f }.size

    @Test
    fun eraserEndErasesFromItsFirstTouch() = ArtistScene.paint(sphere) {
        stroke(line(PenPoint(400f, 500f), PenPoint(600f, 500f), 20))
        val before = redAt(500f, 500f)
        stroke(listOf(PenPoint(500f, 500f)), Pen(isEraser = true))
        val after = redAt(500f, 500f)
        report("eraser tap", "cover went from $before to $after")
        assertTrue(before > 0.9f && after < 0.3f, "An eraser tap left $after of $before")
    }

    @Test
    fun strokeOverAnEdgeLeavesTheAirBetweenAlone() {
        // A ring seen from above its rim, so that a pull up the screen leaves the near side and lands on the far one.
        val camera = OrbitCamera(yawRad = 0f, pitchRad = 0.6f, distance = 5f)
        ArtistScene.paint({ it.primitives.torus(1f, 0.25f, 96, 48) }, camera) {
            val up = line(PenPoint(500f, 720f), PenPoint(500f, 300f), 6)
            val seen = line(up.first(), up.last(), 800).mapNotNull { surfaceAt(it.x, it.y) }
            stroke(up, Pen(isStylus = false, reportsPerFrame = 1))
            var stray = 0
            var painted = 0
            for (around in 0 until 240) {
                for (across in 0 until 60) {
                    val pos = onRing(2 * PI * around / 240, 2 * PI * across / 60)
                    if (redOn(pos) < 0.1f) continue
                    painted++
                    if (seen.none { (it - pos).length() < 0.06f * 1.4f }) stray++
                }
            }
            report("pull over an edge", "$stray of $painted painted places are away from the stroke")
            assertTrue(painted > 20, "The stroke painted nothing")
            assertEquals(0, stray, "The stroke painted where the pointer never was")
        }
    }

    private fun onRing(around: Double, across: Double): Vec3 {
        val out = 1.0 + 0.25 * cos(across)
        return Vec3((out * cos(around)).toFloat(), (0.25 * sin(across)).toFloat(), (out * sin(around)).toFloat())
    }

    @Test
    fun strokeEndsWhereThePenIsLifted() = ArtistScene.paint(sphere) {
        val prefs = Ditto3dPreferencesPages.penPrefs
        Ditto3dPreferencesPages.penPrefs = prefs.copy(strokeSmoothing = 0.6f)
        try {
            stroke(line(PenPoint(350f, 500f), PenPoint(650f, 500f), 3), Pen(reportsPerFrame = 1))
        } finally {
            Ditto3dPreferencesPages.penPrefs = prefs
        }
        val reached = (350..650).last { redAt(it.toFloat(), 500f) > 0.5f }
        report("lift after a smoothed pull", "paint reaches $reached px of 650")
        assertTrue(reached > 640, "The stroke stops at $reached px, short of the pen at 650")
    }

    @Test
    fun undoAndCancelRestoreEveryPixel() = ArtistScene.paint(sphere) {
        stroke(line(PenPoint(300f, 450f), PenPoint(700f, 450f), 20))
        val before = pixels()
        val across = line(PenPoint(500f, 300f, 0.2f), PenPoint(500f, 700f, 1f), 40)
        stroke(across)
        val painted = pixels()
        assertTrue(differs(before, painted) > 0, "The stroke painted nothing")
        doc.undo.undo()
        settle()
        val undone = differs(before, pixels())
        stroke(across, cancel = true)
        val cancelled = differs(before, pixels())
        stroke(across)
        val resumed = differs(painted, pixels())
        report("undo, cancel and resume", "$undone, $cancelled and $resumed pixels differ")
        assertEquals(listOf(0, 0, 0), listOf(undone, cancelled, resumed))
    }

    @Test
    fun cloneKeepsItsDistanceFromTheSource() = ArtistScene.paint(sphere) {
        brush { it.copy(baseR = 1f, baseG = 0f, baseB = 0f) }
        stroke(line(PenPoint(350f, 400f), PenPoint(450f, 400f), 20))
        brush { it.copy(baseR = 0f, baseG = 0f, baseB = 1f) }
        stroke(line(PenPoint(500f, 400f), PenPoint(650f, 400f), 20))
        val source = checkNotNull(surfaceAt(400f, 400f))
        brush { it.copy(tool = PaintToolKind.Clone, cloneSource = source) }
        stroke(line(PenPoint(400f, 600f), PenPoint(590f, 600f), 40))
        val first = colorAt(checkNotNull(surfaceAt(400f, 600f)))
        val last = colorAt(checkNotNull(surfaceAt(570f, 600f)))
        report("clone", "starts $first and ends $last over a source going from red to blue")
        assertTrue(first.x > 0.7f && first.z < 0.3f, "The clone starts as $first, not red")
        assertTrue(last.z > 0.7f && last.x < 0.3f, "The clone ends as $last, not blue")
    }

    @Test
    fun savedPaintReopensTheSame() = ArtistScene.paint(sphere) {
        stroke(line(PenPoint(300f, 450f, 0.3f), PenPoint(700f, 550f, 1f), 30))
        val place = checkNotNull(surfaceAt(500f, 500f))
        val (saved, reopened) = doc.actor.runOnKernel { scene ->
            val stack = doc.paint.ensureStackSync(scene, PaintSet(meshId))
            stack.evaluateDirty()
            scene.restorePaint(meshId, stack.archivePaint()).use { copy ->
                copy.evaluateDirty()
                stack.samplePbrAtWorld(meshId, place.x, place.y, place.z) to copy.samplePbrAtWorld(meshId, place.x, place.y, place.z)
            }
        }
        report("save and reopen", "$saved, then $reopened")
        assertEquals(saved, reopened)
    }
}

private suspend fun withoutSmoothing(block: suspend () -> Unit) {
    val prefs = Ditto3dPreferencesPages.penPrefs
    Ditto3dPreferencesPages.penPrefs = prefs.copy(strokeSmoothing = 0f)
    try {
        block()
    } finally {
        Ditto3dPreferencesPages.penPrefs = prefs
    }
}
