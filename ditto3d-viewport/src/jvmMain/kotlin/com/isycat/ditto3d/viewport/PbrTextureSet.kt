package com.isycat.ditto3d.viewport

import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.floor

enum class PbrChannelSolo {
    Lit,
    BaseColor,
    Normal,
    Roughness,
    Metallic,
    AmbientOcclusion,
    Emissive,
}

class Texture2D(val width: Int, val height: Int, val pixels: IntArray) {
    fun sampleArgb(u: Float, v: Float): Int {
        val wu = u - floor(u)
        val wv = 1f - (v - floor(v))
        val px = (wu * (width - 1)).toInt().coerceIn(0, width - 1)
        val py = (wv * (height - 1)).toInt().coerceIn(0, height - 1)
        return pixels[py * width + px]
    }

    companion object {
        fun loadPng(path: Path): Texture2D? {
            if (!Files.isRegularFile(path)) return null
            val image = ImageIO.read(path.toFile()) ?: return null
            val w = image.width
            val h = image.height
            val pixels = IntArray(w * h)
            image.getRGB(0, 0, w, h, pixels, 0, w)
            return Texture2D(w, h, pixels)
        }
    }
}

data class PbrTextureSet(
    val baseColor: Texture2D? = null,
    val aorm: Texture2D? = null,
    val emissive: Texture2D? = null,
    val normal: Texture2D? = null,
) {
    val hasAny: Boolean get() = baseColor != null || aorm != null || emissive != null || normal != null

    companion object {
        fun discoverBeside(modelPath: Path): PbrTextureSet {
            val dir = modelPath.toAbsolutePath().parent ?: return PbrTextureSet()
            if (!Files.isDirectory(dir)) return PbrTextureSet()
            val stem = modelPath.fileName.toString().substringBeforeLast('.').lowercase()
            val pngs = Files.list(dir).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".png", ignoreCase = true) }
                    .toList()
            }
            if (pngs.isEmpty()) return PbrTextureSet()
            val preferred = pngs.filter { it.fileName.toString().lowercase().startsWith(stem) }.ifEmpty { pngs }

            fun pick(vararg tokens: String): Texture2D? {
                val match = preferred.firstOrNull { file ->
                    val name = file.fileName.toString().lowercase()
                    tokens.any { token -> token in name }
                } ?: return null
                return Texture2D.loadPng(match)
            }

            return PbrTextureSet(
                baseColor = pick("basecolor", "base_color", "albedo", "diffuse"),
                aorm = pick("aorm", "orm", "metallicroughness"),
                emissive = pick("emissive", "emission", "glow"),
                normal = pick("normal"),
            )
        }
    }
}
