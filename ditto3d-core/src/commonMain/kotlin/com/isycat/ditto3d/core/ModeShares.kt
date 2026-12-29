package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable

/** A share from 0 to 1 that each mode has of its own. */
@Serializable
data class ModeShares(
    val edit: Float = 0f,
    val sculpt: Float = 0f,
    val paint: Float = 0f,
    val uv: Float = 0f,
    val rig: Float = 0f,
    val nodes: Float = 0f,
) {
    fun of(macro: MacroMode, tool: ModelToolMode): Float = when (macro) {
        MacroMode.Uv -> uv
        MacroMode.Rig -> rig
        MacroMode.Nodes -> nodes
        MacroMode.Model -> when (tool) {
            ModelToolMode.MeshEdit -> edit
            ModelToolMode.Sculpt -> sculpt
            ModelToolMode.Paint -> paint
        }
    }

    fun with(macro: MacroMode, tool: ModelToolMode, share: Float): ModeShares {
        val kept = share.coerceIn(0f, 1f)
        return when (macro) {
            MacroMode.Uv -> copy(uv = kept)
            MacroMode.Rig -> copy(rig = kept)
            MacroMode.Nodes -> copy(nodes = kept)
            MacroMode.Model -> when (tool) {
                ModelToolMode.MeshEdit -> copy(edit = kept)
                ModelToolMode.Sculpt -> copy(sculpt = kept)
                ModelToolMode.Paint -> copy(paint = kept)
            }
        }
    }

    companion object {
        fun everywhere(share: Float) = ModeShares(share, share, share, share, share, share)
    }
}

/** The wireframe over the model as strong as [share] while it is dragged. */
fun ViewportPreferencesState.withWireframe(macro: MacroMode, tool: ModelToolMode, share: Float): ViewportPreferencesState =
    copy(wireframe = wireframe.with(macro, tool, share))

/** The wireframe over the model set to [share], which turning it off and on again comes back to. */
fun ViewportPreferencesState.withWireframeSet(macro: MacroMode, tool: ModelToolMode, share: Float): ViewportPreferencesState {
    val set = withWireframe(macro, tool, share)
    return if (share > 0f) set.copy(wireframeLastOn = wireframeLastOn.with(macro, tool, share)) else set
}

fun ViewportPreferencesState.withWireframeToggled(macro: MacroMode, tool: ModelToolMode): ViewportPreferencesState {
    val now = wireframe.of(macro, tool)
    return if (now > 0f) {
        withWireframeSet(macro, tool, now).withWireframe(macro, tool, 0f)
    } else {
        withWireframe(macro, tool, wireframeLastOn.of(macro, tool))
    }
}

/** The bones over the model as strong as [share]. */
fun ViewportPreferencesState.withBones(macro: MacroMode, tool: ModelToolMode, share: Float): ViewportPreferencesState =
    copy(bones = bones.with(macro, tool, share))

/** What was kept while the wireframe was only on or off, as shares. */
internal fun ViewportPreferencesState.withOldWireframe(): ViewportPreferencesState {
    val shares = if (showWireframeOverlay == true) ModeShares.everywhere(1f).copy(uv = wireframe.uv) else wireframe
    return copy(
        wireframe = if (showWireframeUv == false) shares.copy(uv = 0f) else shares,
        showWireframeOverlay = null,
        showWireframeUv = null,
    )
}
