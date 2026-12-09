package com.isycat.ditto3d.app

import androidx.compose.ui.graphics.Color
import toolkit.shell.AppIcons
import toolkit.ui.OpeningCard
import java.awt.BasicStroke
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Point2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import java.awt.Color as AwtColor

/**
 * Visual identity of ditto3D: an organic sculpted 3D clay sphere with a flowing sculptural
 * contour ribbon in ditto-family soft lavender on a dark slate rounded tile (distinct from
 * dittoCAD's hard-edged CAD geometry).
 */
object Ditto3dBrand {
    const val PRODUCT_ID: String = "ditto3d"
    const val COMPANY: String = "isycat"
    const val ICON_NAME: String = "ditto3d"

    val ACCENT_COMPOSE: Color = Color(0xFF8AB4FF)
    val ACCENT_AWT: AwtColor = AwtColor(0x5B, 0x8D, 0xEF)

    private val TILE_BG = AwtColor(0x1F, 0x20, 0x26)
    private val TILE_BORDER = AwtColor(0x3A, 0x3D, 0x48)
    private val ORB_HIGHLIGHT = AwtColor(0xE6, 0xF0, 0xFF)
    private val ORB_MID = AwtColor(0x72, 0xA2, 0xF8)
    private val ORB_SHADOW = AwtColor(0x2B, 0x45, 0x80)
    private val RIBBON_LIGHT = AwtColor(0xF2, 0xF7, 0xFF, 230)
    private val RIBBON_GLOW = AwtColor(0x9E, 0xC2, 0xFF, 155)
    private val RIM_LIGHT = AwtColor(0xD2, 0xE3, 0xFF, 170)

    private const val TILE_ARC_RATIO = 0.44f
    private const val BORDER_STROKE_RATIO = 0.032f
    private const val ORB_RADIUS_RATIO = 0.32f
    private const val MARK_ONLY_SCALE = 1.24f
    private const val RIBBON_STROKE_RATIO = 0.055f
    private const val RIM_STROKE_RATIO = 0.024f
    private const val LIGHT_OFFSET_X = 0.34f
    private const val LIGHT_OFFSET_Y = 0.36f
    private const val GRADIENT_RADIUS_MULT = 1.48f
    private const val GRADIENT_MID_STOP = 0.48f
    private const val RIBBON_GRAD_Y = 0.3f
    private const val MIN_RIBBON_STROKE = 1.5f
    private const val LOWER_CONTOUR_WEIGHT = 0.52f

    val wordmark: OpeningCard.Wordmark = OpeningCard.Wordmark("ditto", "3D")

    val openingLook: OpeningCard.Look = OpeningCard.mark(ACCENT_AWT, wordmark)

    fun logo(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { image ->
        val g = image.createGraphics()
        try {
            configureQuality(g)
            drawTile(g, size.toFloat())
            drawOrganicSculptMark(g, size.toFloat(), scale = 1f)
        } finally {
            g.dispose()
        }
    }

    /**
     * Borderless organic 3D clay mark for surfaces that draw their own container tile (`OpeningCard`).
     */
    fun markOnly(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { image ->
        val g = image.createGraphics()
        try {
            configureQuality(g)
            drawOrganicSculptMark(g, size.toFloat(), scale = MARK_ONLY_SCALE)
        } finally {
            g.dispose()
        }
    }

    private fun configureQuality(g: Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    }

    private fun drawTile(g: Graphics2D, s: Float) {
        val inset = maxOf(1f, s * BORDER_STROKE_RATIO * 0.5f)
        val tile = RoundRectangle2D.Float(inset, inset, s - inset * 2f, s - inset * 2f, s * TILE_ARC_RATIO, s * TILE_ARC_RATIO)
        g.color = TILE_BG
        g.fill(tile)
        g.color = TILE_BORDER
        g.stroke = BasicStroke(maxOf(1f, s * BORDER_STROKE_RATIO))
        g.draw(tile)
    }

    private fun drawOrganicSculptMark(g: Graphics2D, s: Float, scale: Float) {
        val cx = s * 0.5f
        val cy = s * 0.5f
        val r = s * ORB_RADIUS_RATIO * scale

        // Smooth shaded organic clay sphere (3D specular gradient)
        val sphere = Ellipse2D.Float(cx - r, cy - r, r * 2f, r * 2f)
        g.paint = RadialGradientPaint(
            Point2D.Float(cx - r * LIGHT_OFFSET_X, cy - r * LIGHT_OFFSET_Y),
            r * GRADIENT_RADIUS_MULT,
            floatArrayOf(0f, GRADIENT_MID_STOP, 1f),
            arrayOf(ORB_HIGHLIGHT, ORB_MID, ORB_SHADOW),
        )
        g.fill(sphere)

        // Subtle rim highlight along upper-left curvature
        g.color = RIM_LIGHT
        g.stroke = BasicStroke(maxOf(1f, s * RIM_STROKE_RATIO * scale))
        g.draw(sphere)

        // Flowing S-curve sculpted contour ribbon wrapping across the organic form
        val oldClip = g.clip
        g.clip(sphere)
        val ribbon = Path2D.Float().apply {
            moveTo(cx - r * 1.05f, cy + r * 0.28f)
            curveTo(cx - r * 0.35f, cy + r * 0.62f, cx + r * 0.28f, cy - r * 0.58f, cx + r * 1.05f, cy - r * 0.22f)
        }
        g.paint = GradientPaint(cx - r, cy + r * RIBBON_GRAD_Y, RIBBON_GLOW, cx + r, cy - r * RIBBON_GRAD_Y, RIBBON_LIGHT)
        g.stroke = BasicStroke(maxOf(MIN_RIBBON_STROKE, s * RIBBON_STROKE_RATIO * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(ribbon)
        val lowerContour = Path2D.Float().apply {
            moveTo(cx - r * 0.95f, cy + r * 0.56f)
            curveTo(cx - r * 0.20f, cy + r * 0.84f, cx + r * 0.42f, cy - r * 0.24f, cx + r * 1.02f, cy + r * 0.08f)
        }
        g.color = RIBBON_GLOW
        g.stroke =
            BasicStroke(maxOf(1f, s * RIBBON_STROKE_RATIO * LOWER_CONTOUR_WEIGHT * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(lowerContour)
        g.clip = oldClip
    }
}

/**
 * Generates packaging icons (`ditto3d.ico`, `ditto3d.icns`, `ditto3d.png`) into the target directory.
 */
object Ditto3dIcons {
    private val ICO_SIZES = listOf(16, 24, 32, 48, 64, 128, 256)
    private const val PNG_SIZE = 512

    @JvmStatic
    fun main(args: Array<String>) {
        val dir = Path.of(args.firstOrNull() ?: error("Provide an output directory for ditto3D icons"))
        Files.createDirectories(dir)
        Files.write(dir.resolve("${Ditto3dBrand.ICON_NAME}.ico"), AppIcons.ico(ICO_SIZES.map(Ditto3dBrand::logo)))
        Files.write(dir.resolve("${Ditto3dBrand.ICON_NAME}.icns"), checkNotNull(AppIcons.icns(Ditto3dBrand::logo)))
        ImageIO.write(Ditto3dBrand.logo(PNG_SIZE), "png", dir.resolve("${Ditto3dBrand.ICON_NAME}.png").toFile())
    }
}
