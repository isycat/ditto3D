package com.isycat.ditto3d.editor

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.LitFaceGroup

/** The face group that is lit on the model, which is the one under the pointer: its row in the list, or its faces under the brush. */
internal class FaceGroupLight(private val doc: SceneEditorDocument) {
    private data class Group(val meshId: Long, val groupId: Int)

    private var row: Group? = null
    private var underBrush: Group? = null

    /** Whether the brush in hand works on groups, so that the one under it is lit. */
    val followsBrush: Boolean get() = doc.activeBrush == BrushKind.FaceSet && doc.state.toolMode == ModelToolMode.Sculpt

    val lit: LitFaceGroup?
        get() = (row ?: underBrush?.takeIf { followsBrush })?.let { LitFaceGroup(it.meshId, it.groupId, faceGroupColor(it.groupId)) }

    fun enterRow(meshId: Long, groupId: Int) = change { row = Group(meshId, groupId) }

    /** Does nothing when the pointer is on another row by now. */
    fun leaveRow(meshId: Long, groupId: Int) = change { if (row == Group(meshId, groupId)) row = null }

    /** Lights the group of a triangle under the brush. Faces in no group stay as they are, or a model without groups would light up whole. */
    suspend fun followBrush(meshId: Long, triangle: Int, stillThere: () -> Boolean = { true }) {
        if (!followsBrush) return
        val group = doc.primitives.meshTools.faceGroupAt(meshId, triangle)
        if (stillThere()) change { underBrush = if (group == 0) null else Group(meshId, group) }
    }

    fun leaveModel() = change { underBrush = null }

    /** Another brush in hand ends the light under it, though the pointer has not moved. */
    fun brushChanged() {
        if (underBrush == null || followsBrush) return
        underBrush = null
        doc.requestFastRender()
    }

    private fun change(set: () -> Unit) {
        val before = lit
        set()
        if (lit != before) doc.requestFastRender()
    }
}

/** A stroke changes the groups, so the light asks again which one [ray] hits. */
internal suspend fun Ditto3dDocument.lightGroupUnder(ray: RayQuery, meshId: Long) {
    if (!faceGroupLight.followsBrush) return
    input.raycastMesh(meshId, ray)?.let { faceGroupLight.followBrush(meshId, it.triIndex) }
}

/** Lights a face group on the model while the pointer is over what this is on. */
@Composable
internal fun Modifier.lightsFaceGroup(light: FaceGroupLight, meshId: Long, groupId: Int): Modifier {
    val pointer = remember(meshId, groupId) { MutableInteractionSource() }
    val hovered by pointer.collectIsHoveredAsState()
    DisposableEffect(hovered, meshId, groupId) {
        if (hovered) light.enterRow(meshId, groupId)
        onDispose { light.leaveRow(meshId, groupId) }
    }
    return hoverable(pointer)
}
