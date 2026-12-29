package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.core.SculptAutoMaskFlags
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.FaceGroupInfo

/** Brings a mesh in line with the brush settings that all meshes share, but that the kernel keeps for each mesh. */
internal class SculptStrokeSetup(private val doc: Ditto3dDocument) {
    /** The picture that a person loaded as a stencil. */
    var ownStencil: DecodedBrushAlpha? = null

    /** The group that the stroke of the Face Set brush puts faces in: the picked one, or else a new one. */
    var faceGroup: Int = 1
        private set

    private var makesFaceGroup = false

    /** The stencil that each mesh was last given: a preset or a [DecodedBrushAlpha]. */
    private val stencils = HashMap<Long, Any>()

    suspend fun sendMaskSwitch(meshId: Long) = doc.setMaskEnabled(meshId, doc.state.brushPrefs.maskEnabled)

    /** Called before the first dab of a stroke with one of [brushes]: Shift can change the brush on the way. */
    suspend fun beforeStroke(meshId: Long, vararg brushes: BrushKind) {
        val prefs = doc.state.brushPrefs
        sendMaskSwitch(meshId)
        val frontOnly = prefs.frontFacesOnly && brushes.all(::canSpareBackFaces)
        doc.primitives.filters.setAutoMaskFlags(meshId, prefs.autoMaskFlags or if (frontOnly) SculptAutoMaskFlags.FRONT_FACES else 0)
        sendStencil(meshId)
        makesFaceGroup = false
        if (BrushKind.FaceSet in brushes) {
            val groups = doc.primitives.listFaceGroups(meshId)
            val picked = doc.pickedFaceGroup(meshId, groups)
            makesFaceGroup = picked == null
            faceGroup = picked ?: ((groups.maxOfOrNull { it.groupId } ?: 0) + 1)
        }
    }

    /** Called when a stroke is over that was not cancelled: the next one goes on with the group that this one has made. */
    suspend fun afterStroke(meshId: Long) {
        if (!makesFaceGroup) return
        makesFaceGroup = false
        val groups = doc.primitives.listFaceGroups(meshId)
        if (doc.pickedFaceGroup(meshId, groups) == null && groups.any { it.groupId == faceGroup }) {
            doc.pickedFaceGroups[meshId] = faceGroup
        }
    }

    private suspend fun sendStencil(meshId: Long) {
        val prefs = doc.state.brushPrefs
        val own = ownStencil?.takeIf { prefs.customAlphaName != null }
        val wanted = own ?: prefs.alphaPreset
        if (stencils.getOrElse(meshId) { SculptAlphaPreset.None } === wanted) return
        if (own != null) {
            doc.primitives.meshTools.setAlphaStencil(meshId, own.width, own.height, own.pixels)
        } else {
            doc.primitives.meshTools.setAlphaStencil(meshId, ALPHA_TEX_SIZE, ALPHA_TEX_SIZE, generateAlphaStamp(prefs.alphaPreset))
        }
        stencils[meshId] = wanted
    }
}

/** The one of [groups] that the Face Set brush puts faces of a mesh in, or null when its next stroke makes a new group. */
internal fun SceneEditorDocument.pickedFaceGroup(meshId: Long, groups: List<FaceGroupInfo>): Int? =
    pickedFaceGroups[meshId]?.takeIf { picked -> groups.any { it.groupId == picked } }

/**
 * Whether a brush can leave the faces alone that point away from it. Grabbing a limb has to move all of it, and smoothing has
 * to reach into the folds it is there to remove.
 */
internal fun canSpareBackFaces(brush: BrushKind): Boolean = brush in setOf(
    BrushKind.Draw,
    BrushKind.DrawSharp,
    BrushKind.Clay,
    BrushKind.ClayStrips,
    BrushKind.Inflate,
    BrushKind.Crease,
    BrushKind.Flatten,
    BrushKind.Scrape,
    BrushKind.Fill,
    BrushKind.Pinch,
    BrushKind.Blob,
    BrushKind.Layer,
    BrushKind.MultiPlaneScrape,
    BrushKind.Cloth,
    BrushKind.VertexPaint,
    BrushKind.PaintSmear,
)
