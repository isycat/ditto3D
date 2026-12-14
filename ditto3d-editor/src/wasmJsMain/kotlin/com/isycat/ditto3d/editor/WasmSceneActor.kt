@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneBackendInfo
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshExporter
import kotlinx.coroutines.await
import kotlin.js.Promise

@JsModule("./scene-actor.mjs")
@JsName("WorkerScene")
private external class WorkerScene {
    fun command(op: String, bytes: JsAny?): Promise<JsAny>
    fun exportMesh(id: String, format: String): Promise<JsAny>
    fun close()
}

class WasmSceneActor :
    SceneBackendInfo,
    MeshExporter {
    private val worker = WorkerScene()
    override val platformName = "WebAssembly"
    override val supportsMultithreadedKernel = false
    override val supportsZeroCopyBufferView = true

    suspend fun addCube(): JsAny = worker.command("cube", null).await()
    suspend fun addSphere(): JsAny = worker.command("sphere", null).await()
    override suspend fun exportMesh(meshId: Long, format: MeshExportFormat): ByteArray =
        worker.exportMesh(meshId.toString(), format.name).await<JsAny>().toBytes()
    suspend fun subdivide(): JsAny = worker.command("subdivide", null).await()
    suspend fun markSeams(): JsAny = worker.command("seams", null).await()
    suspend fun pick(ray: JsAny): JsAny = worker.command("pick", ray).await()

    suspend fun importMesh(extension: String, bytes: ByteArray): JsAny {
        require(extension in setOf("obj", "stl"))
        return worker.command(extension, bytes.toJsBytes()).await()
    }

    fun close() = worker.close()
}
