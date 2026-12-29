@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SIZE = 8

class DrawnFrameTest {
    /** The viewport closes its bitmaps after a resize while a picture that shows one may still wait to be drawn. */
    @Test
    fun aRecordedFrameNoLongerNeedsItsBitmap() {
        registerSkikoComposeImplementation()
        val frame = Bitmap().apply {
            allocN32Pixels(SIZE, SIZE)
            erase(Color.RED)
        }
        val recorder = PictureRecorder()
        val canvas = recorder.beginRecording(Rect.makeWH(SIZE.toFloat(), SIZE.toFloat()))
        canvas.asComposeCanvas().drawImage(frame.asComposeImageBitmap(), Offset.Zero, Paint())
        val picture = recorder.finishRecordingAsPicture()
        frame.erase(Color.BLUE)
        frame.close()
        val shown = Bitmap().apply { allocN32Pixels(SIZE, SIZE) }
        Canvas(shown).drawPicture(picture)
        assertEquals(Color.RED, shown.getColor(1, 1))
    }
}
