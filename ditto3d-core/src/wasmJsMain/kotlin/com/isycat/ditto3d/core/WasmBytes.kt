@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

fun ByteArray.toJsBytes(): JsAny = newBytes(size).also { array ->
    forEachIndexed { index, value -> setByte(array, index, value.toInt()) }
}

fun JsAny.toBytes(): ByteArray = ByteArray(length(this)) { getByte(this, it).toByte() }

fun FloatArray.toJsFloats(): JsAny = newFloats(size).also { array ->
    forEachIndexed { index, value -> setFloat(array, index, value) }
}

fun IntArray.toJsInts(): JsAny = newInts(size).also { array ->
    forEachIndexed { index, value -> setByte(array, index, value) }
}

private fun newFloats(size: Int): JsAny = js("new Float32Array(size)")
private fun newInts(size: Int): JsAny = js("new Int32Array(size)")
private fun setFloat(array: JsAny, index: Int, value: Float): Unit = js("{ array[index] = value; }")

private fun newBytes(size: Int): JsAny = js("new Uint8Array(size)")
private fun length(array: JsAny): Int = js("array.length")
private fun getByte(array: JsAny, index: Int): Int = js("array[index]")
private fun setByte(array: JsAny, index: Int, value: Int): Unit = js("{ array[index] = value; }")
