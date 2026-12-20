package com.isycat.ditto3d.app

import androidx.compose.ui.graphics.Color
import toolkit.shell.AppIcons
import toolkit.shell.DocumentIcons
import toolkit.ui.OpeningCard
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import java.awt.Color as AwtColor

/**
 * Visual identity of ditto3D, backed by the bundled `ditto3d.png` app icon artwork.
 */
object Ditto3dBrand {
    const val PRODUCT_ID: String = "ditto3d"
    const val COMPANY: String = "isycat"
    const val ICON_NAME: String = "ditto3d"
    private const val ICON_RESOURCE: String = "/com/isycat/ditto3d/app/ditto3d.png"
    private const val MARK_RESOURCE: String = "/com/isycat/ditto3d/app/ditto3d-mark.png"

    val ACCENT_COMPOSE: Color = Color(0xFFBCB1F1)
    val ACCENT_AWT: AwtColor = AwtColor(0xBC, 0xB1, 0xF1)

    val wordmark: OpeningCard.Wordmark = OpeningCard.Wordmark("ditto", "3D")

    val openingLook: OpeningCard.Look = OpeningCard.mark(ACCENT_AWT, wordmark)

    private val sourceIcon: BufferedImage by lazy {
        loadResource(ICON_RESOURCE)
    }

    private val sourceMark: BufferedImage by lazy {
        loadResource(MARK_RESOURCE)
    }

    private fun loadResource(path: String): BufferedImage {
        val stream = checkNotNull(Ditto3dBrand::class.java.getResourceAsStream(path)) {
            "Missing ditto3D app icon resource: $path"
        }
        return stream.use { checkNotNull(ImageIO.read(it)) { "Unable to decode $path" } }
    }

    fun logo(size: Int): BufferedImage = scaled(sourceIcon, size)

    /**
     * Borderless transparent mark for surfaces such as `OpeningCard` splash screens.
     */
    fun markOnly(size: Int): BufferedImage = scaled(sourceMark, size)

    private fun scaled(image: BufferedImage, size: Int): BufferedImage {
        val halved = generateSequence(drawn(image, image.width, RenderingHints.VALUE_INTERPOLATION_BILINEAR)) { current ->
            current.takeIf { it.width / 2 >= size }?.let { drawn(it, it.width / 2, RenderingHints.VALUE_INTERPOLATION_BILINEAR) }
        }.last()
        return drawn(halved, size, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    }

    private fun drawn(image: BufferedImage, size: Int, interpolation: Any): BufferedImage =
        BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB_PRE).also { scaled ->
            val g = scaled.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation)
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g.drawImage(image, 0, 0, size, size, null)
            } finally {
                g.dispose()
            }
        }
}

/**
 * Generates packaging icons (`ditto3d.ico`, `ditto3d.icns`, `ditto3d.png`) into the target directory.
 */
object Ditto3dIcons {
    private val ICO_SIZES = listOf(16, 24, 32, 48, 64, 128, 256)
    private const val PNG_SIZE = 512
    private const val MARK_PNG_SIZE = 256
    private const val DOC_MARK_SIZE = 1024

    @JvmStatic
    fun main(args: Array<String>) {
        val dir = Path.of(args.firstOrNull() ?: error("Provide an output directory for ditto3D icons"))
        Files.createDirectories(dir)
        Files.write(dir.resolve("${Ditto3dBrand.ICON_NAME}.ico"), AppIcons.ico(ICO_SIZES.map(Ditto3dBrand::logo)))
        Files.write(dir.resolve("${Ditto3dBrand.ICON_NAME}.icns"), checkNotNull(AppIcons.icns(Ditto3dBrand::logo)))
        ImageIO.write(Ditto3dBrand.logo(PNG_SIZE), "png", dir.resolve("${Ditto3dBrand.ICON_NAME}.png").toFile())
        ImageIO.write(Ditto3dBrand.markOnly(MARK_PNG_SIZE), "png", dir.resolve("${Ditto3dBrand.ICON_NAME}-mark.png").toFile())
        DocumentIcons.writeAll(Ditto3dBrand.markOnly(DOC_MARK_SIZE), dir, Ditto3dBrand.ICON_NAME)
    }
}
