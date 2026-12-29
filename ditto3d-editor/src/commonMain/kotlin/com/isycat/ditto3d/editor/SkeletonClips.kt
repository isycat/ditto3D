package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SkeletonClip

/** The clips of the skeletons in the scene. The kernel keeps their keys with each skeleton. */
internal class SkeletonClips(private val doc: SceneEditorDocument) {
    private var bySkeleton: Map<Long, List<SkeletonClip>> = emptyMap()

    fun of(skeleton: Long?): List<SkeletonClip> = bySkeleton[skeleton].orEmpty()

    /** Reads the clips of a skeleton that is new in the scene. */
    suspend fun load(skeleton: Long) {
        val clips = doc.skeletons.clips(skeleton)
        if (clips.isNotEmpty()) bySkeleton = bySkeleton + (skeleton to clips)
    }
}
