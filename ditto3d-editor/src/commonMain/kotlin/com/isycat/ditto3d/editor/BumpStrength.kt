package com.isycat.ditto3d.editor

/** The kernel's strength of bumps in new layers, which the interface calls 100 %. */
internal const val DEFAULT_HEIGHT_STRENGTH = 8f

/** Where [LiveEdits] keeps what waits for the strength of an object's bumps, apart from the slots of its layers. */
private const val HEIGHT_STRENGTH = Int.MIN_VALUE + 2

/** Sets how steep the bumps are that painted height makes on the active object. */
internal fun ScenePaintLayers.setHeightStrength(strength: Float) {
    val set = doc.activePaintSet ?: return
    if (strength == doc.heightStrength) return
    doc.heightStrength = strength
    updateLive(set, HEIGHT_STRENGTH, LayerEdit.HeightStrength(strength))
}
