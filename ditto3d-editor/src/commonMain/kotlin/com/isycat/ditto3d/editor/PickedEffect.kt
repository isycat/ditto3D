package com.isycat.ditto3d.editor

/** The one at [index] of the filters of a layer, or of the effects of its mask. */
internal data class PickedEffect(val layerId: Int, val index: Int) {
    /** Its place among those of the layer [id], or null where it is on another. */
    fun on(id: Int): Int? = index.takeIf { layerId == id }
}
