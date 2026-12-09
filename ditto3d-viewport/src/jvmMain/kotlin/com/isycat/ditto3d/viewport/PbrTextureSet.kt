package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.DittoNativeImages
import java.nio.file.Files
import java.nio.file.Path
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
            val bytes = Files.readAllBytes(path)
            val decoded = DittoNativeImages.decodePngArgb(bytes) ?: return null
            return Texture2D(decoded.width, decoded.height, decoded.argbPixels)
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
            val pngs = listCompanionPngs(modelPath)
            if (pngs.isEmpty()) return PbrTextureSet()
            val stem = modelPath.fileName.toString().substringBeforeLast('.').lowercase()
            val preferred = pngs.filter { it.fileName.toString().lowercase().startsWith(stem) }.ifEmpty { pngs }
            return buildTextureSet(preferred, mutableMapOf())
        }

        /**
         * Discovers PBR textures per FBX material slot name (e.g. `Body`, `Wings`, `Fur`, `Feathers`),
         * sharing decoded [Texture2D] instances across slots and falling back to stem-level maps.
         */
        fun discoverMaterialSlots(modelPath: Path, materialNames: List<String>): List<PbrTextureSet> {
            val pngs = listCompanionPngs(modelPath)
            if (pngs.isEmpty()) return emptyList()
            val cache = mutableMapOf<Path, Texture2D?>()
            val stem = modelPath.fileName.toString().substringBeforeLast('.').lowercase()
            val defaultCandidates = pngs.filter { it.fileName.toString().lowercase().startsWith(stem) }.ifEmpty { pngs }
            if (materialNames.isEmpty()) {
                val single = buildTextureSet(defaultCandidates, cache)
                return if (single.hasAny) listOf(single) else emptyList()
            }
            return materialNames.map { rawSlot ->
                val token = normalizeSlotToken(rawSlot)
                val slotMatches = if (token.isNotEmpty()) {
                    pngs.filter { token in normalizeSlotToken(it.fileName.toString()) }
                } else {
                    emptyList()
                }
                val resolved = if (slotMatches.isNotEmpty()) buildTextureSet(slotMatches, cache) else PbrTextureSet()
                if (resolved.hasAny) resolved else buildTextureSet(defaultCandidates, cache)
            }
        }

        private fun listCompanionPngs(modelPath: Path): List<Path> {
            val dir = modelPath.toAbsolutePath().parent ?: return emptyList()
            if (!Files.isDirectory(dir)) return emptyList()
            return Files.list(dir).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".png", ignoreCase = true) }
                    .sorted()
                    .toList()
            }
        }

        private fun normalizeSlotToken(name: String): String = name.lowercase()
            .removePrefix("mat_")
            .removePrefix("m_")
            .removeSuffix("_mat")
            .filter { it.isLetterOrDigit() }

        private fun buildTextureSet(candidates: List<Path>, cache: MutableMap<Path, Texture2D?>): PbrTextureSet {
            fun pick(vararg tokens: String): Texture2D? {
                val match = candidates.firstOrNull { file ->
                    val lower = file.fileName.toString().lowercase()
                    tokens.any { token -> token in lower }
                } ?: return null
                return cache.getOrPut(match) { Texture2D.loadPng(match) }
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
