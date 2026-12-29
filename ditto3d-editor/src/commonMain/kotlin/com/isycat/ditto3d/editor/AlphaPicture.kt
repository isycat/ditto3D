package com.isycat.ditto3d.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.ditto3d.viewport.toViewportImageBitmap
import kotlin.math.roundToInt

private const val PICTURE_EDGE = 128
private const val NO_ALPHA_SHARE = 0.75f
private const val OPAQUE = 0xFF shl 24
private const val FULL = 255f
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

/** An alpha of [width] by [height] as a grey picture, no larger than what a list of alphas shows. */
internal fun alphaPicture(alpha: FloatArray, width: Int, height: Int): ImageBitmap {
    val longest = maxOf(width, height)
    val edge = minOf(longest, PICTURE_EDGE)
    val w = (width * edge / longest).coerceAtLeast(1)
    val h = (height * edge / longest).coerceAtLeast(1)
    val pixels = IntArray(w * h) { at ->
        val grey = (alpha[(at / w) * height / h * width + (at % w) * width / w].coerceIn(0f, 1f) * FULL).roundToInt()
        OPAQUE or (grey shl RED_SHIFT) or (grey shl GREEN_SHIFT) or grey
    }
    return pixels.toViewportImageBitmap(w, h)
}

/** What an alpha looks like in the square it is given, or the sign for none. */
@Composable
internal fun AlphaPicture(picture: ImageBitmap?) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        if (picture != null) {
            Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Image(
                rememberVectorPainter(DittoIcons.Block),
                null,
                Modifier.fillMaxSize(NO_ALPHA_SHARE),
                colorFilter = ColorFilter.tint(Ditto.colors.outline),
            )
        }
    }
}
