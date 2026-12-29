package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.UvSelectionBox
import com.isycat.ditto3d.kernel.bakeFromHighPoly
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.selectBox
import com.isycat.ditto3d.kernel.transformSelected
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val MAP_SIZE = 128
private const val FRAME_SIZE = 96
private const val MAX_DEGREES_OFF = 1.5
private const val SLOPE_X = 0.3f
private const val SLOPE_Z = 0.2f

/** A baked normal map has to show the high-poly normal in the viewport. */
class BakedNormalMapTest {
    @Test
    fun unwrappedUvsShowTheHighPolyNormal() = assertShowsHighPolyNormal(mirrored = false)

    @Test
    fun mirroredUvsShowTheHighPolyNormal() = assertShowsHighPolyNormal(mirrored = true)

    private fun assertShowsHighPolyNormal(mirrored: Boolean) = DittoScene.open().use { scene ->
        val lowId = scene.primitives.createSculptGrid(width = 2f, depth = 2f, cols = 2, rows = 2)
        scene.uv.smartProject(lowId, angleLimitRad = 0.65f, margin = 0.02f)
        if (mirrored) {
            scene.uv.selectBox(lowId, SelectionDomain.Face, UvSelectionBox(0f, 0f, 1f, 1f))
            assertTrue(scene.uv.transformSelected(lowId, scaleU = -1f) > 0, "no UVs were mirrored")
        }
        val highId = createSlope(scene)
        val textures = scene.studio.createMaterialStack(MAP_SIZE, MAP_SIZE).use { stack ->
            stack.addFillLayer(0.7f, 0.7f, 0.7f, metallic = 0f, roughness = 0.5f)
            val baked = stack.bakeFromHighPoly(
                BakeHighPolyParams(lowId, highId, cageExtrusion = 0.8f, mapMask = BakeMapFlags.TANGENT_NORMAL),
            )
            assertEquals(1, baked)
            packTextures { targets -> assertNotNull(stack.packDirtyPbr(targets, MAP_SIZE * MAP_SIZE, fullRepack = true)) }
        }
        val request = ViewportRenderRequest(
            width = FRAME_SIZE,
            height = FRAME_SIZE,
            camera = OrbitCamera(yawRad = 0.4f, pitchRad = 1.1f, distance = 2.5f),
            meshes = listOf(
                RenderMeshInput(lowId, scene.surface.syncSurfaceRenderView(lowId), selected = false, materialTextures = listOf(textures)),
            ),
            shading = ShadingMode.StudioPbr,
            showGrid = false,
            channelSolo = PbrChannelSolo.Normal,
        )
        val pixels = IntArray(FRAME_SIZE * FRAME_SIZE)
        VulkanViewportRenderer(scene).use { it.frame(request).readPixels(pixels) }
        val shown = pixels[(FRAME_SIZE / 2 - 9) * FRAME_SIZE + FRAME_SIZE / 2 + 7]
        val off = degreesOff(shown)
        assertTrue(off < MAX_DEGREES_OFF, "$off degrees off, shown ${shown.toUInt().toString(16)}")
    }

    /** One flat quad, `y = SLOPE_X * x + SLOPE_Z * z`, wider than the grid below it. */
    private fun createSlope(scene: DittoScene): Long {
        fun corner(x: Float, z: Float) = listOf(x, SLOPE_X * x + SLOPE_Z * z, z)
        val positions = (corner(-2f, -2f) + corner(-2f, 2f) + corner(2f, 2f) + corner(2f, -2f)).toFloatArray()
        return scene.primitives.ingestCadTessellation(1L, positions, null, intArrayOf(0, 1, 2, 0, 2, 3), intArrayOf(0, 0))
    }

    private fun degreesOff(argb: Int): Double {
        val n = listOf(16, 8, 0).map { shift -> ((argb ushr shift) and 0xFF) / 127.5 - 1.0 }
        val dot = -SLOPE_X * n[0] + n[1] - SLOPE_Z * n[2]
        val lengths = sqrt(n.sumOf { it * it }) * sqrt(1.0 + SLOPE_X * SLOPE_X + SLOPE_Z * SLOPE_Z)
        return acos((dot / lengths).coerceIn(-1.0, 1.0)) * 180.0 / PI
    }

    private fun packTextures(pack: (DirtyPbrPackTargets) -> Unit): PbrTextureSet = Arena.ofConfined().use { arena ->
        val count = (MAP_SIZE * MAP_SIZE).toLong()
        val (base, aorm, normal, emissive) = List(4) { arena.allocate(ValueLayout.JAVA_INT, count) }
        pack(DirtyPbrPackTargets(base, aorm, normal, emissive, arena.allocate(ValueLayout.JAVA_INT, 4L)))
        fun texture(segment: MemorySegment) = Texture2D(MAP_SIZE, MAP_SIZE, segment.toArray(ValueLayout.JAVA_INT))
        PbrTextureSet(texture(base), texture(aorm), texture(emissive), texture(normal))
    }
}
