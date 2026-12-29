package com.isycat.ditto3d.editor

import kotlin.time.Duration

/**
 * Makes one undo step of all that a shared number field tells while it is dragged or typed in. What comes with [live] joins the
 * step until [kept] ends it, however long that takes.
 */
internal class LiveSteps {
    private var step: Any? = null

    fun live(): Any = step ?: Any().also { step = it }

    fun kept(): Any = live().also { step = null }
}

/** An edit of meshes that joins the one before it with the same [step], no matter how long ago that was. */
internal fun EditScope.Companion.liveMeshes(ids: List<Long>, step: Any) = EditScope(ids, merge = step, mergeWithin = Duration.INFINITE)

/** An edit of a mesh that joins the one before it with the same [step], no matter how long ago that was. */
internal fun EditScope.Companion.liveMesh(id: Long, step: Any) = EditScope(listOf(id), merge = step, mergeWithin = Duration.INFINITE)
