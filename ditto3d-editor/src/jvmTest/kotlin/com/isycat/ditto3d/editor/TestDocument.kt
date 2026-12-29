package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import toolkit.files.systemFiles
import java.lang.reflect.Proxy
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal const val WAIT_STEPS = 600
internal const val WAIT_MS = 25L

internal fun emptyDocument(scope: CoroutineScope): Ditto3dDocument {
    val context = Proxy.newProxyInstance(
        DocumentContext::class.java.classLoader,
        arrayOf(DocumentContext::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getScope" -> scope
            "getFiles" -> systemFiles
            "toString" -> "TestDocumentContext"
            "hashCode" -> 0
            "equals" -> false
            else -> null
        }
    } as DocumentContext
    return Ditto3dDocument.createEmpty(context)
}

internal suspend fun documentWithCube(scope: CoroutineScope, resolution: Int? = null): Ditto3dDocument = emptyDocument(scope).also { doc ->
    if (resolution != null) doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(textureResolution = resolution))
    val id = doc.primitives.cube(2f)
    doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Cube"))
    doc.materialLayers = doc.paint.readLayers(PaintSet(id))
}

/** The scene as a .ditto3d file. */
internal suspend fun Ditto3dDocument.projectBytes(): ByteArray = history.unrecorded {
    val project = exportProject()
    try {
        project.toByteArray()
    } finally {
        project.free()
    }
}

internal suspend fun Ditto3dDocument.loadProjectBytes(bytes: ByteArray): Boolean = loadSceneFile("ditto3d", "Saved", bytes.asSource())

internal suspend fun await(state: () -> Any? = { "" }, done: suspend () -> Boolean) {
    repeat(WAIT_STEPS) {
        if (done()) return
        delay(WAIT_MS)
    }
    assertTrue(done(), "Timed out ${state()}")
}

/** Waits for all that the document still does in the background. */
internal suspend fun Ditto3dDocument.awaitIdle() {
    val job = checkNotNull(context.scope.coroutineContext[Job])
    while (true) {
        val running = job.children.toList()
        if (running.isEmpty()) return
        running.forEach { it.join() }
    }
}

/** Adds a red fill over all others. */
internal suspend fun Ditto3dDocument.addFill(): Int {
    val before = materialLayers.map { it.id }.toSet()
    val look = FillLayerConfig(baseR = 0.9f, baseG = 0f, baseB = 0f)
    paint.editActive(LayerEdit.Smart(listOf(SmartLayer("Cover", look))), "Cover")
    await { materialLayers.size > before.size }
    awaitIdle()
    return materialLayers.first { it.id !in before }.id
}

/** Makes a change that can be undone and waits until all of it is done. */
internal suspend fun Ditto3dDocument.recorded(change: () -> Unit) {
    val before = undo.history.size
    change()
    await { undo.history.size > before }
    awaitIdle()
}

internal suspend fun Ditto3dDocument.pixels(): IntArray =
    assertNotNull(paint.readStack(PaintSet(assertNotNull(state.activeObjectId))).second.baseColor).pixels.copyOf()

/** The share of the texture that shows the red cover in full. */
internal suspend fun Ditto3dDocument.shown(): Float {
    val pixels = pixels()
    return pixels.count { (it ushr 8 and 0xFF) < 8 }.toFloat() / pixels.size
}
