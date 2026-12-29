package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.file.Files
import java.nio.file.Path

/**
 * Unified image codec for custom brush alpha loading (`PNG`, `WebP`, `TGA`, `JPG`, `BMP`)
 * and WebP texture export (`EXT_texture_webp` compatible), backed by Skiko/Skia plus a
 * pure-Kotlin TGA decoder.
 */
internal object Ditto3dImageCodec {
    private const val WEBP_QUALITY = 92
    private const val FULL_QUALITY = 100
    private const val BYTE_MASK = 0xFF
    private const val INV_255 = 1f / 255f
    private const val LUM_R = 0.299f
    private const val LUM_G = 0.587f
    private const val LUM_B = 0.114f
    private const val BYTES_PER_PIXEL = 4
    private const val ALPHA_CHANNEL_OFFSET = 3
    private const val SHIFT_R = 16
    private const val SHIFT_G = 8
    private const val SHIFT_A = 24

    fun decodeBrushAlpha(path: Path): DecodedBrushAlpha? {
        val bytes = runCatching { Files.readAllBytes(path) }.getOrNull() ?: return null
        val lower = path.fileName.toString().lowercase()
        val decoded = if (lower.endsWith(".tga")) {
            TgaImage.decode(bytes)?.let { img ->
                Triple(img.width, img.height, argbToRgbaBytes(img.argb))
            }
        } else {
            decodeSkiaRgba(bytes)
        } ?: return null
        val (w, h, rawRgba) = decoded
        val (outW, outH, resampledRgba) = downsampleRgbaIfNeeded(w, h, rawRgba)
        val gray = rgbaToGrayscale(resampledRgba, outW * outH)
        return DecodedBrushAlpha(outW, outH, gray, path.fileName.toString(), resampledRgba)
    }

    fun decodeTexture2D(file: PictureFile): Texture2D? {
        val (width, height, rgba) = decodeSkiaRgba(file.bytes) ?: return null
        val argb = IntArray(width * height) { index ->
            val o = index * BYTES_PER_PIXEL
            ((rgba[o + ALPHA_CHANNEL_OFFSET].toInt() and BYTE_MASK) shl SHIFT_A) or
                ((rgba[o].toInt() and BYTE_MASK) shl SHIFT_R) or
                ((rgba[o + 1].toInt() and BYTE_MASK) shl SHIFT_G) or
                (rgba[o + 2].toInt() and BYTE_MASK)
        }
        return Texture2D(width, height, argb, file = file)
    }

    fun encodeTextureToWebp(tex: Texture2D, quality: Int = WEBP_QUALITY): ByteArray? = encode(tex, EncodedImageFormat.WEBP, quality)

    fun encodeTextureToPng(tex: Texture2D): ByteArray? = encode(tex, EncodedImageFormat.PNG, FULL_QUALITY)

    private fun encode(tex: Texture2D, format: EncodedImageFormat, quality: Int): ByteArray? {
        val pixels = tex.pixels
        val w = tex.width
        val h = tex.height
        if (w <= 0 || h <= 0 || pixels.size < w * h) return null
        val rgba = ByteArray(w * h * BYTES_PER_PIXEL)
        for (i in 0 until w * h) {
            val argb = pixels[i]
            val o = i * BYTES_PER_PIXEL
            rgba[o] = ((argb ushr SHIFT_R) and BYTE_MASK).toByte()
            rgba[o + 1] = ((argb ushr SHIFT_G) and BYTE_MASK).toByte()
            rgba[o + 2] = (argb and BYTE_MASK).toByte()
            rgba[o + ALPHA_CHANNEL_OFFSET] = ((argb ushr SHIFT_A) and BYTE_MASK).toByte()
        }
        val info = ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL)
        val img = Image.makeRaster(info, rgba, w * BYTES_PER_PIXEL)
        return try {
            img.encodeToData(format, quality)?.bytes
        } finally {
            img.close()
        }
    }

    private fun decodeSkiaRgba(bytes: ByteArray): Triple<Int, Int, ByteArray>? {
        val img = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return null
        return try {
            val w = img.width
            val h = img.height
            if (w <= 0 || h <= 0) return null
            val bmp = Bitmap()
            try {
                bmp.allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL))
                val rgba = if (img.readPixels(bmp)) bmp.readPixels() else null
                rgba?.let { Triple(w, h, it) }
            } finally {
                bmp.close()
            }
        } finally {
            img.close()
        }
    }

    private fun rgbaToGrayscale(rgba: ByteArray, count: Int): FloatArray = FloatArray(count) { i ->
        val o = i * BYTES_PER_PIXEL
        val r = (rgba[o].toInt() and BYTE_MASK) * INV_255
        val g = (rgba[o + 1].toInt() and BYTE_MASK) * INV_255
        val b = (rgba[o + 2].toInt() and BYTE_MASK) * INV_255
        val a = (rgba[o + ALPHA_CHANNEL_OFFSET].toInt() and BYTE_MASK) * INV_255
        ((LUM_R * r + LUM_G * g + LUM_B * b) * a).coerceIn(0f, 1f)
    }

    internal fun decodeTgaGrayscale(bytes: ByteArray): Triple<Int, Int, FloatArray>? {
        val image = TgaImage.decode(bytes) ?: return null
        val pixels = brushAlphaPixels(image.argb)
        return Triple(image.width, image.height, pixels)
    }
}

internal actual suspend fun readBrushAlpha(doc: Ditto3dDocument, file: toolkit.files.FilePath): DecodedBrushAlpha? =
    withContext(Dispatchers.IO) { Ditto3dImageCodec.decodeBrushAlpha(Path.of(file.text)) }
