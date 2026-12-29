@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.dittomat

import cnames.structs.DmScene
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_quad_sphere
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_torus
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.viewport.NativeMeshDrawRequest
import com.isycat.ditto3d.viewport.NativeViewportBridge
import com.isycat.ditto3d.viewport.NativeViewportRenderRequest
import com.isycat.ditto3d.viewport.NativeViewportShading
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.cinterop.CPointer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal actual fun materialPreview(): MaterialPreview = NativeMaterialPreview()

private class NativeMaterialPreview : MaterialPreview {
    private val lock = Mutex()
    private var scene: CPointer<DmScene>? = null
    override val presentation = NativeViewportBridge()
    override val hasRenderedFrame: Boolean get() = presentation.hasFrame

    private var closed = false

    private fun ensureScene(): CPointer<DmScene> {
        if (closed) throw CancellationException("The preview is closed")
        return scene ?: requireNotNull(dm_scene_create()).also { scene = it }
    }

    override suspend fun quadSphere(radius: Float, subdivisions: Int): Long = lock.withLock {
        withContext(Dispatchers.IO) {
            dm_mesh_create_quad_sphere(ensureScene(), radius, subdivisions.toUInt()).toLong()
        }
    }

    override suspend fun torus(major: Float, minor: Float, segments: Int, rings: Int): Long = lock.withLock {
        withContext(Dispatchers.IO) {
            dm_mesh_create_torus(ensureScene(), major, minor, segments.toUInt(), rings.toUInt()).toLong()
        }
    }

    override suspend fun evaluate(data: DittoMatData, customChannel: String?, cancel: MatGraphCancel): PbrTextureSet =
        withContext(Dispatchers.IO) {
            DittoMatEvaluator.evaluate(data, soloCustomChannel = customChannel, cancel = cancel)
        }

    override suspend fun render(meshId: Long, textures: PbrTextureSet, view: MaterialView) {
        lock.withLock {
            withContext(Dispatchers.IO) {
                val sc = ensureScene()
                presentation.render(
                    scene = sc,
                    request = NativeViewportRenderRequest(
                        width = view.width,
                        height = view.height,
                        camera = view.camera,
                        meshes = listOf(
                            NativeMeshDrawRequest(
                                id = meshId,
                                selected = false,
                                materialTextures = listOf(textures),
                            ),
                        ),
                        style = NativeViewportShading(
                            shading = ShadingMode.StudioPbr,
                            showGrid = false,
                            channelSolo = view.solo,
                        ),
                    ),
                )
            }
        }
    }

    /** Frees the preview as soon as nothing draws with it any more, and never waits for that. */
    override fun close() {
        CoroutineScope(Dispatchers.IO).launch {
            lock.withLock {
                closed = true
                presentation.close()
                scene?.let { dm_scene_destroy(it) }
                scene = null
            }
        }
    }
}
