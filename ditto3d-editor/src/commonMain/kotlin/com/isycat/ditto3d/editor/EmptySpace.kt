package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.RayQuery

/** A place in the view of [doc] as it is seen now. */
internal data class PlaceInView(val normX: Float, val normY: Float, private val camera: OrbitCamera, private val aspect: Float) {
    constructor(doc: Ditto3dDocument, normX: Float, normY: Float) : this(normX, normY, doc.camera, doc.viewportAspect())

    fun query(): RayQuery = camera.screenRay(normX, normY, aspect).query()
}

/** Where a brush has nothing beneath it, so that a drag turns the view. */
internal class EmptySpace {
    /** Where the pointer was last seen to be over nothing, while it has not moved since. */
    private var seen: PlaceInView? = null

    /** Whether the button that is down was pressed where there turned out to be nothing. */
    var pressed = false
        private set

    fun forget() {
        seen = null
    }

    fun hovered(place: PlaceInView, nothing: Boolean) {
        seen = place.takeIf { nothing }
    }

    /** Whether [place] is known to be empty. A press anywhere else counts as one on the model until the kernel has said what is there. */
    fun isKnownAt(place: PlaceInView): Boolean = seen == place

    fun beginPress() {
        pressed = false
    }

    fun foundNothing() {
        pressed = true
    }
}
