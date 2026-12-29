package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.BarFill
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.viewport.Ditto3dTheme
import toolkit.appshell.InterfaceSettings
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the project settings tab changes, and the buttons for a selection. */
class ProjectSettingsTest {
    @AfterTest
    fun forgetInterfaceSettings() {
        Ditto3dHostHooks.interfaceSettings = null
    }

    @Test
    fun projectSettingsAreSavedWithTheProject() = ArtistScene.paint({ it.primitives.cube() }) {
        doc.updateProjectSettings { settings ->
            settings.copy(normalMapFormat = NormalMapFormat.DirectX, lengthUnitOverride = LengthUnit.Millimeters)
                .withAddedCustomChannel("Wear")
        }
        settle()
        assertTrue(doc.dirty, "Settings of the project are changes to save")
        val saved = doc.projectBytes()
        val wanted = doc.state.projectSettings
        val reopened = Ditto3dDocument.createEmpty(doc.context)
        reopened.loadProjectBytes(saved)
        assertEquals(wanted, reopened.state.projectSettings)
        reopened.close()
    }

    @Test
    fun settingAProjectSettingToWhatItIsChangesNothing() = ArtistScene.paint({ it.primitives.cube() }) {
        val before = doc.state
        doc.updateProjectSettings { it.copy() }
        assertEquals(before, doc.state)
    }

    @Test
    fun isolatingHidesTheRestAndThenShowsItAgain() = ArtistScene.paint({ it.primitives.cube() }) {
        val other = doc.primitives.sphere()
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(other, "Other"), select = false)
        doc.selectObject(meshId)
        fun shown() = doc.state.order.filter { doc.state.objectById(it)?.visible == true }.toSet()
        val all = shown()

        doc.toggleIsolation()
        settle()
        assertEquals(setOf(meshId), shown())
        assertTrue(doc.isIsolating)

        doc.toggleIsolation()
        settle()
        assertEquals(all, shown())
        assertFalse(doc.isIsolating)
    }

    @Test
    fun theFullBarHoldsWhatASelectionCanDoAndDeleteLastInRed() = ArtistScene.paint({ it.primitives.cube() }) {
        assertFalse(barHoldsSelectionTools, "A bar holds its tools alone until asked otherwise")
        Ditto3dHostHooks.interfaceSettings = InterfaceSettings(null).apply { chooseActionBar(BarFill.Clicky) }
        assertTrue(barHoldsSelectionTools)
        val red = Ditto3dTheme.colors.error
        val tools = selectionTools(doc, red)
        assertEquals(listOf("Hide", "Isolate", "Frame selection", "Duplicate", "Delete"), tools.map { it.name })
        assertEquals(listOf("Delete"), tools.filter { it.color == red }.map { it.name })
    }
}
