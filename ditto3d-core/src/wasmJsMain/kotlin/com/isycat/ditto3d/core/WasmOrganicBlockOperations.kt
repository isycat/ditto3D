@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

internal class WasmOrganicBlockOperations(private val actor: WasmSceneActor) : SceneOrganicBlockOperations {
    private fun payload(items: List<String>): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun evaluateBezierCurve(targetMeshId: Long, spec: BezierCurveSpec): Long {
        if (spec.points.size < 2) return 0L
        val args = mutableListOf(
            targetMeshId.toString(),
            spec.points.size.toString(),
            if (spec.cyclic) "1" else "0",
            spec.samplesPerSeg.toString(),
            spec.baseRadius.toString(),
            spec.sides.toString(),
            spec.profile.code.toString(),
            if (spec.fillCaps) "1" else "0",
        )
        spec.points.forEach { p ->
            args.add(p.pos.x.toString())
            args.add(p.pos.y.toString())
            args.add(p.pos.z.toString())
            args.add(p.radius.toString())
            args.add(p.tilt.toString())
        }
        return actor.worker.command("organicBezierCurve", payload(args)).await<JsNumber>().toDouble().toLong()
    }

    override suspend fun evaluateNurbsSurface(targetMeshId: Long, spec: NurbsSurfaceSpec): Long {
        if (spec.nu < 2 || spec.nv < 2 || spec.grid.size < spec.nu * spec.nv) return 0L
        val args = mutableListOf(
            targetMeshId.toString(),
            spec.nu.toString(),
            spec.nv.toString(),
            spec.degreeU.toString(),
            spec.degreeV.toString(),
            spec.resU.toString(),
            spec.resV.toString(),
        )
        for (i in 0 until spec.nu * spec.nv) {
            val p = spec.grid[i]
            args.add(p.pos.x.toString())
            args.add(p.pos.y.toString())
            args.add(p.pos.z.toString())
            args.add(p.weight.toString())
        }
        return actor.worker.command("organicNurbsSurface", payload(args)).await<JsNumber>().toDouble().toLong()
    }

    override suspend fun evaluateMetaballField(targetMeshId: Long, spec: MetaballFieldSpec): Long {
        if (spec.elements.isEmpty()) return 0L
        val args = mutableListOf(
            targetMeshId.toString(),
            spec.elements.size.toString(),
            spec.threshold.toString(),
            spec.voxelSize.toString(),
        )
        spec.elements.forEach { el ->
            args.add(el.kind.code.toString())
            args.add(el.centerOrA.x.toString())
            args.add(el.centerOrA.y.toString())
            args.add(el.centerOrA.z.toString())
            args.add(el.endOrRadii.x.toString())
            args.add(el.endOrRadii.y.toString())
            args.add(el.endOrRadii.z.toString())
            args.add(el.radius.toString())
            args.add("0")
            args.add(if (el.negative) "1" else "0")
        }
        return actor.worker.command("organicMetaballField", payload(args)).await<JsNumber>().toDouble().toLong()
    }
}
