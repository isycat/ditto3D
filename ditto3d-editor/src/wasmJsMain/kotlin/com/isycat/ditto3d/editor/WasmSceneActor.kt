@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneBackendInfo
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SceneRayHit
import com.isycat.ditto3d.kernel.SceneRaycaster
import kotlinx.coroutines.await
import kotlin.js.Promise

@JsModule("./scene-actor.mjs")
@JsName("WorkerScene")
private external class WorkerScene {
    fun command(op: String, bytes: JsAny?): Promise<JsAny>
    fun raycast(ray: JsArray<JsNumber>): Promise<WorkerRayHit?>
    fun exportMesh(id: String, format: String): Promise<JsAny>
    fun close()
}

class WasmSceneActor :
    SceneBackendInfo,
    MeshExporter,
    SceneRaycaster {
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
    override suspend fun raycastScene(ray: RayQuery): SceneRayHit? {
        val args = JsArray<JsNumber>()
        with(ray) {
            floatArrayOf(ox, oy, oz, dx, dy, dz, tMax).forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
        }
        val hit = worker.raycast(args).await<WorkerRayHit?>() ?: return null
        return with(hit) { SceneRayHit(meshId.toLong(), RayHit(t, triIndex, faceIndex, posX, posY, posZ, normX, normY, normZ)) }
    }

    suspend fun importMesh(extension: String, bytes: ByteArray): JsAny {
        require(extension in setOf("obj", "stl"))
        return worker.command(extension, bytes.toJsBytes()).await()
    }

    fun close() = worker.close()
}

private external interface WorkerRayHit : JsAny {
    val meshId: String
    val t: Float
    val triIndex: Int
    val faceIndex: Int
    val posX: Float
    val posY: Float
    val posZ: Float
    val normX: Float
    val normY: Float
    val normZ: Float
}
