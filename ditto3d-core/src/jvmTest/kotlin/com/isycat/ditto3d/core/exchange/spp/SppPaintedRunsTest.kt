package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.strokes.BrushStroke
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.PenPoint
import com.isycat.ditto3d.core.strokes.StrokeAmounts
import com.isycat.ditto3d.core.strokes.StrokeBrush
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.StrokeRun
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

class SppPaintedRunsTest {
    private val paint = StrokePaint(null, PaintSource.Color(1f), 0.5f)
    private val amounts = StrokeAmounts(IntArray(3), FloatArray(3), components = 1, FloatArray(0))

    private fun step() = SppObject(SppClass("Step", emptyList()), emptyArray())

    private fun run(x: Float, opacity: Float = 1f) = StrokeRun(
        StrokeBrush(BrushTip.Square, size = 0.1f),
        listOf(paint),
        listOf(BrushStroke(listOf(PenPoint(x, 0f, 0f)))),
        opacity,
    )

    @Test
    fun aCopyOfAStepIsKnownByItsStrokes() {
        val runs = SppPaintedRuns(isRenewed = true)
        val copy = step()
        runs.keep(step(), run(0.3f), listOf(amounts))
        assertNull(runs.find(copy, listOf(paint)))
        assertSame(amounts, runs.find(copy, run(0.3f))?.single())
        assertSame(amounts, runs.find(copy, listOf(paint))?.single())
    }

    @Test
    fun otherStrokesAndPaintsAreNotTheSame() {
        val runs = SppPaintedRuns(isRenewed = true)
        val step = step()
        runs.keep(step, run(0.3f), listOf(amounts))
        assertNull(runs.find(step(), run(0.31f)))
        assertNull(runs.find(step(), run(0.3f, opacity = 0.9f)))
        assertNull(runs.find(step, listOf(paint, paint.copy(opacity = 1f))))
    }
}
