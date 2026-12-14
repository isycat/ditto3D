package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.kernel.setAlphaStencil
import com.isycat.ditto3d.kernel.setBrushAlpha
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.min

internal data class DecodedBrushAlpha(val width: Int, val height: Int, val pixels: FloatArray, val fileName: String)

/**
 * Unified image codec for custom brush alpha loading (`PNG`, `WebP`, `TGA`, `JPG`, `BMP`)
 * and WebP texture export (`EXT_texture_webp` compatible), backed by Skiko/Skia plus a
 * pure-Kotlin TGA decoder.
 */
internal object Ditto3dImageCodec {
    private const val MAX_ALPHA_DIM = 256
    private const val WEBP_QUALITY = 92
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

    private var lastCustomPaintAlpha: DecodedBrushAlpha? = null

    fun pickAndLoadPaintAlpha(doc: Ditto3dDocument) {
        val chosen = Ditto3dHostHooks.onPickImageFile?.invoke() ?: return
        val decoded = decodeBrushAlpha(Path.of(chosen.text)) ?: run {
            doc.announce("Could not decode image: ${chosen.name}")
            return
        }
        lastCustomPaintAlpha = decoded
        val angleRad = (doc.state.paintBrush.angleDeg * Math.PI / 180.0).toFloat()
        doc.paint.updateBrush {
            it.copy(alphaPreset = PaintAlphaPreset.None, customAlphaName = decoded.fileName)
        }
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, meshId)
                stack.setBrushAlpha(decoded.width, decoded.height, decoded.pixels, angleRad)
            }
            doc.announce("Loaded brush alpha: ${decoded.fileName} (${decoded.width}×${decoded.height})")
        }
    }

    fun reapplyCustomPaintAlphaAngle(doc: Ditto3dDocument, angleDeg: Float) {
        doc.paint.updateBrush { it.copy(angleDeg = angleDeg) }
        val decoded = lastCustomPaintAlpha ?: return
        val meshId = doc.state.activeObjectId ?: return
        val angleRad = (angleDeg * Math.PI / 180.0).toFloat()
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, meshId)
                stack.setBrushAlpha(decoded.width, decoded.height, decoded.pixels, angleRad)
            }
        }
    }

    fun clearCustomPaintAlpha(doc: Ditto3dDocument) {
        lastCustomPaintAlpha = null
        Ditto3dSubstanceParity.applyPaintAlpha(doc, PaintAlphaPreset.None)
    }

    fun pickAndLoadSculptAlpha(doc: Ditto3dDocument) {
        val chosen = Ditto3dHostHooks.onPickImageFile?.invoke() ?: return
        val decoded = decodeBrushAlpha(Path.of(chosen.text)) ?: run {
            doc.announce("Could not decode image: ${chosen.name}")
            return
        }
        doc.updateBrushPrefs {
            it.copy(alphaPreset = SculptAlphaPreset.None, customAlphaName = decoded.fileName)
        }
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                scene.sculpt.setAlphaStencil(meshId, decoded.width, decoded.height, decoded.pixels)
            }
            doc.announce("Loaded sculpt alpha: ${decoded.fileName} (${decoded.width}×${decoded.height})")
        }
    }

    fun clearCustomSculptAlpha(doc: Ditto3dDocument) {
        doc.updateBrushPrefs { it.copy(alphaPreset = SculptAlphaPreset.None, customAlphaName = null) }
        Ditto3dRound2Actions.applyAlphaPreset(doc, SculptAlphaPreset.None)
    }

    fun decodeBrushAlpha(path: Path): DecodedBrushAlpha? {
        val bytes = runCatching { Files.readAllBytes(path) }.getOrNull() ?: return null
        val lower = path.fileName.toString().lowercase()
        val decoded = if (lower.endsWith(".tga")) {
            decodeTgaGrayscale(bytes)
        } else {
            decodeSkiaGrayscale(bytes)
        } ?: return null
        val (w, h, raw) = decoded
        val (outW, outH, resampled) = downsampleIfNeeded(w, h, raw)
        return DecodedBrushAlpha(outW, outH, resampled, path.fileName.toString())
    }

    fun encodeTextureToWebp(tex: Texture2D, quality: Int = WEBP_QUALITY): ByteArray? {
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
            img.encodeToData(EncodedImageFormat.WEBP, quality)?.bytes
        } finally {
            img.close()
        }
    }

    private fun decodeSkiaGrayscale(bytes: ByteArray): Triple<Int, Int, FloatArray>? {
        val img = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return null
        return try {
            val w = img.width
            val h = img.height
            val bmp = Bitmap().apply { allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL)) }
            val rgba = if (w > 0 && h > 0 && img.readPixels(bmp)) bmp.readPixels() else null
            rgba?.let { Triple(w, h, rgbaToGrayscale(it, w * h)) }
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
        val pixels = FloatArray(image.argb.size) { i ->
            val argb = image.argb[i]
            val red = ((argb ushr SHIFT_R) and BYTE_MASK) * INV_255
            val green = ((argb ushr SHIFT_G) and BYTE_MASK) * INV_255
            val blue = (argb and BYTE_MASK) * INV_255
            val alpha = (argb ushr SHIFT_A) * INV_255
            ((LUM_R * red + LUM_G * green + LUM_B * blue) * alpha).coerceIn(0f, 1f)
        }
        return Triple(image.width, image.height, pixels)
    }

    private fun downsampleIfNeeded(w: Int, h: Int, src: FloatArray): Triple<Int, Int, FloatArray> {
        if (w <= MAX_ALPHA_DIM && h <= MAX_ALPHA_DIM) return Triple(w, h, src)
        val scale = min(MAX_ALPHA_DIM.toFloat() / w, MAX_ALPHA_DIM.toFloat() / h)
        val outW = (w * scale).toInt().coerceAtLeast(1)
        val outH = (h * scale).toInt().coerceAtLeast(1)
        val out = FloatArray(outW * outH)
        for (y in 0 until outH) {
            val sy = ((y + 0.5f) * h / outH - 0.5f).toInt().coerceIn(0, h - 1)
            for (x in 0 until outW) {
                val sx = ((x + 0.5f) * w / outW - 0.5f).toInt().coerceIn(0, w - 1)
                out[y * outW + x] = src[sy * w + sx]
            }
        }
        return Triple(outW, outH, out)
    }
}
