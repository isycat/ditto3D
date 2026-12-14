@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.DecodedRgbaImage
import com.isycat.ditto3d.core.PlatformImageCodec
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes
import kotlinx.coroutines.await
import kotlin.js.Promise

private external interface BrowserImage : JsAny {
    val width: Int
    val height: Int
    val pixels: JsAny
}

private external interface ImageCodec : JsAny {
    fun decodeImage(bytes: JsAny): Promise<BrowserImage?>

    fun encodeImage(width: Int, height: Int, pixels: JsAny, type: String, quality: Double): Promise<JsAny?>
}

@JsModule("./image-codec.mjs")
private external val imageCodec: ImageCodec

object WebPlatformImageCodec : PlatformImageCodec {
    private const val FULL_QUALITY = 100
    override suspend fun decode(bytes: ByteArray, fileName: String): DecodedRgbaImage? {
        if (fileName.endsWith(".tga", ignoreCase = true)) return TgaImage.decode(bytes)
        val image = imageCodec.decodeImage(bytes.toJsBytes()).await<BrowserImage?>() ?: return null
        val argb = IntArray(browserFiles.length(image.pixels)) { browserFiles.get(image.pixels, it) }
        return DecodedRgbaImage(image.width, image.height, argb)
    }

    override suspend fun encodePng(width: Int, height: Int, argb: IntArray): ByteArray? =
        encode(width, height, argb, "image/png", FULL_QUALITY)
    override suspend fun encodeWebp(width: Int, height: Int, argb: IntArray, quality: Int): ByteArray? =
        encode(width, height, argb, "image/webp", quality)

    private suspend fun encode(width: Int, height: Int, argb: IntArray, type: String, quality: Int): ByteArray? {
        if (width <= 0 || height <= 0 || width.toLong() * height != argb.size.toLong()) return null
        val array = browserFiles.pixels(argb.size)
        argb.forEachIndexed { index, value -> browserFiles.set(array, index, value) }
        return imageCodec.encodeImage(
            width,
            height,
            array,
            type,
            quality.coerceIn(0, FULL_QUALITY).toDouble() / FULL_QUALITY,
        ).await<JsAny?>()?.toBytes()
    }
}
