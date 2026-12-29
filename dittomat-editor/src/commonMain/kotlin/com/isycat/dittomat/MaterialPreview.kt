package com.isycat.dittomat

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.ViewportPresentation

internal data class MaterialView(val width: Int, val height: Int, val camera: OrbitCamera, val solo: PbrChannelSolo)

internal interface MaterialPreview {
    val presentation: ViewportPresentation?
    val hasRenderedFrame: Boolean
    suspend fun quadSphere(radius: Float, subdivisions: Int): Long
    suspend fun torus(major: Float, minor: Float, segments: Int, rings: Int): Long
    suspend fun evaluate(data: DittoMatData, customChannel: String?, cancel: MatGraphCancel): PbrTextureSet
    suspend fun render(meshId: Long, textures: PbrTextureSet, view: MaterialView)
    fun close()
}

internal expect fun materialPreview(): MaterialPreview
