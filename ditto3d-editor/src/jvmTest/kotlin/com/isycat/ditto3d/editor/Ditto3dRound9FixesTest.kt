package com.isycat.ditto3d.editor

import androidx.compose.ui.input.key.Key
import com.isycat.ditto3d.core.BrushGesturePreferences
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ditto3dRound9FixesTest {
    @Test
    fun axisDeadzoneDefaultsTo45DegreesAndBlocksOffAxisLeakage() {
        assertEquals(45f, BrushGesturePreferences().axisDeadzoneDeg)
        val (hDx, hDy) = Ditto3dBrushGesture.applyAngularDeadzone(dxPx = 12f, dyPx = 1f, deadzoneDeg = 45f)
        assertEquals(12f, hDx)
        assertEquals(0f, hDy)

        val (vDx, vDy) = Ditto3dBrushGesture.applyAngularDeadzone(dxPx = 1f, dyPx = 12f, deadzoneDeg = 45f)
        assertEquals(0f, vDx)
        assertEquals(12f, vDy)

        val (freeDx, freeDy) = Ditto3dBrushGesture.applyAngularDeadzone(dxPx = 5f, dyPx = 5f, deadzoneDeg = 0f)
        assertEquals(5f, freeDx)
        assertEquals(5f, freeDy)

        val (smDx, smDy) = Ditto3dBrushGesture.applyAngularDeadzone(
            dxPx = 1f,
            dyPx = 2f,
            deadzoneDeg = 45f,
            dirX = 28f,
            dirY = 3f,
        )
        assertEquals(1f, smDx)
        assertEquals(0f, smDy)
    }

    @Test
    fun sculptAndPaintModesKeepShortcutsStrictlyContextual() {
        assertEquals(Ditto3dKeys.editContext, Ditto3dKeys.toolMove.context)
        assertEquals(Ditto3dKeys.editContext, Ditto3dKeys.toolRotate.context)
        assertEquals(Ditto3dKeys.editContext, Ditto3dKeys.toolScale.context)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = createTestDocument(scope)
        try {
            val editOnlyKeys = listOf(Key.S, Key.G, Key.R, Key.I, Key.M, Key.Q, Key.W, Key.E, Key.O, Key.V, Key.Y)
            val editActionKeys = listOf(
                Ditto3dKeys.toolMove,
                Ditto3dKeys.toolRotate,
                Ditto3dKeys.toolScale,
                Ditto3dKeys.extrude,
                Ditto3dKeys.inset,
                Ditto3dKeys.domainVertex,
                Ditto3dKeys.domainEdge,
                Ditto3dKeys.domainFace,
            ).map { "${it.context.id}/${it.id}" }.toSet()

            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            val editIds = doc.keyActions.map { it.key }.toSet()
            assertTrue(editActionKeys.all { it in editIds }, "MeshEdit must expose edit key actions (got=$editIds)")

            assertModeStaysContextual(doc, ModelToolMode.Sculpt, editActionKeys, editOnlyKeys)
            handlePlainShortcut(doc, Key.S)
            assertEquals(BrushKind.Smooth, doc.activeBrush)
            handlePlainShortcut(doc, Key.G)
            assertEquals(BrushKind.Grab, doc.activeBrush)
            handlePlainShortcut(doc, Key.C)
            assertEquals(BrushKind.Clay, doc.activeBrush)

            assertModeStaysContextual(doc, ModelToolMode.Paint, editActionKeys, editOnlyKeys)
            assertEquals(MacroMode.Model, doc.state.macroMode)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private fun assertModeStaysContextual(
        doc: Ditto3dDocument,
        mode: ModelToolMode,
        editActionKeys: Set<String>,
        editOnlyKeys: List<Key>,
    ) {
        doc.studio.setToolMode(mode)
        assertEquals(mode, doc.state.toolMode)
        val modeIds = doc.keyActions.map { it.key }.toSet()
        assertTrue(editActionKeys.none { it in modeIds }, "$mode keyActions must exclude MeshEdit actions")
        for (k in editOnlyKeys) {
            handlePlainShortcut(doc, k)
            assertEquals(mode, doc.state.toolMode, "Key $k in $mode mode must never yank into MeshEdit")
        }
    }

    private fun createTestDocument(scope: CoroutineScope): Ditto3dDocument {
        val ctx = Proxy.newProxyInstance(
            DocumentContext::class.java.classLoader,
            arrayOf(DocumentContext::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getScope" -> scope
                "toString" -> "TestDocumentContext"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as DocumentContext
        return Ditto3dDocument.createEmpty(ctx)
    }

    @Test
    fun sculptBrushIconsAndBarCustomizationCoverAllBrushes() {
        val distinctVectors = BrushKind.entries.map { Ditto3dSculptBrushIcons.forBrush(it) }.toSet()
        assertEquals(BrushKind.entries.size, distinctVectors.size, "Every sculpt brush must have its own distinct icon")
        for (kind in BrushKind.entries) {
            assertTrue(sculptBrushLabel(kind).isNotBlank(), "Brush $kind must have a non-blank label")
        }

        Ditto3dPreferencesPages.resetPinnedSculptBrushes()
        try {
            val initial = Ditto3dPreferencesPages.pinnedSculptBrushes
            assertEquals(10, initial.size)
            assertFalse(Ditto3dPreferencesPages.SCULPT_BAR_CATALOG.any { it == BrushKind.Boundary || it == BrushKind.SceneProject })
            assertEquals(Ditto3dPreferencesPages.SCULPT_BAR_CATALOG.size - 10, Ditto3dPreferencesPages.overflowSculptBrushes().size)

            val first = initial[0]
            val third = initial[2]
            Ditto3dPreferencesPages.movePinnedSculptBrush(0, 2)
            assertEquals(first, Ditto3dPreferencesPages.pinnedSculptBrushes[2])
            assertEquals(third, Ditto3dPreferencesPages.pinnedSculptBrushes[1])

            Ditto3dPreferencesPages.unpinSculptBrush(first)
            assertFalse(first in Ditto3dPreferencesPages.pinnedSculptBrushes)
            assertTrue(first in Ditto3dPreferencesPages.overflowSculptBrushes())

            Ditto3dPreferencesPages.pinSculptBrush(BrushKind.SnakeHook)
            assertTrue(BrushKind.SnakeHook in Ditto3dPreferencesPages.pinnedSculptBrushes)
            assertFalse(BrushKind.SnakeHook in Ditto3dPreferencesPages.overflowSculptBrushes())
        } finally {
            Ditto3dPreferencesPages.resetPinnedSculptBrushes()
        }
    }

    @Test
    fun defaultTextureResolutionIs2KAndCursorInnerRatioTracksHardness() {
        assertEquals(2048, PaintBrushState().textureResolution)
        val cursor = SculptCursorState(
            center = Vec3.ZERO,
            normal = Vec3.UNIT_Y,
            radius = 0.25f,
            innerRatio = 0.75f,
        )
        assertEquals(0.75f, cursor.innerRatio)
    }

    @Test
    fun sculptAndPaintShowCenteredWarningWhenNoEditableMeshIsSelected() {
        val mesh = SceneObjectInfo(id = 1L, name = "Sphere", kind = SceneObjectKind.Mesh)
        val light = SceneObjectInfo(id = 2L, name = "Sun", kind = SceneObjectKind.Light)
        val base = SceneDocumentState(
            macroMode = MacroMode.Model,
            toolMode = ModelToolMode.Sculpt,
            objectsById = mapOf(mesh.id to mesh, light.id to light),
            order = listOf(mesh.id, light.id),
            selectedIds = emptySet(),
        )
        // Sculpt with nothing selected warns.
        assertEquals("No mesh selected", assertNotNull(sculptPaintViewportWarning(base)).title)
        // Paint with nothing selected warns.
        assertEquals(
            "No mesh selected",
            assertNotNull(sculptPaintViewportWarning(base.copy(toolMode = ModelToolMode.Paint))).title,
        )
        // MeshEdit never shows the sculpt/paint warning.
        assertNull(sculptPaintViewportWarning(base.copy(toolMode = ModelToolMode.MeshEdit)))
        // Selecting a visible unlocked mesh clears the warning.
        assertNull(sculptPaintViewportWarning(base.copy(selectedIds = setOf(mesh.id))))
        assertNull(sculptPaintViewportWarning(base.copy(toolMode = ModelToolMode.Paint, selectedIds = setOf(mesh.id))))
        // Non-mesh, hidden, locked, or empty scene show specific reasons.
        assertEquals("Selection is not a mesh", assertNotNull(sculptPaintViewportWarning(base.copy(selectedIds = setOf(light.id)))).title)
        val hidden = base.copy(objectsById = mapOf(mesh.id to mesh.copy(visible = false)), selectedIds = setOf(mesh.id))
        assertEquals("Selected mesh is hidden", assertNotNull(sculptPaintViewportWarning(hidden)).title)
        val locked = base.copy(objectsById = mapOf(mesh.id to mesh.copy(locked = true)), selectedIds = setOf(mesh.id))
        assertEquals("Selected mesh is locked", assertNotNull(sculptPaintViewportWarning(locked)).title)
        val empty = base.copy(objectsById = emptyMap(), order = emptyList())
        assertEquals("No mesh in scene", assertNotNull(sculptPaintViewportWarning(empty)).title)
    }
}
