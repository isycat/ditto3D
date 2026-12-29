package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import com.isycat.ditto3d.core.AccessibilityPreferencesState
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.CHANNEL_ID_EMISSIVE
import com.isycat.ditto3d.core.ChannelColorSpace
import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.core.ProjectSettingsState
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.core.defaultBrushPresets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import com.isycat.ditto3d.viewport.VulkanViewportRenderer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Ditto3dRound7UxAndBloomTest {

    @Test
    fun projectSettingsManagesBuiltInAndCustomChannelsCleanly() {
        val base = ProjectSettingsState()
        assertEquals(6, base.channels.size)
        assertTrue(base.customChannels().isEmpty())

        val added = base.withAddedCustomChannel("Subsurface", ChannelDataFormat.L16F, 0.25f)
        assertEquals(7, added.channels.size)
        assertEquals(listOf("Subsurface"), added.customChannels().map { it.name })

        val updated = added.withUpdatedChannel(CHANNEL_ID_EMISSIVE) {
            it.copy(format = ChannelDataFormat.Rgb32F, colorSpace = ChannelColorSpace.Linear, defaultValue = 0.1f)
        }
        val em = updated.channelById(CHANNEL_ID_EMISSIVE)
        assertNotNull(em)
        assertEquals(ChannelDataFormat.Rgb32F, em.format)
        assertEquals(0.1f, em.defaultValue)

        // Removing custom channel works; built-in channels cannot be removed.
        val removed = updated.withRemovedCustomChannel("Subsurface").withRemovedCustomChannel("Base Color")
        assertTrue(removed.customChannels().isEmpty())
        assertEquals(6, removed.channels.size)
    }

    @Test
    fun unifiedBrushPresetsPreserveMaterialRefParticleModeAndZeroDefaultLazyMouse() {
        val sculptDefault = BrushPreferencesState()
        assertEquals(0f, sculptDefault.lazyMouseSmoothing)
        assertFalse(sculptDefault.lazyMouse)

        val paintDefault = PaintBrushState()
        assertEquals(0f, paintDefault.lazySmoothing)
        assertFalse(paintDefault.lazyMouse)
        assertEquals(BrushEmissionMode.Standard, paintDefault.emissionMode)

        val presets = defaultBrushPresets()
        assertTrue(presets.any { it.emissionMode == BrushEmissionMode.Particle })

        val custom = BrushPreset.fromBrushState(
            name = "Lava Leaks",
            state = paintDefault.copy(
                emissionMode = BrushEmissionMode.Particle,
                particleKind = ParticleBrushKind.Leaks,
                materialPresetName = "Molten Magma",
                lazySmoothing = 0.4f,
                sizeJitter = 0.3f,
                paintEmissive = true,
            ),
        )
        val applied = custom.applyTo(PaintBrushState())
        assertEquals(PaintToolKind.Brush, applied.tool)
        assertEquals(BrushEmissionMode.Particle, applied.emissionMode)
        assertEquals(ParticleBrushKind.Leaks, applied.particleKind)
        assertEquals("Molten Magma", applied.materialPresetName)
        assertTrue(applied.lazyMouse)
        assertEquals(0.4f, applied.lazySmoothing)
        assertEquals(0.3f, applied.sizeJitter)
        assertTrue(applied.paintEmissive)

        // Per-mode grid defaults: ON for Edit & Rig, OFF for Sculpt & Paint, toggled independently.
        val vp = ViewportPreferencesState()
        assertTrue(vp.showGridFor(MacroMode.Model, ModelToolMode.MeshEdit))
        assertFalse(vp.showGridFor(MacroMode.Model, ModelToolMode.Sculpt))
        assertFalse(vp.showGridFor(MacroMode.Model, ModelToolMode.Paint))
        assertTrue(vp.showGridFor(MacroMode.Rig, ModelToolMode.MeshEdit))
        val toggledSculpt = vp.withGridToggled(MacroMode.Model, ModelToolMode.Sculpt)
        assertTrue(toggledSculpt.showGridFor(MacroMode.Model, ModelToolMode.Sculpt))
        assertFalse(toggledSculpt.showGridFor(MacroMode.Model, ModelToolMode.Paint))

        // The light behind the model is on in Sculpt and Paint, and follows Preferences elsewhere until it is toggled there.
        val edit = ModelToolMode.MeshEdit
        assertTrue(vp.showBackgroundFor(MacroMode.Model, ModelToolMode.Sculpt, preferred = false))
        assertTrue(vp.showBackgroundFor(MacroMode.Model, ModelToolMode.Paint, preferred = false))
        assertFalse(vp.showBackgroundFor(MacroMode.Model, edit, preferred = false))
        assertTrue(vp.showBackgroundFor(MacroMode.Rig, edit, preferred = true))
        val toggledEdit = vp.withBackgroundToggled(MacroMode.Model, edit, preferred = false)
        assertTrue(toggledEdit.showBackgroundFor(MacroMode.Model, edit, preferred = false))
        assertFalse(vp.withBackgroundToggled(MacroMode.Model, ModelToolMode.Paint, false).showBackgroundPaint)

        // Accessibility basic actions default OFF for both Action Bar and Right-Click Menu, customizable independently.
        val acc = AccessibilityPreferencesState()
        for (action in BasicQuickAction.entries) {
            assertFalse(acc.actionBar.isEnabled(action))
            assertFalse(acc.contextMenu.isEnabled(action))
        }
        val barOnlyDelete = acc.copy(actionBar = acc.actionBar.withToggled(BasicQuickAction.Delete, true))
        assertTrue(barOnlyDelete.actionBar.isEnabled(BasicQuickAction.Delete))
        assertFalse(barOnlyDelete.contextMenu.isEnabled(BasicQuickAction.Delete))
    }

    @Test
    fun subSelectionCentroidTracksSelectedFaceEdgeAndVertexNotMeshOrigin() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(size = 2.0f)
            scene.setMode(cubeId, MeshMode.Edit)
            val baseState = SceneDocumentState().withAddedObject(SceneObjectInfo(id = cubeId, name = "Cube"), select = true)

            // Face 0 on a 2x2x2 cube centered at (0,0,0) has centroid at +/-1 on one axis (length ~ 1.0, never 0).
            scene.edit.clearSelection(cubeId, SelectionDomain.Face)
            scene.edit.setSelected(cubeId, SelectionDomain.Face, 0, true)
            val faceSync = syncRenderMeshInputs(scene, baseState.copy(editContext = EditContext.Face), emptyMap(), inSubEdit = true)
            val faceCent = faceSync.subCentroid
            assertNotNull(faceCent, "Expected face selection centroid")
            assertTrue(faceCent.length() > 0.5f, "Face centroid should be on face (+/-1), not mesh center: $faceCent")

            // Edge 0 centroid lies on an edge midpoint (~sqrt(2) from origin).
            scene.edit.clearSelection(cubeId, SelectionDomain.Face)
            scene.edit.setSelected(cubeId, SelectionDomain.Edge, 0, true)
            val edgeSync = syncRenderMeshInputs(scene, baseState.copy(editContext = EditContext.Edge), emptyMap(), inSubEdit = true)
            val edgeCent = edgeSync.subCentroid
            assertNotNull(edgeCent, "Expected edge selection centroid")
            assertTrue(edgeCent.length() > 0.5f, "Edge centroid should be on edge, not mesh center: $edgeCent")

            // Vertex 0 centroid lies on a cube corner (~sqrt(3) from origin).
            scene.edit.clearSelection(cubeId, SelectionDomain.Edge)
            scene.edit.setSelected(cubeId, SelectionDomain.Vertex, 0, true)
            val vertSync = syncRenderMeshInputs(scene, baseState.copy(editContext = EditContext.Vertex), emptyMap(), inSubEdit = true)
            val vertCent = vertSync.subCentroid
            assertNotNull(vertCent, "Expected vertex selection centroid")
            assertTrue(vertCent.length() > 0.8f, "Vertex centroid should be at corner, not mesh center: $vertCent")
        }
    }

    @Test
    fun gpuEmissiveBloomCreatesVisibleOpticalHaloWhenEnabled() {
        val haloBrightened = renderBloomHaloCount()
        assertTrue(haloBrightened > 40, "Expected emissive bloom halo on background pixels, got $haloBrightened")
    }

    private fun renderBloomHaloCount(): Int {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube()
            val view = scene.surface.syncSurfaceRenderView(cubeId)
            val baseTex = Texture2D(8, 8, IntArray(64) { 0xFF141418.toInt() })
            val aormTex = Texture2D(8, 8, IntArray(64) { 0xFFFFEE00.toInt() })
            val emTex = Texture2D(8, 8, IntArray(64) { 0xFFFFCC33.toInt() })
            val meshInput = RenderMeshInput(
                id = cubeId,
                surfaceView = view,
                selected = false,
                materialTextures = listOf(PbrTextureSet(baseColor = baseTex, aorm = aormTex, emissive = emTex)),
            )
            val cam = OrbitCamera(target = Vec3.ZERO, distance = 5.0f, yawRad = 0f, pitchRad = 0f)
            val baseReq = ViewportRenderRequest(
                width = 160,
                height = 160,
                camera = cam,
                meshes = listOf(meshInput),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
                bloom = false,
            )
            VulkanViewportRenderer(scene).use { gpu ->
                val noBloom = gpu.frame(baseReq).toPixelMap()
                val withBloom = gpu.frame(baseReq.copy(bloom = true)).toPixelMap()
                return countBrightenedHaloPixels(noBloom, withBloom)
            }
        }
    }

    private fun countBrightenedHaloPixels(noBloom: PixelMap, withBloom: PixelMap): Int {
        var count = 0
        for (y in 0 until noBloom.height) {
            for (x in 0 until noBloom.width) {
                val r0 = noBloom[x, y].red
                val r1 = withBloom[x, y].red
                if (r0 < 0.16f && r1 - r0 >= 0.05f) count++
            }
        }
        return count
    }
}
