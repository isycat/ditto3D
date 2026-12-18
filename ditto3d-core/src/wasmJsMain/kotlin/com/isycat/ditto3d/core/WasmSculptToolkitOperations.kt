@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

private const val WASM_LASSO_MIN = 3
private const val WASM_PIVOT_LEN = 3

internal class WasmSculptToolkitOperations(private val actor: WasmSceneActor) : SceneSculptToolkitOperations {
    private fun payload(items: List<String>): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun lineTrim(meshId: Long, plane: SculptTrimPlane): Int = actor.worker.command(
        "sculptLineTrim",
        payload(
            listOf(
                meshId.toString(),
                plane.origin.x.toString(),
                plane.origin.y.toString(),
                plane.origin.z.toString(),
                plane.normal.x.toString(),
                plane.normal.y.toString(),
                plane.normal.z.toString(),
                if (plane.fillCap) "1" else "0",
            ),
        ),
    ).await<JsNumber>().toInt()

    override suspend fun boxTrim(meshId: Long, min: Vec3, max: Vec3): Int = actor.worker.command(
        "sculptBoxTrim",
        payload(
            listOf(
                meshId.toString(),
                min.x.toString(),
                min.y.toString(),
                min.z.toString(),
                max.x.toString(),
                max.y.toString(),
                max.z.toString(),
            ),
        ),
    ).await<JsNumber>().toInt()

    override suspend fun lassoTrim(meshId: Long, params: SculptLassoTrimParams): Int {
        if (params.polyUv.size < WASM_LASSO_MIN) return 0
        val args = mutableListOf(
            meshId.toString(),
            params.polyUv.size.toString(),
            params.axisU.x.toString(),
            params.axisU.y.toString(),
            params.axisU.z.toString(),
            params.axisV.x.toString(),
            params.axisV.y.toString(),
            params.axisV.z.toString(),
            if (params.invert) "1" else "0",
        )
        params.polyUv.forEach { (u, v) ->
            args.add(u.toString())
            args.add(v.toString())
        }
        return actor.worker.command("sculptLassoTrim", payload(args)).await<JsNumber>().toInt()
    }

    override suspend fun lineProject(meshId: Long, origin: Vec3, normal: Vec3): Int = actor.worker.command(
        "sculptLineProject",
        payload(
            listOf(
                meshId.toString(),
                origin.x.toString(),
                origin.y.toString(),
                origin.z.toString(),
                normal.x.toString(),
                normal.y.toString(),
                normal.z.toString(),
            ),
        ),
    ).await<JsNumber>().toInt()

    override suspend fun maskExtract(meshId: Long, threshold: Float, thickness: Float): Long = actor.worker.command(
        "sculptMaskExtract",
        payload(listOf(meshId.toString(), threshold.toString(), thickness.toString())),
    ).await<JsNumber>().toDouble().toLong()

    override suspend fun maskSlice(meshId: Long, threshold: Float): Int = actor.worker.command(
        "sculptMaskSlice",
        payload(listOf(meshId.toString(), threshold.toString())),
    ).await<JsNumber>().toInt()

    override suspend fun computePivot(meshId: Long, mode: SculptPivotModeKind, surfacePoint: Vec3): Vec3? {
        val raw = actor.worker.command(
            "sculptComputePivot",
            payload(
                listOf(
                    meshId.toString(),
                    mode.code.toString(),
                    surfacePoint.x.toString(),
                    surfacePoint.y.toString(),
                    surfacePoint.z.toString(),
                ),
            ),
        ).await<JsArray<JsString>>()
        if (raw.length < WASM_PIVOT_LEN) return null
        fun f(i: Int): Float = raw[i]?.toString()?.toFloatOrNull() ?: 0f
        return Vec3(f(0), f(1), f(2))
    }

    override suspend fun sculptTransform(meshId: Long, spec: SculptMaskedTransform): Int = actor.worker.command(
        "sculptTransform",
        payload(
            listOf(
                meshId.toString(),
                spec.pivot.x.toString(),
                spec.pivot.y.toString(),
                spec.pivot.z.toString(),
                spec.translate.x.toString(),
                spec.translate.y.toString(),
                spec.translate.z.toString(),
                spec.rotAxis.x.toString(),
                spec.rotAxis.y.toString(),
                spec.rotAxis.z.toString(),
                spec.rotAngleRad.toString(),
                spec.scale.x.toString(),
                spec.scale.y.toString(),
                spec.scale.z.toString(),
            ),
        ),
    ).await<JsNumber>().toInt()

    override suspend fun applyStampDab(meshId: Long, spec: SculptStampDabSpec): Int = when (spec) {
        is SculptStampDabSpec.Vdm -> actor.worker.command(
            "sculptDabVdm",
            payload(
                listOf(
                    meshId.toString(),
                    spec.preset.code.toString(),
                    spec.center.x.toString(),
                    spec.center.y.toString(),
                    spec.center.z.toString(),
                    spec.normal.x.toString(),
                    spec.normal.y.toString(),
                    spec.normal.z.toString(),
                    spec.strokeDir.x.toString(),
                    spec.strokeDir.y.toString(),
                    spec.strokeDir.z.toString(),
                    spec.radius.toString(),
                    spec.strength.toString(),
                    spec.angle.toString(),
                    if (spec.invert) "1" else "0",
                ),
            ),
        ).await<JsNumber>().toInt()
        is SculptStampDabSpec.Textured -> actor.worker.command(
            "sculptDabTextured",
            payload(
                listOf(
                    meshId.toString(),
                    spec.preset.code.toString(),
                    spec.mapping.code.toString(),
                    spec.center.x.toString(),
                    spec.center.y.toString(),
                    spec.center.z.toString(),
                    spec.normal.x.toString(),
                    spec.normal.y.toString(),
                    spec.normal.z.toString(),
                    spec.strokeDir.x.toString(),
                    spec.strokeDir.y.toString(),
                    spec.strokeDir.z.toString(),
                    spec.radius.toString(),
                    spec.strength.toString(),
                    spec.angle.toString(),
                    spec.scale.toString(),
                    if (spec.invert) "1" else "0",
                ),
            ),
        ).await<JsNumber>().toInt()
    }

    override suspend fun applyBrushDab(meshId: Long, spec: SculptAdvancedBrushDabSpec): Int = when (spec) {
        is SculptAdvancedBrushDabSpec.MultiPlaneScrape -> actor.worker.command(
            "sculptMultiPlaneScrape",
            payload(
                listOf(
                    meshId.toString(),
                    spec.center.x.toString(),
                    spec.center.y.toString(),
                    spec.center.z.toString(),
                    spec.normal.x.toString(),
                    spec.normal.y.toString(),
                    spec.normal.z.toString(),
                    spec.strokeDir.x.toString(),
                    spec.strokeDir.y.toString(),
                    spec.strokeDir.z.toString(),
                    spec.radius.toString(),
                    spec.strength.toString(),
                    spec.planeAngleRad.toString(),
                    if (spec.invert) "1" else "0",
                ),
            ),
        ).await<JsNumber>().toInt()
        is SculptAdvancedBrushDabSpec.Boundary -> actor.worker.command(
            "sculptBoundaryDeform",
            payload(
                listOf(
                    meshId.toString(),
                    spec.center.x.toString(),
                    spec.center.y.toString(),
                    spec.center.z.toString(),
                    spec.normal.x.toString(),
                    spec.normal.y.toString(),
                    spec.normal.z.toString(),
                    spec.dragDelta.x.toString(),
                    spec.dragDelta.y.toString(),
                    spec.dragDelta.z.toString(),
                    spec.radius.toString(),
                    spec.strength.toString(),
                    spec.mode.code.toString(),
                ),
            ),
        ).await<JsNumber>().toInt()
        is SculptAdvancedBrushDabSpec.SceneProject -> actor.worker.command(
            "sculptSceneProject",
            payload(
                listOf(
                    meshId.toString(),
                    spec.targetId.toString(),
                    spec.center.x.toString(),
                    spec.center.y.toString(),
                    spec.center.z.toString(),
                    spec.projectDir.x.toString(),
                    spec.projectDir.y.toString(),
                    spec.projectDir.z.toString(),
                    spec.radius.toString(),
                    spec.strength.toString(),
                    spec.maxDist.toString(),
                ),
            ),
        ).await<JsNumber>().toInt()
    }
}
