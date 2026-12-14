@file:OptIn(ExperimentalWasmJsInterop::class, kotlin.js.ExperimentalJsExport::class)

package com.isycat.dittomat.worker

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.ConstructionMesh
import com.isycat.ditto3d.core.ConstructionSelection
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WasmBinaryBufferView

/** The scene worker holds the kernel views for the duration of this synchronous call. */
@JsExport
fun fitConstructionSelection(memory: JsAny, viewsAddress: Int, triangleFaces: Int, context: String, kind: String): JsArray<JsNumber>? {
    // wasm32 DmRenderView, DmEditOverlayView, and dm_mesh_tri_to_face's out_count.
    val views = WasmBinaryBufferView(memory, viewsAddress.toUInt(), 140L)
    fun field(pointer: Long, count: Long, stride: Int) =
        WasmBinaryBufferView(memory, views.getInt(pointer).toUInt(), views.getInt(count).toUInt().toLong() * stride)

    val mesh = ConstructionMesh(
        vertices = field(28, 36, 48),
        triangles = field(24, 40, 12),
        triangleFaces = WasmBinaryBufferView(memory, triangleFaces.toUInt(), views.getInt(136).toUInt().toLong() * 4),
    )
    val selection = ConstructionSelection(
        edgePairs = field(80, 88, 8),
        edgeFlags = field(84, 88, 1),
        vertexBits = field(96, 100, 8),
        faceBits = field(108, 104, 8),
    )
    val shape = selection.fit(mesh, EditContext.valueOf(context), SceneObjectKind.valueOf(kind)) ?: return null
    val values = JsArray<JsNumber>()
    fun append(v: Vec3) {
        values[values.length] = v.x.toDouble().toJsNumber()
        values[values.length] = v.y.toDouble().toJsNumber()
        values[values.length] = v.z.toDouble().toJsNumber()
    }

    when (shape) {
        is ConstructionData.Plane -> {
            append(shape.origin)
            append(shape.normal)
        }
        is ConstructionData.Line -> {
            append(shape.origin)
            append(shape.direction)
        }
        is ConstructionData.Point -> append(shape.position)
    }
    return values
}
