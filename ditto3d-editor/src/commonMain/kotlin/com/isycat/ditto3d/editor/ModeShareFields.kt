package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.core.withBones
import com.isycat.ditto3d.core.withWireframe
import com.isycat.ditto3d.core.withWireframeSet
import com.isycat.ditto3d.i18n.Ditto3dStrings

private const val WHOLE = 100.0

/** How strong the wireframe over the model is in the mode in use, 0 where it is off. It is kept in Preferences, not with the scene. */
internal fun SceneDocumentState.wireframeShare(): Float = Ditto3dPreferencesPages.viewportPrefs.wireframe.of(macroMode, toolMode)

/** How strong the bones over the model are in the mode in use. At 0 they are neither worked out, drawn nor picked in the view. */
internal fun SceneDocumentState.bonesShare(): Float = Ditto3dPreferencesPages.viewportPrefs.bones.of(macroMode, toolMode)

/** How strong the wireframe over the model is in a mode. */
@Composable
internal fun WireframeField(macro: MacroMode, tool: ModelToolMode, modifier: Modifier = Modifier) = ModeShareField(
    name = Ditto3dStrings.viewWireframeOverlay(),
    share = Ditto3dPreferencesPages.viewportPrefs.wireframe.of(macro, tool),
    onLive = { withWireframe(macro, tool, it) },
    onSet = { withWireframeSet(macro, tool, it) },
    modifier = modifier,
)

/** How strong the bones over the model are in a mode. */
@Composable
internal fun BonesField(macro: MacroMode, tool: ModelToolMode, modifier: Modifier = Modifier) = ModeShareField(
    name = Ditto3dStrings.viewBones(),
    share = Ditto3dPreferencesPages.viewportPrefs.bones.of(macro, tool),
    onLive = { withBones(macro, tool, it) },
    onSet = { withBones(macro, tool, it) },
    modifier = modifier,
)

@Composable
private fun ModeShareField(
    name: String,
    share: Float,
    onLive: ViewportPreferencesState.(Float) -> ViewportPreferencesState,
    onSet: ViewportPreferencesState.(Float) -> ViewportPreferencesState,
    modifier: Modifier,
) {
    fun change(to: ViewportPreferencesState.(Float) -> ViewportPreferencesState): (Double) -> Unit = {
        Ditto3dPreferencesPages.viewportPrefs = Ditto3dPreferencesPages.viewportPrefs.to((it / WHOLE).toFloat())
    }
    NumberField(
        value = share * WHOLE,
        onSet = change(onSet),
        name = name,
        modifier = modifier,
        unit = Measure.Percent,
        onLive = change(onLive),
        limits = Limits(0.0, WHOLE),
        decimals = 0,
    )
}
