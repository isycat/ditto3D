package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.viewport.GridStyle
import com.isycat.ditto3d.viewport.gridStyle

/** Whether the ground grid is drawn at all: it is switched on in the mode in use, and not at 0% in Preferences. */
internal fun SceneEditorDocument.drawsGrid(state: SceneDocumentState): Boolean =
    Ditto3dPreferencesPages.viewportPrefs.gridOpacity > 0f && state.viewportPrefs.showGridFor(state.macroMode, state.toolMode)

/** How the ground grid is drawn on this screen, as strong as Preferences says. */
internal fun SceneEditorDocument.gridStyle(): GridStyle = gridStyle(Ditto3dPreferencesPages.viewportPrefs.gridOpacity, viewportDensity)
