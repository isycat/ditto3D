package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DirtyTilePackArgs
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.NativePbrMapBuffers
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.packDirtyPbrTiles
import com.isycat.ditto3d.kernel.paint3dMaterialRibbon
import com.isycat.ditto3d.kernel.setBrushMaterialMaps
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatRegistry
import kotlinx.coroutines.runBlocking
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import kotlin.test.Test
import kotlin.test.assertTrue

private const val STACK_RES = 128
private const val STAMP_SIZE = 64
private const val CH_MASK_PBR = 0x0F
private const val DEFAULT_BASE_ARGB = 0xFFB8B8BF.toInt()
private const val DEFAULT_AORM_ARGB = 0x80FF7A00.toInt()
private const val DEFAULT_EMISSIVE_ARGB = 0xFF000000.toInt()

class Ditto3dCachedBrushStampTest {
    @Test
    fun brushedCopperCachedStampPaintsMultipleDabsWithoutReuploadingMaps() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val meshId = actor.cube(size = 2.0f)
            actor.runOnKernel { scene ->
                scene.uv.smartProject(meshId, angleLimitRad = 0.95f, margin = 0.02f)
                val stack = scene.studio.createMaterialStackUdim(STACK_RES, STACK_RES, 1, 1)
                try {
                    stack.addFillLayer(0.2f, 0.3f, 0.55f, 0.0f, 0.65f)
                    val paintId = stack.addPaintLayer()
                    Arena.ofConfined().use { arena ->
                        verifyCachedStampFlow(arena, stack, meshId, paintId)
                    }
                } finally {
                    stack.close()
                }
            }
        } finally {
            actor.close()
        }
    }

    private fun verifyCachedStampFlow(arena: Arena, stack: DittoSceneMaterialStack, meshId: Long, paintId: Int) {
        val baseDab = PaintDab3dParams(
            layerId = paintId,
            cx = 0f,
            cy = 1f,
            cz = 0f,
            channelMask = CH_MASK_PBR,
            r = 1f,
            g = 1f,
            b = 1f,
            a = 1f,
            metallic = 0f,
            roughness = 0.5f,
            height = 0.5f,
            radius = 0.45f,
            strength = 1f,
            falloff = FalloffCurve.Constant,
        )
        verifyBrushedCopperCachedDabs(arena, stack, meshId, baseDab)
        verifyClearedStampSolidPaint(arena, stack, meshId, baseDab)
    }

    private fun verifyBrushedCopperCachedDabs(arena: Arena, stack: DittoSceneMaterialStack, meshId: Long, baseDab: PaintDab3dParams) {
        val copper = DittoMatEvaluator.evaluate(checkNotNull(DittoMatRegistry.findByName("Brushed Copper")), size = STAMP_SIZE)
        val buffers = NativePbrMapBuffers(
            width = STAMP_SIZE,
            height = STAMP_SIZE,
            baseArgb = allocPixelsFlippedY(arena, copper.baseColor?.pixels, STAMP_SIZE, DEFAULT_BASE_ARGB),
            aormArgb = allocPixelsFlippedY(arena, copper.aorm?.pixels, STAMP_SIZE, DEFAULT_AORM_ARGB),
            emissiveArgb = allocPixelsFlippedY(arena, copper.emissive?.pixels, STAMP_SIZE, DEFAULT_EMISSIVE_ARGB),
        )
        assertTrue(stack.setBrushMaterialMaps(buffers), "setBrushMaterialMaps must accept Brushed Copper buffers")
        val dab1Pts = allocRibbonPoints(arena, floatArrayOf(0.0f, 1.0f, 0.0f, 0.25f, 1.0f, 0.1f))
        val dab2Pts = allocRibbonPoints(arena, floatArrayOf(0.25f, 1.0f, 0.1f, 0.45f, 1.0f, 0.25f))
        val copperParams = MaterialDab3dParams(dab = baseDab, tiling = 2.0f, maps = null, useCachedStamp = true)
        val hits1 = stack.paint3dMaterialRibbon(meshId, dab1Pts, 2, copperParams)
        val hits2 = stack.paint3dMaterialRibbon(meshId, dab2Pts, 2, copperParams)
        assertTrue(hits1 > 0 && hits2 > 0, "Cached Brushed Copper stamp must paint on both dabs: hits1=$hits1 hits2=$hits2")

        val (baseAfterCopper, aormAfterCopper) = packAllArgb(arena, stack)
        val warmCopperMetallicCount = baseAfterCopper.indices.count { i ->
            val r = (baseAfterCopper[i] ushr 16) and 0xFF
            val b = baseAfterCopper[i] and 0xFF
            val metallic = aormAfterCopper[i] and 0xFF
            r > b + 40 && metallic > 150
        }
        val maxMetallic = aormAfterCopper.maxOfOrNull { it and 0xFF } ?: 0
        val maxRbDiff = baseAfterCopper.maxOfOrNull { ((it ushr 16) and 0xFF) - (it and 0xFF) } ?: 0
        val srcMaxMetallic = copper.aorm?.pixels?.maxOfOrNull { it and 0xFF } ?: -1
        val srcMaxRbDiff = copper.baseColor?.pixels?.maxOfOrNull { ((it ushr 16) and 0xFF) - (it and 0xFF) } ?: -1
        assertTrue(
            warmCopperMetallicCount > 20,
            "Expected Brushed Copper warm metallic texels via cached stamp, found $warmCopperMetallicCount " +
                "(maxMt=$maxMetallic maxRb=$maxRbDiff srcMaxMt=$srcMaxMetallic srcMaxRb=$srcMaxRbDiff hits=$hits1/$hits2)",
        )
    }

    private fun verifyClearedStampSolidPaint(arena: Arena, stack: DittoSceneMaterialStack, meshId: Long, baseDab: PaintDab3dParams) {
        assertTrue(stack.setBrushMaterialMaps(null), "Clearing cached brush stamp must succeed")
        val dab3Pts = allocRibbonPoints(arena, floatArrayOf(-0.45f, 1.0f, -0.35f))
        val solidGreenParams = MaterialDab3dParams(
            dab = baseDab.copy(r = 0.1f, g = 0.95f, b = 0.15f, metallic = 0f, radius = 0.4f),
            maps = null,
            useCachedStamp = false,
        )
        val hits3 = stack.paint3dMaterialRibbon(meshId, dab3Pts, 1, solidGreenParams)
        assertTrue(hits3 > 0, "Solid paint after clearing cached stamp must hit texels")
        val (baseAfterGreen, _) = packAllArgb(arena, stack)
        val greenCount = baseAfterGreen.count { px ->
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            g > r + 40 && g > b + 40
        }
        assertTrue(greenCount > 10, "Expected solid green texels after clearing stamp, found $greenCount")
    }

    private fun allocRibbonPoints(arena: Arena, coords: FloatArray): MemorySegment {
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, coords.size.toLong())
        MemorySegment.copy(coords, 0, seg, ValueLayout.JAVA_FLOAT, 0L, coords.size)
        return seg
    }

    private fun allocPixelsFlippedY(arena: Arena, pixels: IntArray?, size: Int, fallback: Int): MemorySegment {
        val count = size * size
        val seg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
        if (pixels != null && pixels.size >= count) {
            for (y in 0 until size) {
                MemorySegment.copy(pixels, (size - 1 - y) * size, seg, ValueLayout.JAVA_INT, (y * size).toLong() * 4L, size)
            }
        } else {
            for (i in 0 until count) seg.setAtIndex(ValueLayout.JAVA_INT, i.toLong(), fallback)
        }
        return seg
    }

    private fun packAllArgb(arena: Arena, stack: DittoSceneMaterialStack): Pair<IntArray, IntArray> {
        val count = stack.width * stack.height
        val baseSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
        val aormSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
        val nrmSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
        val emSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
        val rectSeg = arena.allocate(ValueLayout.JAVA_INT, 4L)
        val rectsSeg = arena.allocate(ValueLayout.JAVA_INT, 64L * 4L)
        val chSeg = arena.allocate(ValueLayout.JAVA_INT, 1L)
        val packed = stack.packDirtyPbrTiles(
            DirtyTilePackArgs(
                targets = DirtyPbrPackTargets(baseSeg, aormSeg, nrmSeg, emSeg, rectSeg),
                rectsSeg = rectsSeg,
                maxRects = 64,
                channelMaskSeg = chSeg,
                pixelCap = count,
                fullRepack = true,
            ),
        )
        assertTrue(packed.rectCount > 0, "Expected packed tiles after material paint")
        return baseSeg.toArray(ValueLayout.JAVA_INT) to aormSeg.toArray(ValueLayout.JAVA_INT)
    }
}
