package com.isycat.ditto3d.core.brushes

import com.isycat.ditto3d.core.PaintAlphaPreset
import kotlin.io.encoding.Base64
import kotlin.math.sqrt

/** Tips that artists painted for Krita, or that come from scans of Poly Haven, all given to everyone (CC0). The pictures and their origin are in src/brushTips. */
internal val PAINTED_TIPS: Map<PaintAlphaPreset, PaintedTip> = mapOf(
    PaintAlphaPreset.Chalk to PaintedTip(TipPictures.CHALK),
    PaintAlphaPreset.RoughPatch to PaintedTip(TipPictures.ROUGH_PATCH),
    PaintAlphaPreset.Scales to PaintedTip(TipPictures.SCALES),
    PaintAlphaPreset.Splats to PaintedTip(TipPictures.SPLATS),
    PaintAlphaPreset.Smoke to PaintedTip(TipPictures.SMOKE),
    PaintAlphaPreset.Grass to PaintedTip(TipPictures.GRASS),
    PaintAlphaPreset.Bristles to PaintedTip(TipPictures.BRISTLES),
    PaintAlphaPreset.PittedRock to PaintedTip(TipPictures.PITTED_ROCK),
    PaintAlphaPreset.Watercolor to PaintedTip(TipPictures.WATERCOLOR),
    PaintAlphaPreset.CrackedMud to PaintedTip(TipPictures.CRACKED_MUD),
    PaintAlphaPreset.ConcreteCracks to PaintedTip(TipPictures.CONCRETE_CRACKS),
    PaintAlphaPreset.RustPits to PaintedTip(TipPictures.RUST_PITS),
    PaintAlphaPreset.Stone to PaintedTip(TipPictures.STONE),
    PaintAlphaPreset.Pebbles to PaintedTip(TipPictures.PEBBLES),
    PaintAlphaPreset.LeafLitter to PaintedTip(TipPictures.LEAF_LITTER),
    PaintAlphaPreset.BarkPlates to PaintedTip(TipPictures.BARK_PLATES),
    PaintAlphaPreset.BarkRidges to PaintedTip(TipPictures.BARK_RIDGES),
    PaintAlphaPreset.Leather to PaintedTip(TipPictures.LEATHER),
    PaintAlphaPreset.Linen to PaintedTip(TipPictures.LINEN),
    PaintAlphaPreset.Hatching to PaintedTip(TipPictures.HATCHING),
    PaintAlphaPreset.WornPaint to PaintedTip(TipPictures.WORN_PAINT),
    PaintAlphaPreset.Painterly to PaintedTip(TipPictures.PAINTERLY),
    PaintAlphaPreset.Charcoal to PaintedTip(TipPictures.CHARCOAL),
    PaintAlphaPreset.Scribbles to PaintedTip(TipPictures.SCRIBBLES),
)

/** A square picture with 16 levels of gray, two pixels to a byte, from the top row down. */
internal class PaintedTip(private val base64: String) {
    private val pixels by lazy {
        val packed = Base64.decode(base64)
        val invMost = 1f / MOST
        val out = FloatArray(packed.size * 2)
        for (i in packed.indices) {
            val byte = packed[i].toInt()
            out[i * 2] = ((byte shr BITS) and MOST) * invMost
            out[i * 2 + 1] = (byte and MOST) * invMost
        }
        out
    }

    private val edge by lazy { sqrt(pixels.size.toFloat()).toInt() }

    /** The picture at any [size]. */
    fun draw(size: Int): FloatArray {
        val srcEdge = edge
        val src = pixels
        if (size == srcEdge) return src.copyOf()
        val last = srcEdge - 1
        val lastF = last.toFloat()
        val scale = srcEdge.toFloat() / size
        val half = 0.5f
        val out = FloatArray(size * size)
        val col0 = IntArray(size)
        val col1 = IntArray(size)
        val colF = FloatArray(size)
        for (x in 0 until size) {
            val fx = ((x + half) * scale - half).coerceIn(0f, lastF)
            val c0 = floorOf(fx)
            col0[x] = minOf(c0, last)
            col1[x] = minOf(c0 + 1, last)
            colF[x] = fx - c0
        }
        for (y in 0 until size) {
            val fy = ((y + half) * scale - half).coerceIn(0f, lastF)
            val r0 = floorOf(fy)
            val ty = fy - r0
            val base0 = minOf(r0, last) * srcEdge
            val base1 = minOf(r0 + 1, last) * srcEdge
            val dstRow = y * size
            for (x in 0 until size) {
                val c0 = col0[x]
                val c1 = col1[x]
                val tx = colF[x]
                val upper = mix(src[base0 + c0], src[base0 + c1], tx)
                val lower = mix(src[base1 + c0], src[base1 + c1], tx)
                out[dstRow + x] = mix(upper, lower, ty)
            }
        }
        return out
    }

    private companion object {
        const val BITS = 4
        const val MOST = 15
    }
}
