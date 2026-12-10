package com.isycat.ditto3d.app

import androidx.compose.ui.graphics.Color
import toolkit.shell.AppIcons
import toolkit.ui.OpeningCard
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import java.awt.Color as AwtColor

/**
 * Unified flat-vector visual identity of ditto3D:
 * Renders the exact same 16x16 organic sculptural vector silhouette as `Ditto3dActionIcons.brandMark`
 * in ditto-family soft lavender (`#BCB1F1`) — zero cube, zero glossy sphere, zero blue mismatch.
 */
object Ditto3dBrand {
    const val PRODUCT_ID: String = "ditto3d"
    const val COMPANY: String = "isycat"
    const val ICON_NAME: String = "ditto3d"

    val ACCENT_COMPOSE: Color = Color(0xFFBCB1F1)
    val ACCENT_AWT: AwtColor = AwtColor(0xBC, 0xB1, 0xF1)

    private val TILE_BG = AwtColor(0x1D, 0x1C, 0x28)
    private val TILE_BORDER = AwtColor(0x36, 0x35, 0x45)
    private val MARK_FILL = AwtColor(0xBC, 0xB1, 0xF1)

    private const val TILE_ARC_RATIO = 0.44f
    private const val BORDER_STROKE_RATIO = 0.032f
    private const val TILE_MARK_PAD = 0.14f
    private const val MARK_ONLY_PAD = 0.06f
    private const val VIEWBOX_SIZE = 16f

    val wordmark: OpeningCard.Wordmark = OpeningCard.Wordmark("ditto", "3D")

    val openingLook: OpeningCard.Look = OpeningCard.mark(ACCENT_AWT, wordmark)

    fun logo(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { image ->
        val g = image.createGraphics()
        try {
            configureQuality(g)
            drawTile(g, size.toFloat())
            drawBrandVector(g, size.toFloat(), TILE_MARK_PAD)
        } finally {
            g.dispose()
        }
    }

    /**
     * Borderless flat-vector organic ditto3D mark for surfaces that draw their own container tile (`OpeningCard`).
     */
    fun markOnly(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { image ->
        val g = image.createGraphics()
        try {
            configureQuality(g)
            drawBrandVector(g, size.toFloat(), MARK_ONLY_PAD)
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

    /**
     * Exact same 16x16 organic sculpted vector paths as `Ditto3dActionIcons.brandMark`.
     */
    private fun drawBrandVector(g: Graphics2D, s: Float, padRatio: Float) {
        val pad = s * padRatio
        val scale = (s - pad * 2f) / VIEWBOX_SIZE
        fun px(x: Float): Float = pad + x * scale
        fun py(y: Float): Float = pad + y * scale

        val mainForm = Path2D.Float(Path2D.WIND_EVEN_ODD).apply {
            moveTo(px(7.4f), py(1.9f))
            curveTo(px(10.6f), py(1.6f), px(13.6f), py(3.6f), px(14.0f), py(6.7f))
            curveTo(px(14.3f), py(9.2f), px(12.6f), py(11.4f), px(10.6f), py(12.6f))
            curveTo(px(8.7f), py(13.8f), px(6.2f), py(14.5f), px(4.1f), py(13.4f))
            curveTo(px(2.1f), py(12.4f), px(1.5f), py(9.8f), px(2.3f), py(7.6f))
            curveTo(px(3.0f), py(5.7f), px(4.6f), py(5.0f), px(4.9f), py(3.7f))
            curveTo(px(5.2f), py(2.6f), px(6.0f), py(2.0f), px(7.4f), py(1.9f))
            closePath()

            // Interior organic contour cut-out (even-odd)
            moveTo(px(4.7f), py(9.7f))
            curveTo(px(6.3f), py(11.1f), px(9.2f), py(10.3f), px(10.8f), py(8.2f))
            curveTo(px(11.3f), py(7.5f), px(10.9f), py(6.7f), px(10.1f), py(7.0f))
            curveTo(px(8.6f), py(7.6f), px(6.7f), py(8.1f), px(5.1f), py(8.6f))
            curveTo(px(4.4f), py(8.8f), px(4.2f), py(9.3f), px(4.7f), py(9.7f))
            closePath()
        }

        val accentDrop = Path2D.Float().apply {
            moveTo(px(2.8f), py(2.5f))
            curveTo(px(3.8f), py(2.1f), px(4.6f), py(3.1f), px(4.0f), py(4.0f))
            curveTo(px(3.5f), py(4.7f), px(2.4f), py(4.8f), px(2.0f), py(4.0f))
            curveTo(px(1.7f), py(3.3f), px(2.1f), py(2.7f), px(2.8f), py(2.5f))
            closePath()
        }

        g.color = MARK_FILL
        g.fill(mainForm)
        g.fill(accentDrop)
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
