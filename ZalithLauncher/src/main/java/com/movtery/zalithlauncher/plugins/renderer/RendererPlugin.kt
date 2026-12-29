package com.movtery.zalithlauncher.plugins.renderer

abstract class RendererPlugin(
    val id: String,
    val displayName: String,
    val uniqueIdentifier: String,
    val glName: String,
    val eglName: String,
    val path: String,
    val env: Map<String, String>,
    val dlopen: List<String>
) {
    /** Minimum supported Minecraft version (Renderer Plugin V2), null = unlimited. */
    var minMcVersion: String? = null

    /** Maximum supported Minecraft version (Renderer Plugin V2), null = unlimited. */
    var maxMcVersion: String? = null

    /** Plugin package/config version for display, empty when unknown. */
    var pluginVersionName: String = ""
}
