package com.movtery.zalithlauncher.plugins.renderer

import com.google.gson.JsonObject

/**
 * Local renderer plugin config (zip entry `config`, DataInputStream.readUTF
 * wrapped JSON).
 *
 * Supports both formats:
 *  - V1: pluginVersion / rendererId / rendererDisplayName / glName / eglName /
 *    boatEnv / pojavEnv / dlopenList
 *  - V2 (ZalithLauncher2): displayName / rendererId / rendererGLPath /
 *    rendererEGLPath / dlopenLibPaths / env (typed entries) / minMCVer / maxMCVer
 *
 * Gson populates fields by name and leaves absent ones null (despite Kotlin
 * nullability), so readers must normalize via the effective* values built in
 * RendererPluginManager.
 */
data class RendererConfig(
    val pluginVersion: Int,
    var rendererId: String,
    var rendererDisplayName: String,
    var glName: String,
    var eglName: String,
    val boatEnv: Map<String, String>,
    val pojavEnv: Map<String, String>,
    val dlopenList: List<String>?,
    // ---- Renderer Plugin V2 fields (null for V1 configs) ----
    var displayName: String? = null,
    var rendererGLPath: String? = null,
    var rendererEGLPath: String? = null,
    var dlopenLibPaths: List<String>? = null,
    var env: List<JsonObject>? = null,
    var minMCVer: String? = null,
    var maxMCVer: String? = null
)
