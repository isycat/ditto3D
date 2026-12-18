@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

private const val WASM_QUAD_CORNERS = 4
private const val WASM_SNAP_FLOATS = 6
private const val WASM_SNAP_NX = 3
private const val WASM_SNAP_NY = 4
private const val WASM_SNAP_NZ = 5

internal class WasmRetopoOperations(private val actor: WasmSceneActor) : SceneRetopoOperations {
    private fun strPayload(vararg items: String): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun createEmptyMesh(): Long =
        actor.worker.command("retopoCreateEmpty", strPayload()).await<JsNumber>().toDouble().toLong()

    override suspend fun snapPoint(targetId: Long, point: Vec3, offset: Float): RetopoSnapHit? {
        val raw = actor.worker.command(
            "retopoSnapPoint",
            strPayload(targetId.toString(), point.x.toString(), point.y.toString(), point.z.toString(), offset.toString()),
        ).await<JsArray<JsString>>()
        if (raw.length < WASM_SNAP_FLOATS) return null
        fun f(i: Int): Float = raw[i]?.toString()?.toFloatOrNull() ?: 0f
        return RetopoSnapHit(
            position = Vec3(f(0), f(1), f(2)),
            normal = Vec3(f(WASM_SNAP_NX), f(WASM_SNAP_NY), f(WASM_SNAP_NZ)),
        )
    }

    override suspend fun addQuad(meshId: Long, targetId: Long, corners: List<Vec3>, weldRadius: Float, offset: Float): Int {
        if (corners.size < WASM_QUAD_CORNERS) return 0
        val args = ArrayList<String>(WASM_QUAD_CORNERS * 3 + WASM_QUAD_CORNERS)
        args.add(meshId.toString())
        args.add(targetId.toString())
        for (i in 0 until WASM_QUAD_CORNERS) {
            args.add(corners[i].x.toString())
            args.add(corners[i].y.toString())
            args.add(corners[i].z.toString())
        }
        args.add(weldRadius.toString())
        args.add(offset.toString())
        val payload = JsArray<JsString>()
        args.forEachIndexed { idx, s -> payload[idx] = s.toJsString() }
        return actor.worker.command("retopoAddQuad", payload).await<JsNumber>().toInt()
    }

    override suspend fun extrudeEdge(meshId: Long, targetId: Long, point: Vec3, weldRadius: Float, offset: Float): Int =
        actor.worker.command(
            "retopoExtrudeEdge",
            strPayload(
                meshId.toString(),
                targetId.toString(),
                point.x.toString(),
                point.y.toString(),
                point.z.toString(),
                weldRadius.toString(),
                offset.toString(),
            ),
        ).await<JsNumber>().toInt()

    override suspend fun snapAndRelax(meshId: Long, targetId: Long, params: RetopoRelaxParams): Int = actor.worker.command(
        "retopoSnapRelax",
        strPayload(
            meshId.toString(),
            targetId.toString(),
            params.offset.toString(),
            params.relaxStrength.toString(),
            params.iterations.toString(),
            if (params.selectedOnly) "1" else "0",
        ),
    ).await<JsNumber>().toInt()
}
