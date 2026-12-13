package com.isycat.ditto3d.core

/**
 * Pure `commonMain` seam interfaces defining the exact boundary between shared ditto3D
 * workspace/controller code and platform-specific implementations (JVM FFM + OpenGL vs
 * WasmJS `dittomesh` + WebGL2/WebGPU).
 *
 * Keeping these interfaces in `:ditto3d-core` allows a parallel web-port branch to build
 * `:ditto3d-web` and `wasmJsMain` implementations without conflicting with active JVM
 * editor UI files.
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
 * Abstract capability probe for kernel backends (`JvmSceneActor` over FFM vs future
 * `WasmSceneActor` over `wasm32-unknown-unknown` `dittomesh`).
 */
interface SceneBackendInfo {
    val platformName: String
    val supportsMultithreadedKernel: Boolean
    val supportsZeroCopyBufferView: Boolean
}
