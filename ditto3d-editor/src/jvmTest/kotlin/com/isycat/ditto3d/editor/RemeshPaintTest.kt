package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.SmartMask
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PenPoint
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import java.lang.foreign.ValueLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val VOXEL = 0.05f
private const val CENTER = 500f
private const val CLOSE = 0.06f
private const val NEAR = 0.006f
private const val VERTEX_WORDS = 12L
private const val COMPARED_PLACES = 8
private const val HALF_TURN = 180f
private const val PICTURE = 256
private const val TILED = 3f

/** A voxel remesh takes the paint along, as one step that undo and redo repeat exactly. */
class RemeshPaintTest {
    private data class Look(
        val pixels: List<Int>,
        val surface: List<Int>,
        val layers: List<MaterialLayerItem>,
        val fills: Map<Int, FillLayerConfig>,
    )

    /** Everything that a remesh replaces: the texture, the vertices with their UVs, the layers and the settings of their fills. */
    private suspend fun ArtistScene.look(): Look {
        settle()
        val surface = doc.actor.runOnKernel { scene ->
            val view = scene.surface.syncSurfaceRenderView(meshId)
            val vertices = view.moonshineVertices
            List((view.vertexCount * VERTEX_WORDS).toInt()) { vertices.getAtIndex(ValueLayout.JAVA_INT, it.toLong()) }
        }
        val fills = doc.paint.fillConfigs.filterKeys { it.first == PaintSet(meshId) }.mapKeys { it.key.second }
        return Look(pixels().toList(), surface, doc.paint.readLayers(PaintSet(meshId)), fills)
    }

    private suspend fun ArtistScene.remesh(voxel: Float = VOXEL) {
        doc.actions.updateRemeshSize(voxel)
        doc.actions.applyModifier("voxel")
        settle()
    }

    private suspend fun ArtistScene.fill(config: FillLayerConfig): Int {
        val before = doc.paint.readLayers(PaintSet(meshId)).map { it.id }
        doc.paint.editActive(LayerEdit.Fill(config), "Fill")
        settle()
        return doc.paint.readLayers(PaintSet(meshId)).first { it.id !in before }.id
    }

    private fun Ditto3dDocumentActions.updateRemeshSize(size: Float) = doc.updateBrushPrefs { it.copy(voxelRemeshSize = size) }

    private suspend fun ArtistScene.places(): List<Vec3> = List(COMPARED_PLACES) { i ->
        assertNotNull(surfaceAt(CENTER - 140f + 40f * i, CENTER - 60f + 15f * i))
    }

    private suspend fun ArtistScene.remeshIsOneExactStep() {
        val before = look()
        val steps = doc.undo.history.size
        remesh()
        val after = look()
        assertEquals(steps + 1, doc.undo.history.size)
        assertNotEquals(before.surface.size, after.surface.size)
        repeat(2) {
            doc.undo.undo()
            settle()
            assertSame(before, look(), "undone")
            doc.undo.redo()
            settle()
            assertSame(after, look(), "redone")
        }
    }

    private fun assertSame(wanted: Look, shown: Look, name: String) {
        assertEquals(wanted.surface.size, shown.surface.size, "$name: size of the surface")
        assertEquals(0, wanted.surface.indices.count { wanted.surface[it] != shown.surface[it] }, "$name: words of the surface that differ")
        assertEquals(0, wanted.pixels.indices.count { wanted.pixels[it] != shown.pixels[it] }, "$name: pixels that differ")
        assertEquals(wanted.layers, shown.layers, name)
        assertEquals(wanted.fills, shown.fills, name)
    }

    /** The colours at [places], and close around them: a remesh moves the surface a little, which shows at the edge of a stroke. */
    private suspend fun ArtistScene.colorsAround(places: List<Vec3>): List<List<Vec3>> = places.map { place ->
        val steps = listOf(0f to 0f, -NEAR to 0f, NEAR to 0f, 0f to -NEAR, 0f to NEAR)
        steps.map { (x, y) -> colorAt(Vec3(place.x + x, place.y + y, place.z)) }
    }

    private suspend fun ArtistScene.assertStillThere(places: List<Vec3>, wanted: List<List<Vec3>>) = places.forEachIndexed { i, place ->
        val shown = colorAt(place)
        listOf(Vec3::x, Vec3::y, Vec3::z).forEach { channel ->
            val range = wanted[i].minOf(channel) - CLOSE..wanted[i].maxOf(channel) + CLOSE
            assertTrue(channel(shown) in range, "Place $i was ${wanted[i].first()} and is $shown")
        }
    }

    @Test
    fun severalPaintedLayersComeThroughARemesh() = ArtistScene.paint({ it.primitives.sphere() }) {
        stroke(line(PenPoint(300f, 500f), PenPoint(700f, 500f), 20))
        fill(FillLayerConfig(baseR = 0f, baseG = 0.6f, baseB = 0f))
        doc.paint.editActive(LayerEdit.Paint, "Layer")
        settle()
        brush { it.copy(baseR = 0f, baseB = 1f) }
        stroke(line(PenPoint(500f, 300f), PenPoint(500f, 700f), 20))
        val places = places()
        val colors = colorsAround(places)
        assertTrue(colors.map { it.first() }.distinct().size > 1)
        remeshIsOneExactStep()
        assertStillThere(places, colors)
    }

    @Test
    fun aMaskMadeFromTheShapeComesThroughARemesh() = ArtistScene.paint({ it.primitives.sphere() }) {
        val id = fill(FillLayerConfig(baseR = 0f, baseG = 0.8f, baseB = 0f))
        val mask = MaskEffect(MaskEffectKind.Gradient, listOf(0f, 0.5f, 0f, 1f, 0f))
        doc.paint.applySmartMask(id, SmartMask("Ground", listOf(mask)))
        settle()
        val places = List(COMPARED_PLACES) { assertNotNull(surfaceAt(CENTER, 340f + 40f * it)) }
        val colors = colorsAround(places)
        assertTrue(colors.map { it.first() }.distinct().size > 2)
        remeshIsOneExactStep()
        assertStillThere(places, colors)
    }

    @Test
    fun texturesOfAnImportedModelComeThroughARemesh() = ArtistScene.paint({ doc ->
        doc.primitives.sphere().also { id ->
            val picture = IntArray(PICTURE * PICTURE) { i ->
                val (x, y) = i % PICTURE to i / PICTURE
                (0xFF shl 24) or (x shl 16) or (y shl 8) or 0x40
            }
            doc.texturesByMesh = mapOf(id to listOf(PbrTextureSet(baseColor = Texture2D(PICTURE, PICTURE, picture))))
        }
    }) {
        val places = places()
        val colors = colorsAround(places)
        assertTrue(colors.map { it.first() }.distinct().size > 2)
        remeshIsOneExactStep()
        assertStillThere(places, colors)
    }

    @Test
    fun aFillWithAMaterialKeepsItsSettings() = ArtistScene.paint({ it.primitives.sphere() }) {
        val rust = MatLayer(id = "base", name = "Base", kind = MatLayerKind.Fill, baseR = 0.9f, baseG = 0.3f, baseB = 0.1f)
        val material = DittoMatData(
            name = "Rust",
            layers = listOf(rust),
        )
        doc.paint.materials.put(material)
        val config = FillLayerConfig(
            materialPresetName = material.name,
            materialId = material.id,
            tiling = TILED,
            rotationDeg = HALF_TURN,
        )
        val id = fill(config)
        remeshIsOneExactStep()
        assertEquals(config, doc.paint.fillConfigs[PaintSet(meshId) to id])
    }

    @Test
    fun aRemeshThatWouldLosePaintIsRefused() = ArtistScene.paint({ it.primitives.sphere() }) {
        doc.paint.runEdit(PaintSet(meshId), LayerEdit.ResizeUdim(tileResolution = PICTURE, cols = 2, rows = 1))
        val before = look()
        val steps = doc.undo.history.size
        remesh()
        assertSame(before, look(), "refused")
        assertEquals(steps, doc.undo.history.size)
        assertEquals(Ditto3dStrings.remeshPaintTiles(), doc.announcement?.text)
    }

    @Test
    fun aRemeshThatIsTooFineSaysWhatWouldFit() = ArtistScene.paint({ it.primitives.sphere() }) {
        val before = look()
        remesh(voxel = 0.0005f)
        assertSame(before, look(), "refused")
        val said = assertNotNull(doc.announcement?.text)
        val size = assertNotNull(Regex("0[.]\\d{3}").find(said), said).value.toFloat()
        assertTrue(size > 0.0005f, said)
    }

    @Test
    fun aMeshWithoutLayersIsRemeshedToo() = ArtistScene.paint({ doc -> doc.primitives.sphere() }) {
        val other = doc.primitives.cube(2f)
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(other, "Plain"), select = true)
        val before = assertNotNull(doc.state.objectById(other)).triangleCount
        doc.voxelRemesh(other, "Remesh", VOXEL, 0)
        settle()
        assertTrue(assertNotNull(doc.state.objectById(other)).triangleCount > before)
        doc.undo.undo()
        settle()
        assertEquals(before, assertNotNull(doc.state.objectById(other)).triangleCount)
    }

    private suspend fun ArtistScene.strokeAndColors(): Pair<List<Vec3>, List<List<Vec3>>> {
        stroke(line(PenPoint(300f, 500f), PenPoint(700f, 500f), 20))
        val places = places()
        val colors = colorsAround(places)
        assertTrue(colors.map { it.first() }.distinct().size > 1)
        return places to colors
    }

    @Test
    fun applyingARemeshModifierMovesThePaint() = ArtistScene.paint({ it.primitives.sphere() }) {
        val (places, colors) = strokeAndColors()
        doc.addObjectModifier(meshId, ObjectModifierKind.VoxelRemesh)
        settle()
        val before = look()
        val steps = doc.undo.history.size
        doc.applyObjectModifier(meshId, doc.objectModifiers.getValue(meshId).single())
        settle()
        assertEquals(steps + 1, doc.undo.history.size)
        assertTrue(doc.objectModifiers.getValue(meshId).isEmpty())
        val after = look()
        assertStillThere(places, colors)
        doc.undo.undo()
        settle()
        assertSame(before, look(), "undone")
        assertEquals(1, doc.objectModifiers.getValue(meshId).size)
        doc.undo.redo()
        settle()
        assertSame(after, look(), "redone")
    }

    @Test
    fun applyingARemeshModifierThatWouldLosePaintIsRefused() = ArtistScene.paint({ it.primitives.sphere() }) {
        doc.paint.runEdit(PaintSet(meshId), LayerEdit.ResizeUdim(tileResolution = PICTURE, cols = 2, rows = 1))
        doc.addObjectModifier(meshId, ObjectModifierKind.VoxelRemesh)
        settle()
        val before = look()
        val steps = doc.undo.history.size
        doc.applyAllObjectModifiers(meshId)
        settle()
        assertSame(before, look(), "refused")
        assertEquals(steps, doc.undo.history.size)
        assertEquals(1, doc.objectModifiers.getValue(meshId).size)
        assertEquals(Ditto3dStrings.remeshPaintTiles(), doc.announcement?.text)
    }

    @Test
    fun aRemeshNodeShowsThePaintOfItsSource() = ArtistScene.paint({ it.primitives.sphere() }) {
        val (places, colors) = strokeAndColors()
        val source = GeoNodeItem(1, GeoNodeKind.SceneObject, 0f, 0f, params = encodeSceneMeshIdParams(meshId))
        val remesh = GeoNodeItem(2, GeoNodeKind.VoxelRemesh, 0f, 0f, in0 = 1, params = listOf(VOXEL, 0f))
        doc.setGeoGraph(GeoNodesGraphState(nodes = listOf(source, remesh), outputNodeId = 2, selectedNodeId = null, nextNodeId = 3))
        doc.evaluateGeoNodesGraph(spawnNew = true)
        settle()
        val result = doc.geoGraphState.targetMeshId
        assertNotEquals(meshId, result)
        val shown = places.map { place -> colorAt(place, result) }
        shown.zip(places.indices).forEach { (color, i) ->
            listOf(Vec3::x, Vec3::y, Vec3::z).forEach { channel ->
                val range = colors[i].minOf(channel) - CLOSE..colors[i].maxOf(channel) + CLOSE
                assertTrue(channel(color) in range, "Place $i was ${colors[i].first()} and is $color")
            }
        }
    }
}
