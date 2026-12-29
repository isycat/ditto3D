package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.SurfaceRenderView
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import java.lang.foreign.MemorySegment

data class RenderMeshInput(
    val id: Long,
    val surfaceView: SurfaceRenderView,
    val overlayView: EditOverlayView? = null,
    val overlayRenderView: ZeroCopyRenderView? = null,
    val triToFace: MemorySegment? = null,
    val triToFaceCount: Int = 0,
    val selected: Boolean = false,
    val materialTextures: List<PbrTextureSet> = emptyList(),
)
