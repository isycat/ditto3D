package com.isycat.ditto3d.core

/**
 * Pure `commonMain` seam interfaces defining the exact boundary between shared ditto3D
 * workspace/controller code and platform-specific implementations (JVM FFM + OpenGL vs
 * WasmJS `dittomesh` + WebGL2/WebGPU).
 *
 * Keeping these interfaces in `:ditto3d-core` allows a parallel web-port branch to build
 * `crates/dittomesh-wasm`, `:ditto3d-viewport/src/wasmJsMain`, `:ditto3d-editor/src/wasmJsMain`,
 * and `:ditto3d-web` without conflicting with active JVM desktop files.
 */
interface ViewportSurfaceBridge {
    val hasFrame: Boolean
    val supportsDirectGpu: Boolean
    fun invalidateScene()
    fun bumpSceneVersion()
}

interface PlatformFileBridge {
    suspend fun pickImportFile(extensions: List<String>): Pair<String, ByteArray>?
    suspend fun saveExportFile(suggestedName: String, bytes: ByteArray): Boolean
}

/**
 * Abstract capability probe for kernel backends (`JvmSceneActor` over FFM vs
 * `WasmSceneActor` over `wasm32-unknown-unknown` `dittomesh`).
 */
interface SceneBackendInfo {
    val platformName: String
    val supportsMultithreadedKernel: Boolean
    val supportsZeroCopyBufferView: Boolean
}

/**
 * Platform-neutral little-endian binary buffer reader replacing direct `java.lang.foreign.MemorySegment`
 * reads in shared geometry, measurement, construction, and overlay batch code.
 *
 * - JVM implementation: [JvmBinaryBufferView] backed directly by FFM `MemorySegment`.
 * - WasmJS implementation: backed directly by Wasm linear-memory `DataView` / `Int8Array`.
 */
interface BinaryBufferView {
    val byteSize: Long
    fun getByte(byteOffset: Long): Byte
    fun getShort(byteOffset: Long): Short
    fun getInt(byteOffset: Long): Int
    fun getFloat(byteOffset: Long): Float
}

/** Decoded top-down `0xAARRGGBB` image used for custom brush alphas, texture import, and PBR export. */
data class DecodedRgbaImage(val width: Int, val height: Int, val argb: IntArray) {
    override fun equals(other: Any?): Boolean = this === other || (
        other is DecodedRgbaImage &&
            width == other.width &&
            height == other.height &&
            argb.contentEquals(other.argb)
        )

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + argb.contentHashCode()
        return result
    }
}

/**
 * Platform image codec seam (PNG / WebP / TGA / JPG / BMP).
 * - JVM: Skia + pure-Kotlin TGA (`Ditto3dImageCodec`).
 * - WasmJS: browser `createImageBitmap` / `OffscreenCanvas.convertToBlob("image/webp")` + shared TGA.
 */
interface PlatformImageCodec {
    fun decode(bytes: ByteArray, fileName: String = ""): DecodedRgbaImage?
    fun encodePng(width: Int, height: Int, argb: IntArray): ByteArray?
    fun encodeWebp(width: Int, height: Int, argb: IntArray, quality: Int = 90): ByteArray?
}

/** Honest viewport telemetry reported by both OpenGL (`GL_TIME_ELAPSED`) and WebGPU/WebGL2 backends. */
data class ViewportFrameMetrics(
    val presentedFps: Int = 0,
    val windowDrawMs: Float = 0f,
    val gpuFrameMs: Float = 0f,
    val gpuName: String = "",
)

/**
 * Minimal lifecycle contract for hardware 3D viewport backends (`DirectGlTextureHost` on desktop
 * OpenGL, `WebGpuViewportHost` / `WebGl2ViewportHost` on WasmJS).
 */
interface ViewportGpuBackend {
    val backendName: String
    val metrics: ViewportFrameMetrics
    fun resize(widthPx: Int, heightPx: Int)
    fun dispose()
}
