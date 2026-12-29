@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.dittomat.DittoMatExtension
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NativeResizePaintPrimeTest {
    @Test
    fun firstStrokeAfterResizeUploadsOnlyDirtyRectsNotFullTextures(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val extensions = HostExtensions.of(listOf(Ditto3dExtension(), DittoMatExtension()))
        val docs = createHostDocuments(extensions, scope)
        val scenes = extensions.files.filterIsInstance<Ditto3dDocumentType>().single()
        try {
            docs.new(scenes)
            val doc = assertIs<Ditto3dDocument>(docs.front)
            awaitInitialFrame(doc)
            doc.setSceneToolMode(ModelToolMode.Paint)
            val set = assertNotNull(doc.activePaintSet)
            doc.paint.readStack(set)

            // Resize to 4096 without running an intermediate render, then paint immediately.
            doc.platform.viewport.resetStats()
            val (_, resizedTex) = doc.paint.resizeStack(set, TARGET_RES)
            assertTrue(
                doc.platform.viewport.fullTextureUploads >= MIN_PRIMED_MAPS,
                "resizeStack must prime the new GPU textures on the kernel thread",
            )
            doc.texturesWith(set, resizedTex)?.let { doc.texturesByMesh = doc.texturesByMesh + (set.mesh to it) }

            // Re-requesting the same resolution must reuse the existing texture set with zero full uploads.
            doc.platform.viewport.resetStats()
            doc.paint.resizeStack(set, TARGET_RES)
            assertEquals(
                0L,
                doc.platform.viewport.fullTextureUploads,
                "No-op resizeStack to the same resolution must not re-upload full textures",
            )

            // First stroke step right after resize must only upload dirty rects, never full textures.
            doc.platform.viewport.resetStats()
            val renderedSteps = paintShortStroke(doc, set)
            assertTrue(renderedSteps > 0, "Expected at least one rendered stroke step")
            assertEquals(
                0L,
                doc.platform.viewport.fullTextureUploads,
                "First stroke after resize must never trigger full-resolution GPU texture uploads",
            )
            assertTrue(
                doc.platform.viewport.rectTextureUploads > 0L,
                "First stroke after resize must upload dirty sub-rects",
            )
        } finally {
            docs.documentContext.close()
            scope.cancel()
        }
    }

    private fun createHostDocuments(extensions: HostExtensions, scope: CoroutineScope): HostDocuments {
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, emptyList(), null)
        val noOpDialogs = object : HostDialogs {
            override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
                null

            override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        }
        return HostDocuments(
            "ditto3D",
            extensions,
            Log(),
            noOpDialogs,
            scope,
            null,
            settings,
            onQuit = {},
            platform = systemHost,
            newMakesDocument = true,
        )
    }

    private suspend fun awaitInitialFrame(doc: Ditto3dDocument) {
        repeat(STARTUP_POLLS) {
            if (doc.state.stats.objectCount > 0 && doc.hasRenderedFrame) return
            delay(POLL_MS)
        }
        assertTrue(doc.state.stats.objectCount > 0)
        assertTrue(doc.hasRenderedFrame)
    }

    private suspend fun paintShortStroke(doc: Ditto3dDocument, set: PaintSet): Int {
        val center = doc.camera.target
        val r0 = RayQuery(ox = center.x - STROKE_SPAN, oy = center.y, oz = center.z + RAY_Z, dx = 0f, dy = 0f, dz = -1f, tMax = RAY_MAX)
        val hit0 = assertNotNull(doc.paint.raycast(set, r0))
        doc.paint.beginPaintStroke(set)
        var end = PaintPathEnd(r0, Vec3(hit0.posX, hit0.posY, hit0.posZ))
        var renderedSteps = 0
        val radius = doc.state.paintBrush.radius
        for (i in 1..STROKE_STEPS) {
            val x = center.x - STROKE_SPAN + i * STROKE_STEP_X
            val r = RayQuery(ox = x, oy = center.y, oz = center.z + RAY_Z, dx = 0f, dy = 0f, dz = -1f, tMax = RAY_MAX)
            val out = doc.paint.stepPaintDragAndRender(
                PaintDragStepRequest(set, end, listOf(PaintSample(r, PaintPen(1f, false, false), radius, STROKE_SPACING))),
            )
            end = out.end
            if (out.rendered) renderedSteps++
        }
        doc.paint.endPaintStroke(set)
        return renderedSteps
    }

    private companion object {
        const val STARTUP_POLLS = 60
        const val POLL_MS = 50L
        const val TARGET_RES = 4096
        const val MIN_PRIMED_MAPS = 4L
        const val STROKE_STEPS = 6
        const val STROKE_SPAN = 0.25f
        const val STROKE_STEP_X = 0.08f
        const val STROKE_SPACING = 0.2f
        const val RAY_Z = 4f
        const val RAY_MAX = 10f
    }
}
