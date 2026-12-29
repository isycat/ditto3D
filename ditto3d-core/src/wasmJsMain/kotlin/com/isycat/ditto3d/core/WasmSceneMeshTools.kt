@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

internal class WasmSceneMeshTools(private val worker: WorkerScene) : SceneMeshTools {
    override suspend fun fitConstruction(meshId: Long, context: EditContext, kind: SceneObjectKind): ConstructionData? {
        val values = worker.fitConstruction(meshId.toString(), context.name, kind.name).await<JsArray<JsNumber>?>() ?: return null
        fun vector(at: Int) =
            Vec3(values[at]!!.toDouble().toFloat(), values[at + 1]!!.toDouble().toFloat(), values[at + 2]!!.toDouble().toFloat())
        return when (kind) {
            SceneObjectKind.ConstructionPlane -> ConstructionData.Plane(vector(0), vector(3))
            SceneObjectKind.ConstructionLine -> ConstructionData.Line(vector(0), vector(3))
            SceneObjectKind.ConstructionPoint -> ConstructionData.Point(vector(0))
            else -> null
        }
    }

    private suspend fun call(op: String, meshId: Long, vararg args: Double, data: JsAny? = null): Int {
        val values = JsArray<JsNumber>()
        args.forEachIndexed { index, value -> values[index] = value.toJsNumber() }
        return worker.meshTool(op, meshId.toString(), values, data).await<JsNumber>().toInt()
    }

    override suspend fun cleanMesh(meshId: Long, options: MeshCleanup) {
        call(
            "clean",
            meshId,
            options.mergeDistance?.toDouble() ?: -1.0,
            options.deleteLoose.flag(),
            options.fillHoles.flag(),
            options.dissolveAngle?.toDouble() ?: -1.0,
            options.recalculateNormals.flag(),
        )
    }
    override suspend fun assignFaceGroup(meshId: Long, groupId: Int): Pair<Int, Int> {
        val values = worker.assignFaceGroup(meshId.toString(), groupId).await<JsArray<JsNumber>>()
        return values[0]!!.toInt() to values[1]!!.toInt()
    }
    override suspend fun faceSetFromMask(meshId: Long, groupId: Int) = call("fromMask", meshId, groupId.toDouble())
    override suspend fun initFaceSets(meshId: Long) {
        call("initFaceSets", meshId)
    }
    override suspend fun selectFaceGroup(meshId: Long, groupId: Int, additive: Boolean) =
        call("selectFaceGroup", meshId, groupId.toDouble(), additive.flag())
    override suspend fun faceGroupAt(meshId: Long, triangle: Int) = call("faceGroupAt", meshId, triangle.toDouble())
    override suspend fun maskFaceGroup(meshId: Long, groupId: Int) {
        call("maskFaceGroup", meshId, groupId.toDouble())
    }
    override suspend fun setAlphaStencil(meshId: Long, width: Int, height: Int, alpha: FloatArray?) {
        call("alpha", meshId, width.toDouble(), height.toDouble(), data = alpha?.toJsFloats())
    }
    override suspend fun listSculptLayers(meshId: Long): SculptLayerStack {
        val request = JsArray<JsString>()
        request[0] = meshId.toString().toJsString()
        val rows = worker.command("sculptLayers", request).await<JsArray<JsString>>()
        val texts = List(rows.length) { rows[it].toString() }
        val layers = texts.drop(1).chunked(3) { (name, strength, muted) -> SculptLayerInfo(name, strength.toFloat(), muted != "0") }
        return SculptLayerStack(layers, texts.first().toInt())
    }
    override suspend fun addSculptLayer(meshId: Long, name: String) = call("addLayer", meshId, data = name.toJsString())
    override suspend fun setSculptLayerStrength(meshId: Long, index: Int, strength: Float) {
        call("layerStrength", meshId, index.toDouble(), strength.toDouble())
    }
    override suspend fun setSculptLayerMuted(meshId: Long, index: Int, muted: Boolean) {
        call("layerMuted", meshId, index.toDouble(), muted.flag())
    }
    override suspend fun mergeSculptLayer(meshId: Long, index: Int) = call("mergeLayer", meshId, index.toDouble()) != 0
    override suspend fun bakeSculptLayers(meshId: Long) = call("bakeLayers", meshId) != 0
    override suspend fun removeSculptLayer(meshId: Long, index: Int) = call("removeLayer", meshId, index.toDouble()) != 0
    override suspend fun moveSculptLayer(meshId: Long, fromIndex: Int, toIndex: Int) =
        call("moveLayer", meshId, fromIndex.toDouble(), toIndex.toDouble()) != 0
    override suspend fun setActiveSculptLayer(meshId: Long, index: Int) = call("activeLayer", meshId, index.toDouble()) != 0
}

private fun Boolean.flag() = if (this) 1.0 else 0.0
