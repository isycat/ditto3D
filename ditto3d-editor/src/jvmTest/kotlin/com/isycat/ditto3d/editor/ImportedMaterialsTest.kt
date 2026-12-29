package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PenPoint
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val PICTURE = 64
private const val CLOSE = 0.02f
private const val VOXEL = 0.05f
private const val LEFT = 400f
private const val RIGHT = 600f
private const val MIDDLE = 500f
private const val STROKE = 40f
private const val RED = 0xFFFF0000.toInt()
private const val GREEN = 0xFF00FF00.toInt()

/** Tilted along U, as normal maps store it. */
private const val TILTED = 0xFFCC80E6.toInt()
private const val TILT = 76f
private const val TILT_TOLERANCE = 4f
private const val BYTE = 0xFF
private const val U_SHIFT = 16
private const val V_SHIFT = 8

/** Models that come with textures for each of their materials, or with normal maps. */
class ImportedMaterialsTest {
    private fun flat(argb: Int) = Texture2D(PICTURE, PICTURE, IntArray(PICTURE * PICTURE) { argb })

    private suspend fun boxes(doc: Ditto3dDocument, textures: List<PbrTextureSet>, sameUvs: Boolean): Long {
        val id = doc.sceneFiles.readSceneFile("fbx", twoMaterialBoxes(sameUvs)).meshes.single().id
        doc.texturesByMesh = mapOf(id to textures)
        return id
    }

    private fun materials(sameUvs: Boolean, scenario: suspend ArtistScene.() -> Unit) {
        val sets = listOf(RED, GREEN).map { PbrTextureSet(baseColor = flat(it)) }
        ArtistScene.paint({ boxes(it, sets, sameUvs) }) { scenario() }
    }

    private suspend fun ArtistScene.remesh() {
        doc.voxelRemesh(meshId, "Remesh", VOXEL, 0)
        settle()
    }

    /** Checks the color of the material there: the first one is on the left. */
    private suspend fun ArtistScene.assertColor(x: Float, wanted: Vec3) {
        val shown = colorAt(assertNotNull(surfaceAt(x, MIDDLE), "Nothing at $x"), doc.paintSet(meshId, if (x < MIDDLE) 0 else 1))
        val off = maxOf(abs(shown.x - wanted.x), abs(shown.y - wanted.y), abs(shown.z - wanted.z))
        assertTrue(off < CLOSE, "At $x: $shown instead of $wanted")
    }

    private suspend fun ArtistScene.assertBothMaterials() {
        assertColor(LEFT, Vec3(1f, 0f, 0f))
        assertColor(RIGHT, Vec3(0f, 1f, 0f))
    }

    private suspend fun ArtistScene.strokeOnTheRight() {
        brush { it.copy(baseR = 0f, baseB = 1f) }
        stroke(line(PenPoint(RIGHT, MIDDLE - STROKE), PenPoint(RIGHT, MIDDLE + STROKE), 8))
    }

    private fun ArtistScene.shown() = doc.texturesByMesh.getValue(meshId)

    private fun strokeAndRemesh(sameUvs: Boolean) = materials(sameUvs) {
        assertBothMaterials()
        strokeOnTheRight()
        assertEquals(2, shown().size)
        assertEquals(1, doc.activePaintSet?.slot, "The panel shows the layers of the material that was painted")
        assertColor(RIGHT, Vec3(0f, 0f, 1f))
        assertColor(LEFT, Vec3(1f, 0f, 0f))
        remesh()
        assertColor(RIGHT, Vec3(0f, 0f, 1f))
        assertColor(LEFT, Vec3(1f, 0f, 0f))
        repeat(2) { doc.undo.undo() }
        settle()
        assertBothMaterials()
    }

    @Test
    fun materialsSideBySideArePaintedByThemselves() = strokeAndRemesh(sameUvs = false)

    @Test
    fun materialsOnTheSamePlaceArePaintedByThemselves() = strokeAndRemesh(sameUvs = true)

    @Test
    fun materialsOnTheSamePlaceKeepTheirTexturesThroughARemesh() = materials(sameUvs = true) {
        remesh()
        assertEquals(2, shown().size)
        assertBothMaterials()
        val remeshed = pixels()
        doc.undo.undo()
        settle()
        assertBothMaterials()
        doc.undo.redo()
        settle()
        assertBothMaterials()
        assertEquals(0, differs(remeshed, pixels()))
    }

    @Test
    fun aGlbHasEveryMaterialWithItsOwnTextures() = materials(sameUvs = true) {
        val glb = doc.paint.exportPaintedGlb(meshId)
        assertEquals(listOf("Material 0" to RED, "Material 1" to GREEN), GlbContents(glb).baseColors())
        assertEquals(listOf("Material 0", "Material 1"), doc.sceneFiles.readSceneFile("glb", glb).meshes.single().materialNames)
    }

    @Test
    fun aPaintedGlbKeepsItsMaterialsApart() = materials(sameUvs = false) {
        strokeOnTheRight()
        val materials = GlbContents(doc.paint.exportPaintedGlb(meshId)).baseColors()
        assertEquals(listOf("Material 0", "Material 1"), materials.map { it.first })
    }

    @Test
    fun anImportedNormalMapStaysThroughStrokesAndARemesh() {
        val set = PbrTextureSet(baseColor = flat(RED), normal = flat(TILTED))
        ArtistScene.paint({ boxes(it, listOf(set), sameUvs = false) }) {
            assertTrue(tiltedShare() > 0.5f)
            strokeOnTheRight()
            assertTrue(tiltedShare() > 0.5f)
            val before = doc.state.objectById(meshId)?.triangleCount
            remesh()
            assertNotEquals(before, doc.state.objectById(meshId)?.triangleCount)
            assertTrue(tiltedShare() > 0.5f)
        }
    }

    /** How many of the texels that aren't flat lean as far as the imported normals, in whatever direction. */
    private suspend fun ArtistScene.tiltedShare(): Float {
        settle()
        val normals = assertNotNull(doc.paint.readStack(doc.paintSet(meshId)).second.normal).pixels
        val leans = normals.map { texel ->
            hypot((texel shr U_SHIFT and BYTE) - 127.5f, (texel shr V_SHIFT and BYTE) - 127.5f)
        }.filter { it > TILT_TOLERANCE }
        assertTrue(leans.isNotEmpty(), "Every normal is flat")
        return leans.count { abs(it - TILT) <= TILT_TOLERANCE }.toFloat() / leans.size
    }
}
