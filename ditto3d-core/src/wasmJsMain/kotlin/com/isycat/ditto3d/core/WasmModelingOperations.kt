@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

private const val WASM_MOD_SNAP_FIELDS = 7
private const val WASM_MOD_SNAP_PX = 1
private const val WASM_MOD_SNAP_PY = 2
private const val WASM_MOD_SNAP_PZ = 3
private const val WASM_MOD_SNAP_NX = 4
private const val WASM_MOD_SNAP_NY = 5
private const val WASM_MOD_SNAP_NZ = 6
private const val WASM_MOD_VEC3 = 3
private const val WASM_MOD_KNIFE_HEADER = 5

internal class WasmModelingOperations(private val actor: WasmSceneActor) : SceneModelingOperations {
    private fun strPayload(items: List<String>): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun loopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float): Int = actor.worker.command(
        "modelingLoopCutMulti",
        strPayload(listOf(meshId.toString(), startEdge.toString(), cuts.toString(), offset.toString())),
    ).await<JsNumber>().toInt()

    override suspend fun edgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): Int = actor.worker.command(
        "modelingEdgeSlide",
        strPayload(listOf(meshId.toString(), factor.toString(), if (clamp) "1" else "0", if (even) "1" else "0")),
    ).await<JsNumber>().toInt()

    override suspend fun vertexSlide(meshId: Long, factor: Float, guideDir: Vec3, clamp: Boolean): Int = actor.worker.command(
        "modelingVertexSlide",
        strPayload(
            listOf(
                meshId.toString(),
                factor.toString(),
                guideDir.x.toString(),
                guideDir.y.toString(),
                guideDir.z.toString(),
                if (clamp) "1" else "0",
            ),
        ),
    ).await<JsNumber>().toInt()

    override suspend fun loopCutLines(meshId: Long, startEdge: Int, cuts: Int, offset: Float): ToolLines =
        ToolLines(lines("modelingLoopCutLines", meshId.toString(), startEdge.toString(), cuts.toString(), offset.toString()))

    override suspend fun edgeSlideLines(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): ToolLines = ToolLines.slid(
        lines("modelingEdgeSlideLines", meshId.toString(), factor.toString(), if (clamp) "1" else "0", if (even) "1" else "0"),
    )

    override suspend fun vertexSlideLines(meshId: Long, factor: Float, guideDir: Vec3, clamp: Boolean): ToolLines = ToolLines.slid(
        lines(
            "modelingVertexSlideLines",
            meshId.toString(),
            factor.toString(),
            guideDir.x.toString(),
            guideDir.y.toString(),
            guideDir.z.toString(),
            if (clamp) "1" else "0",
        ),
    )

    private suspend fun lines(command: String, vararg args: String): FloatArray =
        actor.worker.command(command, strPayload(args.toList())).await<JsAny>().toFloats()

    override suspend fun knifeCutPolyline(meshId: Long, points: List<Vec3>, viewDir: Vec3): Int {
        if (points.size < 2) return 0
        val args = ArrayList<String>(WASM_MOD_KNIFE_HEADER + points.size * WASM_MOD_VEC3)
        args.add(meshId.toString())
        args.add(points.size.toString())
        args.add(viewDir.x.toString())
        args.add(viewDir.y.toString())
        args.add(viewDir.z.toString())
        points.forEach { p ->
            args.add(p.x.toString())
            args.add(p.y.toString())
            args.add(p.z.toString())
        }
        return actor.worker.command("modelingKnifeCut", strPayload(args)).await<JsNumber>().toInt()
    }

    override suspend fun bisectPlane(meshId: Long, params: BisectToolParams): Int = actor.worker.command(
        "modelingBisectPlane",
        strPayload(
            listOf(
                meshId.toString(),
                params.origin.x.toString(),
                params.origin.y.toString(),
                params.origin.z.toString(),
                params.normal.x.toString(),
                params.normal.y.toString(),
                params.normal.z.toString(),
                if (params.clearInner) "1" else "0",
                if (params.clearOuter) "1" else "0",
                if (params.fillCap) "1" else "0",
            ),
        ),
    ).await<JsNumber>().toInt()

    override suspend fun bridgeEdgeLoops(meshId: Long, segments: Int): Int = actor.worker.command(
        "modelingBridgeLoops",
        strPayload(listOf(meshId.toString(), segments.toString())),
    ).await<JsNumber>().toInt()

    override suspend fun gridFill(meshId: Long, span: Int, offset: Int): Int = actor.worker.command(
        "modelingGridFill",
        strPayload(listOf(meshId.toString(), span.toString(), offset.toString())),
    ).await<JsNumber>().toInt()

    override suspend fun snapQuery(ignoreMeshId: Long, point: Vec3, target: SnapTargetKind, maxDist: Float): SnapQueryHit? {
        if (target.mask == 0) return null
        val raw = actor.worker.command(
            "modelingSnapQuery",
            strPayload(
                listOf(
                    ignoreMeshId.toString(),
                    point.x.toString(),
                    point.y.toString(),
                    point.z.toString(),
                    target.mask.toString(),
                    maxDist.toString(),
                ),
            ),
        ).await<JsArray<JsString>>()
        if (raw.length < WASM_MOD_SNAP_FIELDS) return null
        fun f(i: Int): Float = raw[i]?.toString()?.toFloatOrNull() ?: 0f
        val kindMask = raw[0]?.toString()?.toIntOrNull() ?: 0
        if (kindMask <= 0) return null
        return SnapQueryHit(
            position = Vec3(f(WASM_MOD_SNAP_PX), f(WASM_MOD_SNAP_PY), f(WASM_MOD_SNAP_PZ)),
            normal = Vec3(f(WASM_MOD_SNAP_NX), f(WASM_MOD_SNAP_NY), f(WASM_MOD_SNAP_NZ)),
            kind = SnapTargetKind.fromMask(kindMask),
        )
    }
}
