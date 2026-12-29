package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.ditto3d.core.SmartLibrary
import com.isycat.ditto3d.kernel.bakeMissingMeshMaps
import com.isycat.ditto3d.kernel.bakedMap
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatGraphData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatGraphNode
import com.isycat.dittomat.MatGraphNodeKind
import com.isycat.dittomat.meshMapKinds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val POSITION = 4
private const val TOLERANCE = 0.025f
private const val SIZE = 512
private const val GUTTER = 8
private const val SEAM_STEP = 0.1f
private const val MAX_DIFFERING = 0.002f

/** Materials whose nodes read the baked maps of the mesh that they are on. */
class MeshDrivenMaterialTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var shownShare = 1f
    private val library = DittoMatRegistry.library.toList()

    @AfterTest
    fun restoreLibrary() {
        scope.cancel()
        DittoMatRegistry.library.clear()
        DittoMatRegistry.library.addAll(library)
    }

    @Test
    fun aMaterialKnowsWhichBakedMapsItReads() {
        val direct = positionMaterial()
        assertEquals(setOf(POSITION), direct.meshMapKinds)
        val nested = MatGraphNode(id = 7, kind = MatGraphNodeKind.NestedGraph, graph = direct.graph)
        val outer = direct.copy(graph = DittoMatGraphData(nodes = listOf(nested), outputs = listOf(7)))
        assertEquals(setOf(POSITION), outer.meshMapKinds)
        assertTrue(direct.copy(useGraph = false).meshMapKinds.isEmpty())
    }

    @Test
    fun aFillShowsTheMapsOfItsMeshAndFollowsNewUvs() = runBlocking {
        val doc = documentWithCube(scope, SIZE)
        doc.addLinked(positionMaterial())
        doc.assertShowsPosition()
        val before = doc.pixels()

        val meshId = assertNotNull(doc.state.activeObjectId)
        doc.actor.runOnKernel { it.uv.smartProject(meshId, angleLimitRad = 0.4f, margin = 0.08f) }
        assertTrue(doc.syncPaintAfterUvChange(meshId))
        doc.assertShowsPosition()
        assertFalse(before.contentEquals(doc.pixels()))
        doc.close()
    }

    @Test
    fun aReopenedSceneShowsTheSameAndCanBeEvaluatedAgain() = runBlocking {
        val writer = documentWithCube(scope, SIZE)
        writer.addLinked(positionMaterial())
        writer.assertShowsPosition()
        val pixels = writer.pixels()
        val archive = writer.projectBytes()
        writer.close()
        DittoMatRegistry.library.clear()

        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        assertContentEquals(pixels, reader.pixels())
        reader.paint.refreshMeshDrivenFills(PaintSet(assertNotNull(reader.state.activeObjectId)))
        reader.assertShowsPosition()
        reader.close()
    }

    @Test
    fun aSmartMaterialReadsTheMeshThatItIsAppliedTo() = runBlocking {
        val material = positionMaterial()
        DittoMatRegistry.register(material)
        val writer = documentWithCube(scope, SIZE)
        writer.paint.materials.keep(material.link())
        val fill = FillLayerConfig(materialPresetName = material.name, materialId = material.id)
        writer.paint.editActive(LayerEdit.Smart(listOf(SmartLayer("Height", fill)), group = "Heights"), "Heights")
        await { writer.materialLayers.any { it.kind == "Group" } }
        val (saved, _) = writer.paint.smartMaterialOf(writer.materialLayers.first { it.kind == "Group" }.id, "Heights")
        writer.close()
        DittoMatRegistry.library.clear()

        val reader = documentWithCube(scope, SIZE)
        val meshId = assertNotNull(reader.state.activeObjectId)
        reader.actor.runOnKernel { it.uv.smartProject(meshId, angleLimitRad = 0.4f, margin = 0.08f) }
        reader.syncPaintAfterUvChange(meshId)
        reader.paint.applySmartMaterial(SmartLibrary.fromJson(SmartLibrary(materials = listOf(saved)).toJson()).materials.single())
        await { reader.materialLayers.any { it.name == "Height" } }
        reader.assertShowsPosition()
        reader.close()
    }

    private fun positionMaterial(): DittoMatData {
        val node = MatGraphNode(id = 1, kind = MatGraphNodeKind.MeshMap, params = listOf(POSITION.toFloat()))
        val graph = DittoMatGraphData(nodes = listOf(node), outputs = listOf(1))
        return DittoMatData(name = "Heights", layers = emptyList(), useGraph = true, graph = graph)
    }

    private suspend fun Ditto3dDocument.addLinked(material: DittoMatData) {
        DittoMatRegistry.register(material)
        val before = paint.fillConfigs.size
        paint.addMaterialLayer(material)
        await { paint.fillConfigs.size > before }
    }

    private suspend fun Ditto3dDocument.pixels(): IntArray =
        assertNotNull(paint.readStack(PaintSet(assertNotNull(state.activeObjectId))).second.baseColor).pixels.copyOf()

    /** The fill has to match the baked position map texel by texel, away from the edges of UV islands. */
    private suspend fun Ditto3dDocument.assertShowsPosition() {
        await({ "$shownShare" }) { differing().also { shownShare = it } < MAX_DIFFERING }
        paint.fillDetail.finish()
        assertTrue(differing() < MAX_DIFFERING, "${differing()} of the texels do not show the position map")
    }

    private suspend fun Ditto3dDocument.differing(): Float {
        val meshId = assertNotNull(state.activeObjectId)
        val shown = pixels()
        val expected = actor.runOnKernel {
            paint.stacks.getValue(PaintSet(meshId)).bakeMissingMeshMaps(meshId)
            paint.stacks.getValue(PaintSet(meshId)).bakedMap(POSITION, SIZE)
        }
        val texels = assertNotNull(expected).flipped().rgba
        fun texel(x: Int, y: Int, channel: Int) = texels[(y * SIZE + x) * 4 + channel].coerceIn(0f, 1f)
        var inside = 0
        var wrong = 0
        for (y in GUTTER until SIZE - GUTTER) {
            for (x in GUTTER until SIZE - GUTTER) {
                val smooth = (0..2).all { channel ->
                    listOf(x - GUTTER to y, x + GUTTER to y, x to y - GUTTER, x to y + GUTTER).all { (nx, ny) ->
                        abs(texel(nx, ny, channel) - texel(x, y, channel)) < SEAM_STEP
                    }
                }
                if (!smooth) continue
                inside++
                val color = shown[y * SIZE + x]
                if ((0..2).any { abs(linear((color ushr (16 - 8 * it) and 0xFF) / 255f) - texel(x, y, it)) > TOLERANCE }) wrong++
            }
        }
        assertTrue(inside > SIZE * SIZE / 2, "Too little of the texture was compared")
        return wrong.toFloat() / inside
    }

    /** Base color is stored in sRGB, and baked maps are linear. */
    private fun linear(encoded: Float): Float = if (encoded <= 0.04045f) encoded / 12.92f else ((encoded + 0.055f) / 1.055f).pow(2.4f)
}
