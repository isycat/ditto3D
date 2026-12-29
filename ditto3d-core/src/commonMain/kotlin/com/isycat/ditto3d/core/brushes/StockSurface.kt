package com.isycat.ditto3d.core.brushes

/** What a material paints, in rows from the top down. [color] is a shade of gray in linear light, [height] is 0.5 in the middle. */
class StockSurface(
    val size: Int,
    val color: FloatArray,
    val height: FloatArray,
    /** The average, or all of it without a [roughnessMap]. */
    val roughness: Float,
    val roughnessMap: FloatArray? = null,
    /** From 0 to 1, where the color leans towards orange. */
    val warmth: FloatArray? = null,
)

/** ditto3D's own surface for a material that paintings of other programs name, or null without one. It repeats without a seam. */
fun stockSurface(name: String, size: Int): StockSurface? = when (name) {
    "stylized_wood_bark" -> BarkPlates.draw(size)
    "stylized_wood_plain" -> PaintedPlanks.draw(size)
    else -> null
}
