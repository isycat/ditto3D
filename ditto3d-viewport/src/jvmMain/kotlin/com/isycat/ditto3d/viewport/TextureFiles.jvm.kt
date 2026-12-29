package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.DittoNativeImages
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.nio.file.Path

internal actual inline fun <T> withTextureLock(texture: Texture2D, block: () -> T): T = synchronized(texture, block)

private class NativePixels(val segment: MemorySegment) : TexturePixelSource {
    override fun argbAt(index: Int): Int = segment.getAtIndex(ValueLayout.JAVA_INT, index.toLong())

    override fun copyArgbTo(destination: IntArray, count: Int) {
        MemorySegment.copy(segment, ValueLayout.JAVA_INT, 0L, destination, 0, count)
    }
}

val Texture2D.nativePixels: MemorySegment? get() = (pixelSource as? NativePixels)?.segment

fun nativeTexture2D(width: Int, height: Int, segment: MemorySegment): Texture2D =
    Texture2D(width, height, pixelSource = NativePixels(segment))

fun Texture2D.Companion.loadPng(path: Path): Texture2D? {
    if (!Files.isRegularFile(path)) return null
    return Texture2D.decodePng(PictureFile(path.fileName.toString(), Files.readAllBytes(path)))
}

fun Texture2D.Companion.decodePng(file: PictureFile): Texture2D? {
    val decoded = DittoNativeImages.decodePngArgb(file.bytes) ?: return null
    return Texture2D(decoded.width, decoded.height, decoded.argbPixels, file = file)
}

fun PbrTextureSet.Companion.discoverBeside(modelPath: Path): PbrTextureSet =
    discoverBeside(listCompanionPngs(modelPath)) { Texture2D.loadPng(modelPath.resolveSibling(it)) }

fun PbrTextureSet.Companion.discoverMaterialSlots(modelPath: Path, materialNames: List<String>): List<PicturesBeside> =
    discoverMaterialSlots(modelPath.fileName.toString(), listCompanionPngs(modelPath), materialNames) {
        Texture2D.loadPng(modelPath.resolveSibling(it))
    }

private fun listCompanionPngs(modelPath: Path): List<String> {
    val dir = modelPath.toAbsolutePath().parent ?: return emptyList()
    if (!Files.isDirectory(dir)) return emptyList()
    return Files.list(dir).use { stream ->
        stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".png", ignoreCase = true) }
            .map { it.fileName.toString() }
            .sorted()
            .toList()
    }
}
