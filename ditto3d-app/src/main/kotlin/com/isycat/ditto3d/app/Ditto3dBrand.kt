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
 * Visual identity of ditto3D: dark rounded tile matching dittoCAD/dittoCODE with a faceted 3D cube mark
 * in the ditto-family lavender palette. Drawn procedurally at any size so `.ico`, `.icns`, `.png`,
 * splash card, taskbar, and window chrome share one crisp icon.
 */
object Ditto3dBrand {
    const val PRODUCT_ID: String = "ditto3d"
    const val COMPANY: String = "isycat"
    const val ICON_NAME: String = "ditto3d"

    val ACCENT_COMPOSE: Color = Color(0xFFBCB1F1)
    val ACCENT_AWT: AwtColor = AwtColor(0x90, 0x85, 0xE9)

    private val TILE_BG = AwtColor(0x22, 0x21, 0x2B)
    private val TILE_BORDER = AwtColor(0x39, 0x3A, 0x4A)
    private val FACE_TOP = AwtColor(0xD8, 0xD1, 0xFA)
    private val FACE_RIGHT = AwtColor(0x90, 0x85, 0xE9)
    private val FACE_LEFT = AwtColor(0x5E, 0x55, 0xA8)
    private val EDGE_LIGHT = AwtColor(0xEC, 0xEB, 0xF5)

    private const val TILE_ARC_RATIO = 0.44f
    private const val BORDER_STROKE_RATIO = 0.032f
    private const val EDGE_STROKE_RATIO = 0.024f
    private const val CUBE_RX = 0.285
    private const val CUBE_RY = 0.165
    private const val CUBE_H = 0.33
    private const val MARK_ONLY_SCALE = 1.24

    val wordmark: OpeningCard.Wordmark = OpeningCard.Wordmark("ditto", "3D")

    val openingLook: OpeningCard.Look = OpeningCard.mark(ACCENT_AWT, wordmark)

    fun logo(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { image ->
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            drawTile(g, size.toFloat())
            drawCubeMark(g, size.toDouble())
        } finally {
            g.dispose()
        }
    }

    /**
     * Borderless 3D cube mark for surfaces that draw their own rounded container tile (such as `OpeningCard`).
     */
    fun markOnly(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { image ->
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            drawCubeMark(g, size.toDouble(), scale = MARK_ONLY_SCALE)
        } finally {
            g.dispose()
        }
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

    private fun drawCubeMark(g: Graphics2D, s: Double, scale: Double = 1.0) {
        val cx = s * 0.5
        val cy = s * 0.5
        val rx = s * CUBE_RX * scale
        val ry = s * CUBE_RY * scale
        val h = s * CUBE_H * scale

        val top = Pt(cx, cy - h)
        val rightTop = Pt(cx + rx, cy - ry)
        val leftTop = Pt(cx - rx, cy - ry)
        val mid = Pt(cx, cy)
        val rightBot = Pt(cx + rx, cy + ry)
        val leftBot = Pt(cx - rx, cy + ry)
        val bot = Pt(cx, cy + h)

        g.color = FACE_TOP
        g.fill(quad(top, rightTop, mid, leftTop))

        g.color = FACE_LEFT
        g.fill(quad(leftTop, mid, bot, leftBot))

        g.color = FACE_RIGHT
        g.fill(quad(mid, rightTop, rightBot, bot))

        g.color = EDGE_LIGHT
        g.stroke = BasicStroke(maxOf(1f, (s * EDGE_STROKE_RATIO).toFloat()), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        val ridges = Path2D.Double().apply {
            moveTo(leftTop.x, leftTop.y)
            lineTo(mid.x, mid.y)
            lineTo(rightTop.x, rightTop.y)
            moveTo(mid.x, mid.y)
            lineTo(bot.x, bot.y)
        }
        g.draw(ridges)
    }

    private data class Pt(val x: Double, val y: Double)

    private fun quad(a: Pt, b: Pt, c: Pt, d: Pt): Path2D.Double = Path2D.Double().apply {
        moveTo(a.x, a.y)
        lineTo(b.x, b.y)
        lineTo(c.x, c.y)
        lineTo(d.x, d.y)
        closePath()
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
