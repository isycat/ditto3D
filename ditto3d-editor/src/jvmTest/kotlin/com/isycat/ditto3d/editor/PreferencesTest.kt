package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModeShares
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.PressureCurve
import com.isycat.ditto3d.core.PressureCurvePreset
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.SavedPreferences
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.core.withWireframe
import com.isycat.ditto3d.core.withWireframeSet
import com.isycat.ditto3d.core.withWireframeToggled
import com.isycat.ditto3d.kernel.BrushKind
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PreferencesTest {
    @AfterTest
    fun putBack() {
        Ditto3dPreferencesPages.viewportPrefs = ViewportPreferencesState()
    }

    @Test
    fun preferencesComeBackAsTheyWereKept() {
        val saved = SavedPreferences(
            viewport = ViewportPreferencesState(orbitAbout = OrbitAbout.Cursor, lengthUnit = LengthUnit.Meters, gridOpacity = 0.4f)
                .withGrid(false),
            pen = PenTabletPreferences(radiusMinRatio = 0.4f, strengthCurve = PressureCurve.preset(PressureCurvePreset.Firm)),
            pinnedBrushes = listOf(BrushKind.Clay.name),
        ).let {
            it.copy(accessibility = it.accessibility.copy(actionBar = it.accessibility.actionBar.withRemoved(BasicQuickAction.Delete)))
        }
        assertEquals(saved, SavedPreferences.fromText(saved.toText()))
        assertNull(SavedPreferences.fromText("not what it was"))
        assertEquals(SavedPreferences(), SavedPreferences.fromText("""{"viewport":{"projection":"Gone"},"unknown":1}"""))
    }

    @Test
    fun eachModeKeepsAWireframeOfItsOwn() {
        val prefs = ViewportPreferencesState()
        assertEquals(1f, prefs.wireframe.of(MacroMode.Uv, ModelToolMode.MeshEdit))
        assertEquals(ModeShares(uv = 1f), prefs.wireframe, "Only UV mode shows it from the start")
        val set = prefs
            .withWireframeSet(MacroMode.Model, ModelToolMode.Sculpt, 0.3f)
            .withWireframeSet(MacroMode.Rig, ModelToolMode.Sculpt, 0.8f)
        val kept = checkNotNull(SavedPreferences.fromText(SavedPreferences(viewport = set).toText())).viewport
        assertEquals(ModeShares(sculpt = 0.3f, rig = 0.8f, uv = 1f), kept.wireframe)
    }

    @Test
    fun theWireframeComesBackAsStrongAsItWas() {
        fun ViewportPreferencesState.toggled() = withWireframeToggled(MacroMode.Model, ModelToolMode.Paint)
        fun ViewportPreferencesState.paint() = wireframe.of(MacroMode.Model, ModelToolMode.Paint)
        assertEquals(1f, ViewportPreferencesState().toggled().paint())
        val set = ViewportPreferencesState().withWireframeSet(MacroMode.Model, ModelToolMode.Paint, 0.4f)
        assertEquals(0f, set.toggled().paint())
        assertEquals(0.4f, set.toggled().toggled().paint())
        val dragged = set
            .withWireframe(MacroMode.Model, ModelToolMode.Paint, 0.01f)
            .withWireframeSet(MacroMode.Model, ModelToolMode.Paint, 0f)
        assertEquals(0.4f, dragged.toggled().paint(), "Not what a drag to 0% passed last")
    }

    @Test
    fun aWireframeKeptAsOnOrOffIsCarriedOver() {
        fun read(viewport: String) = checkNotNull(SavedPreferences.fromText("""{"viewport":{$viewport}}""")).viewport
        assertEquals(ModeShares.everywhere(1f), read(""""showWireframeOverlay":true""").wireframe)
        assertEquals(ModeShares(), read(""""showWireframeUv":false""").wireframe)
        assertEquals(ViewportPreferencesState(), read(""""showWireframeOverlay":false,"showWireframeUv":true"""))
    }

    @Test
    fun shiftZTurnsTheWireframeOfTheModeInUseOffAndOn() = ArtistScene.paint({ it.primitives.cube() }) {
        doc.view.toggleWireframeOverlay()
        assertEquals(1f, doc.state.wireframeShare())
        assertEquals(0f, doc.state.copy(toolMode = ModelToolMode.Sculpt).wireframeShare())
        doc.view.toggleWireframeOverlay()
        assertEquals(0f, doc.state.wireframeShare())
    }

    @Test
    fun theGridIsNotDrawnAtNoOpacityAndItsSwitchStays() = ArtistScene.paint({ it.primitives.cube() }) {
        fun request() = doc.buildViewportRenderRequest(320, 200)
        doc.view.toggleGrid()
        assertEquals(true, request().showGrid)
        assertEquals(0.2f, request().grid.line.alpha, 0.005f)
        Ditto3dPreferencesPages.viewportPrefs = ViewportPreferencesState(gridOpacity = 1f)
        assertEquals(1f, request().grid.axisX.alpha)
        Ditto3dPreferencesPages.viewportPrefs = ViewportPreferencesState(gridOpacity = 0f)
        assertEquals(false, request().showGrid)
        assertEquals(true, doc.state.viewportPrefs.showGridFor(doc.state.macroMode, doc.state.toolMode))
        doc.view.toggleGrid()
        Ditto3dPreferencesPages.viewportPrefs = ViewportPreferencesState(gridOpacity = 1f)
        assertEquals(false, request().showGrid, "Switched off stays off at any opacity")
    }

    @Test
    fun aBarThatWasKeptWithSimplifyHasRemesh() {
        assertEquals(BrushKind.Remesh, Ditto3dPreferencesPages.brushOnBar("Simplify"))
        assertEquals(BrushKind.Clay, Ditto3dPreferencesPages.brushOnBar("Clay"))
        assertNull(Ditto3dPreferencesPages.brushOnBar("Gone"))
    }

    @Test
    fun aSceneOpensAsPreferencesHaveIt() {
        Ditto3dPreferencesPages.viewportPrefs = ViewportPreferencesState(projection = ProjectionMode.Orthographic, orthoWhenFaceOn = true)
            .withGrid(false)
            .withMaterialShading(ShadingMode.MatCap)
        ArtistScene.paint({ it.primitives.cube() }) {
            val opened = Ditto3dDocument.createEmpty(doc.context)
            assertEquals(ProjectionMode.Orthographic, opened.camera.projection)
            assertEquals(true, opened.camera.orthoWhenFaceOn)
            val view = opened.state.viewportPrefs
            assertEquals(false, view.showGridFor(MacroMode.Model, ModelToolMode.MeshEdit))
            assertEquals(ShadingMode.MatCap, view.shadingFor(MacroMode.Model, ModelToolMode.Paint))
            assertEquals(ShadingMode.SculptClay, view.shadingFor(MacroMode.Model, ModelToolMode.Sculpt))
            opened.close()
        }
    }
}
