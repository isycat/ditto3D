package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.isycat.ditto3d.core.FillLayerConfig
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A color looks the same in its field and on the model. */
class ShownColorTest {
    @Test
    fun aPickedColorIsKept() {
        for (value in 0..OPAQUE) {
            val picked = Color(value, OPAQUE - value, value / 2)
            picked.asLight { r, g, b -> assertEquals(picked, shownColor(r, g, b)) }
        }
    }

    @Test
    fun theModelGetsThePickedColor() = ArtistScene.paint({ it.primitives.sphere() }) {
        val picked = Color(red = 0xC0, green = 0x39, blue = 0x2B)
        picked.asLight { r, g, b -> doc.paint.editActive(LayerEdit.Fill(FillLayerConfig(baseR = r, baseG = g, baseB = b)), "Fill") }
        settle()
        val texture = assertNotNull(doc.paint.readStack(doc.paintSet(meshId)).second.baseColor)
        val texel = texture.pixels[texture.pixels.size / 2 + texture.width / 2]
        for (shift in listOf(0, 8, 16)) {
            val (wanted, found) = listOf(picked.toArgb(), texel).map { it ushr shift and OPAQUE }
            assertTrue(abs(wanted - found) <= 1, "${picked.toArgb().toHexString()} became ${texel.toHexString()}")
        }
    }

    private companion object {
        const val OPAQUE = 255
    }
}
