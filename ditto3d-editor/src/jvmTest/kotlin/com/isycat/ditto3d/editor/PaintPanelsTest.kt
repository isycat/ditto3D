package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoTheme
import com.isycat.compose.ditto.Drop
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.LayerFilterKind
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.PenPoint
import kotlinx.coroutines.withTimeout
import org.jetbrains.skiko.MainUIDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private const val WIDTH = 316
private const val HEIGHT = 900
private const val FRAME_NANOS = 16_000_000L

/** Paint's panels as they are pressed and dragged. */
class PaintPanelsTest {
    private var clock = 0L

    private fun ImageComposeScene.frames(count: Int = 20) = repeat(count) {
        clock += FRAME_NANOS
        render(clock)
    }

    private fun shown(panel: () -> PanelSpec) = ImageComposeScene(WIDTH, HEIGHT, Density(1f), MainUIDispatcher) {
        Ditto3dTheme {
            Column(
                Modifier.fillMaxSize().background(Ditto.colors.surface).verticalScroll(rememberScrollState()).padding(12.dp).width(292.dp),
                Arrangement.spacedBy(6.dp),
                content = panel().content,
            )
        }
    }

    private fun ImageComposeScene.drag(from: Offset, to: Offset, type: PointerType = PointerType.Mouse) {
        val held = PointerButtons(isPrimaryPressed = true)
        sendPointerEvent(PointerEventType.Move, from, type = type)
        sendPointerEvent(PointerEventType.Press, from, buttons = held, button = PointerButton.Primary, type = type)
        for (step in 1..10) {
            sendPointerEvent(PointerEventType.Move, from + (to - from) * (step / 10f), buttons = held, type = type)
            frames(1)
        }
        sendPointerEvent(PointerEventType.Release, to, buttons = PointerButtons(), button = PointerButton.Primary, type = type)
        frames()
    }

    @Test
    fun aLayerIsDraggedUnderAnother() = ArtistScene.paint({ it.primitives.sphere() }) {
        doc.paint.addFillLayer()
        settle()
        val before = doc.materialLayers.map { it.id }
        val scene = shown { paintLayersPanel(doc) }
        try {
            scene.frames()
            // The toolbar takes the first 34, and each row 32.
            scene.drag(Offset(LAYER_X, FIRST_ROW), Offset(LAYER_X, FIRST_ROW + 44f))
            settle()
            assertEquals(listOf(before[0], before[2], before[1]), doc.materialLayers.map { it.id })
        } finally {
            scene.close()
        }
    }

    @Test
    fun aMaskEffectLandsWhereItIsLetGo() {
        assertEquals(listOf(1, 2, 0), droppedOrder(3, 0, Drop(2, Drop.Where.Before)))
        assertEquals(listOf(1, 0, 2), droppedOrder(3, 0, Drop(2, Drop.Where.After)))
        assertEquals(listOf(2, 0, 1), droppedOrder(3, 2, Drop(0, Drop.Where.After)))
        assertEquals(listOf(0, 1, 2), droppedOrder(3, 1, Drop(1, Drop.Where.After)))
    }

    @Test
    fun aValueSetToWhatItIsMakesNoUndoStep() = ArtistScene.paint({ it.primitives.sphere() }) {
        doc.paint.editActive(LayerEdit.Fill(FillLayerConfig(baseR = 1f)), "Fill")
        settle()
        val fill = doc.materialLayers.last().id
        doc.paint.addMaskEffect(fill, MaskEffectKind.Noise.newEffect())
        settle()
        val steps = doc.undo.history.size
        doc.paint.changeMaskEffect(fill, 0) { it.copy(opacity = it.opacity) }
        settle()
        assertEquals(steps, doc.undo.history.size)
    }

    @Test
    fun scrollingAPanelByTouchChangesNoNumber() = ArtistScene.paint({ it.primitives.sphere() }) {
        val brush = doc.state.paintBrush
        val scene = shown { paintBrushPanel(doc) }
        try {
            scene.frames()
            for (y in listOf(260f, 420f, 640f)) scene.drag(Offset(200f, y), Offset(206f, y - 150f), PointerType.Touch)
            assertEquals(brush, doc.state.paintBrush)
        } finally {
            scene.close()
        }
    }

    @Test
    fun aFilterFoldsWithAPressElsewhere() = ArtistScene.paint({ it.primitives.sphere() }) {
        doc.paint.addFillLayer()
        settle()
        val layer = doc.materialLayers.last().id
        doc.paint.addLayerFilter(layer, LayerFilterKind.entries.first())
        settle()
        var height = 0
        val scene = ImageComposeScene(WIDTH, HEIGHT, Density(1f), MainUIDispatcher) {
            DittoTheme {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.width(292.dp).onSizeChanged { height = it.height }) {
                        LayerFilterRows(doc, doc.materialLayers.first { it.id == layer })
                    }
                }
            }
        }
        try {
            scene.frames()
            val folded = height
            scene.press(Offset(FILTER_X, folded - 12f))
            assertTrue(height > folded, "the picked filter shows its settings")
            scene.press(Offset(FILTER_X, HEIGHT - 20f))
            assertEquals(folded, height)
            doc.pickedFilter = PickedEffect(layer, 0)
            scene.frames()
            assertTrue(height > folded, "a filter shows its settings once it is added")
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.press(at: Offset) {
        sendPointerEvent(PointerEventType.Move, at)
        sendPointerEvent(PointerEventType.Press, at, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary)
        frames(1)
        sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = PointerButton.Primary)
        frames()
    }

    /** A range that begins at 0 has nothing to multiply from, and would drag straight without a word. */
    @Test
    fun aSettingDraggedByMultiplyingBeginsAboveZero() {
        val wide = MaskEffectKind.entries.flatMap { it.settings() }.filterIsInstance<EffectSetting.Amount>().filter { it.logScale }
        assertTrue(wide.isNotEmpty() && wide.all { it.range.start > 0f }, "$wide")
    }

    @Test
    fun aStrokeOfTheBrushIsChangedAfterwards() = ArtistScene.paint({ it.primitives.sphere() }) {
        brush { it.copy(baseR = 1f, baseG = 0f, baseB = 0f, strength = 1f, radius = 0.2f) }
        for (y in listOf(300f, 400f)) stroke(line(PenPoint(350f, y), PenPoint(450f, y), 8))
        settle()
        val owner = StepsOwner(assertNotNull(doc.activePaintSet), assertNotNull(doc.activePaintLayerId), ofMask = false)
        val place = assertNotNull(surfaceAt(400f, 300f))
        val red = colorAt(place)
        assertTrue(red.x > 0.9f && red.y < 0.1f, "$red")
        val scene = shown { paintLayersPanel(doc) }
        try {
            withTimeout(20.seconds) {
                while (doc.paint.shownSteps.of(owner) == null) {
                    scene.frames()
                    settle()
                }
            }
            val steps = assertNotNull(doc.paint.shownSteps.of(owner)).steps
            val painted = steps.withIndex().filter { it.value.content is StepContent.Painted }
            assertEquals(2, painted.size)
            doc.paint.changeStep(owner, painted.first().index) { step ->
                val stroke = assertIs<StepContent.Painted>(step.content).stroke
                step.copy(content = StepContent.Painted(stroke.copy(color = listOf(0f, 1f, 0f, 1f))))
            }
            settle()
            val green = colorAt(place)
            assertTrue(green.y > 0.9f && green.x < 0.1f, "$green")
            assertTrue(colorAt(assertNotNull(surfaceAt(400f, 400f))).x > 0.9f)
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val LAYER_X = 150f
        const val FIRST_ROW = 66f
        const val FILTER_X = 120f
    }
}
