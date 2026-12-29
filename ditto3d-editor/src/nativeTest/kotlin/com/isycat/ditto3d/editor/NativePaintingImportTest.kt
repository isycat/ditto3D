package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.painting.ChannelBlend
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedMask
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.ImportedTextureSet
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingModel
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.core.strokes.BrushStroke
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.LayerStep
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.PenPoint
import com.isycat.ditto3d.core.strokes.SizeSpace
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StepPicture
import com.isycat.ditto3d.core.strokes.StepPixels
import com.isycat.ditto3d.core.strokes.StrokeBrush
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.StrokeRun
import com.isycat.ditto3d.core.strokes.TipLaying
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SIZE = 256

/** The desktop app hands the pictures of an imported painting to the kernel by itself. PaintingImportTest checks the rest. */
class NativePaintingImportTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private fun withDocument(check: suspend (Ditto3dDocument) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val extensions = HostExtensions.of(listOf(Ditto3dExtension()))
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, emptyList(), null)
        val host = HostDocuments("ditto3D", extensions, Log(), NoDialogs, scope, null, settings, onQuit = {}, platform = systemHost)
        val doc = Ditto3dDocument.createEmpty(host.documentContext)
        try {
            check(doc)
        } finally {
            doc.close()
            host.documentContext.close()
            scope.cancel()
        }
    }

    private fun gray(value: (Int, Int) -> Int) =
        PaintingPixels(SIZE, SIZE, components = 1, PictureDepth.Bits8, ByteArray(SIZE * SIZE) { value(it % SIZE, it / SIZE).toByte() })

    private fun layer(content: LayerContent, channel: PaintingChannel, mask: ImportedMask? = null) =
        ImportedLayer("Layer", content, channels = mapOf(channel to ChannelBlend()), mask = mask)

    @Test
    fun pixelsCoverageMasksAndTiledPicturesArrive() = withDocument { doc ->
        val left = gray { x, _ -> if (x < SIZE / 2) 0xFF else 0 }
        val upper = gray { _, y -> if (y < SIZE / 2) 0xFF else 0 }
        val dark = LayerContent.Pixels(mapOf(Standard.Roughness to gray { _, _ -> 0 }), coverage = left)
        val metal = LayerContent.Fill(FillLayerConfig(tiling = 2f), mapOf(Standard.Metallic to left))
        val wet = PaintingChannel.Custom("Wetness")
        val layers = listOf(
            layer(LayerContent.Fill(FillLayerConfig(roughness = 1f)), Standard.Roughness),
            layer(dark, Standard.Roughness, ImportedMask(MaskContent.Pixels(upper))),
            layer(metal, Standard.Metallic),
            layer(LayerContent.Pixels(mapOf(wet to left)), wet),
        )
        val report = doc.addPainting("Made up", ImportedPainting(PLANE, listOf(ImportedTextureSet("Skin", SIZE, SIZE, layers = layers))))
        assertEquals(emptyList(), report.notes)
        val aorm = checkNotNull(doc.texturesByMesh.values.single().single().aorm)
        fun at(x: Int, y: Int, shift: Int) = aorm.pixels[y * SIZE + x] ushr shift and 0xFF
        assertEquals(listOf(0, 0xFF, 0xFF, 0xFF), listOf(at(9, 9, 8), at(250, 9, 8), at(9, 250, 8), at(250, 250, 8)))
        assertEquals(listOf(0, 0xFF, 0, 0xFF), listOf(20, 100, 150, 230).map { at(it, 40, 0) })
        assertEquals(listOf("Wetness"), doc.state.projectSettings.customChannels().map { it.name })
    }

    @Test
    fun strokesArriveAbovePixels() = withDocument { doc ->
        val left = StepPicture.New(gray { x, _ -> if (x < SIZE / 2) 0xFF else 0 })
        val brush = StrokeBrush(BrushTip.Round(0.9f), size = 0.2f, SizeSpace.Texture, TipLaying.Texture)
        val line = BrushStroke(listOf(PenPoint(0.1f, 0.75f, 0f), PenPoint(0.9f, 0.75f, 1f)))
        val run = StrokeRun(brush, listOf(StrokePaint(Standard.Roughness, PaintSource.Color(0.4f))), listOf(line))
        val steps = LayerSteps(
            listOf(
                LayerStep(StepContent.Pixels(listOf(StepPixels(Standard.Roughness, left)))),
                LayerStep(StepContent.Strokes(listOf(run))),
            ),
        )
        val layers = listOf(layer(LayerContent.Steps(steps), Standard.Roughness))
        doc.addPainting("Made up", ImportedPainting(PLANE, listOf(ImportedTextureSet("Skin", SIZE, SIZE, layers = layers))))
        val aorm = checkNotNull(doc.texturesByMesh.values.single().single().aorm)
        fun at(x: Int, y: Int) = aorm.pixels[y * SIZE + x] ushr 8 and 0xFF
        assertEquals(listOf(0xFF, 0, 102, 102), listOf(at(60, 200), at(200, 200), at(60, SIZE / 4), at(200, SIZE / 4)))
    }
}

private val PLANE = PaintingModel(
    "obj",
    "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nvt 0 0\nvt 1 0\nvt 1 1\nvt 0 1\nf 1/1 2/2 3/3 4/4\n".encodeToByteArray(),
)
