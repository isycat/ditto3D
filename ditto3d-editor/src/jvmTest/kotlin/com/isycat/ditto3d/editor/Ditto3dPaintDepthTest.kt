package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.AnchorMaskChannel
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PaintColorDepth
import com.isycat.ditto3d.core.PaintColorSpace
import com.isycat.ditto3d.core.PaintStencilPattern
import com.isycat.ditto3d.kernel.AnchorMaskRefParams
import com.isycat.ditto3d.kernel.CloneDab3dParams
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.StencilDab3dParams
import com.isycat.ditto3d.kernel.addAnchorMaskRef
import com.isycat.ditto3d.kernel.addGroupLayer
import com.isycat.ditto3d.kernel.importMaterialX
import com.isycat.ditto3d.kernel.layerHierarchyAt
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.moveLayerIntoGroup
import com.isycat.ditto3d.kernel.paint3dClone
import com.isycat.ditto3d.kernel.paint3dStencil
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.setAnchorName
import com.isycat.ditto3d.kernel.setChannelOverride
import com.isycat.ditto3d.kernel.setColorFormat
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TEST_STACK_RES = 64
private const val TEST_UDIM_COLS = 2
private const val TEST_RADIUS = 0.6f
private const val TEST_OFFSET = 0.4f
private const val TEST_CH_MASK = 0x1F
private const val TEST_OPACITY = 0.75f

class Ditto3dPaintDepthTest {
    @Test
    fun cloneAndStencilWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val meshId = actor.cube(size = 2.0f)
            actor.runOnKernel { scene ->
                scene.uv.smartProject(meshId, angleLimitRad = 0.95f, margin = 0.02f)
                val stack = scene.studio.createMaterialStackUdim(TEST_STACK_RES, TEST_STACK_RES, 1, 1)
                try {
                    stack.addFillLayer(0.2f, 0.35f, 0.75f, 0.1f, 0.45f)
                    val paintId = stack.addPaintLayer()
                    assertStencilAndClone(stack, meshId, paintId)
                } finally {
                    stack.close()
                }
            }
        } finally {
            actor.close()
        }
    }

    @Test
    fun groupsAnchorsChannelBlendHdrUdimAndMtlxImportWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val meshId = actor.cube(size = 2.0f)
            actor.runOnKernel { scene ->
                scene.uv.smartProject(meshId, angleLimitRad = 0.95f, margin = 0.02f)
                val stack = scene.studio.createMaterialStackUdim(TEST_STACK_RES, TEST_STACK_RES, 1, 1)
                try {
                    val baseId = stack.addFillLayer(0.2f, 0.35f, 0.75f, 0.1f, 0.45f)
                    val paintId = stack.addPaintLayer()
                    assertGroupsAnchorsAndBlend(stack, baseId, paintId)
                    assertHdrUdimAndMtlx(scene, stack, meshId)
                } finally {
                    stack.close()
                }
            }
        } finally {
            actor.close()
        }
    }

    private fun assertStencilAndClone(stack: DittoSceneMaterialStack, meshId: Long, paintId: Int) {
        val dab = PaintDab3dParams(
            layerId = paintId, cx = 0f, cy = 1f, cz = 0f, channelMask = TEST_CH_MASK,
            r = 0.95f, g = 0.25f, b = 0.15f, a = 1f, metallic = 0.85f, roughness = 0.2f,
            height = 0.8f, radius = TEST_RADIUS, strength = 1f, falloff = FalloffCurve.Constant,
        )
        val stencilHits = stack.paint3dStencil(
            meshId,
            StencilDab3dParams(
                dab = dab, rightX = 1f, rightY = 0f, rightZ = 0f, upX = 0f, upY = 0f, upZ = 1f,
                stencilScale = 0.5f, patternCode = PaintStencilPattern.Checker.code,
            ),
        )
        assertTrue(stencilHits > 0, "2D stencil dab must stamp pixels onto mesh")
        val cloneHits = stack.paint3dClone(
            meshId,
            CloneDab3dParams(
                layerId = paintId, srcX = 0f, srcY = 1f, srcZ = 0f,
                dstX = TEST_OFFSET, dstY = 1f, dstZ = TEST_OFFSET, radius = TEST_RADIUS, strength = 1f,
            ),
        )
        assertTrue(cloneHits > 0, "Clone stamp dab must transfer PBR pixels")
    }

    private fun assertGroupsAnchorsAndBlend(stack: DittoSceneMaterialStack, baseId: Int, paintId: Int) {
        val groupId = stack.addGroupLayer("Details", passThrough = true)
        assertTrue(groupId > 0)
        assertTrue(stack.moveLayerIntoGroup(paintId, groupId))
        val layers = stack.listLayers()
        val paintIdx = layers.indexOfFirst { it.id == paintId }
        val hier = stack.layerHierarchyAt(paintIdx)
        assertEquals(1, hier.depth)
        assertEquals(groupId, hier.parentGroupId)
        assertTrue(stack.setAnchorName(baseId, "BaseMat"))
        val baseIdx = layers.indexOfFirst { it.id == baseId }
        assertEquals("BaseMat", stack.layerHierarchyAt(baseIdx).anchorName)
        assertTrue(stack.addAnchorMaskRef(AnchorMaskRefParams(paintId, "BaseMat", AnchorMaskChannel.BaseColor.code)))
        assertTrue(stack.setChannelOverride(paintId, 0, enabled = true, blendMode = PaintBlendMode.Multiply.code, opacity = TEST_OPACITY))
    }

    private fun assertHdrUdimAndMtlx(scene: DittoScene, stack: DittoSceneMaterialStack, meshId: Long) {
        assertTrue(stack.setColorFormat(PaintColorDepth.Bit16.code, PaintColorSpace.AcesCg.code, hdrUnclamped = true))
        stack.evaluateDirty()
        stack.reprojectStrokes(ReprojectStrokesParams(meshId, TEST_STACK_RES, TEST_STACK_RES, TEST_UDIM_COLS, 1))
        assertEquals(TEST_UDIM_COLS, stack.udimCols)
        assertEquals(TEST_STACK_RES * TEST_UDIM_COLS, stack.width)
        val document = checkNotNull(materialXFile(scene.interchange.exportMaterialFile(meshId, listOf(stack), "GoldCoat", "", 0)))
        val xml = document.bytes.decodeToString()
        assertTrue(xml.contains("<open_pbr_surface"))
        assertTrue(xml.contains("_base_color.&lt;UDIM&gt;.png"), xml)
        val texture = checkNotNull(materialXFile(scene.interchange.exportMaterialFile(meshId, listOf(stack), "GoldCoat", "", 1)))
        assertTrue(texture.path.endsWith("_base_color.1001.png"), texture.path)
        val importedId = stack.importMaterialX(readMaterialXFill(xml).xml)
        assertTrue(importedId > 0)
        assertTrue(stack.listLayers().any { it.id == importedId })
    }
}
