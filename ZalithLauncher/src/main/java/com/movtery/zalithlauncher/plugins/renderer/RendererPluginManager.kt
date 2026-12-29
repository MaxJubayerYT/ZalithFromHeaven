package com.movtery.zalithlauncher.plugins.renderer

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import com.google.gson.JsonParser
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.feature.update.UpdateUtils
import com.movtery.zalithlauncher.renderer.Renderers
import com.movtery.zalithlauncher.utils.path.PathManager
import com.movtery.zalithlauncher.utils.stringutils.StringUtilsKt
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.ZipUtils
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipFile

/**
 * FCL、ZalithLauncher 渲染器插件，同时支持使用本地渲染器插件
 * [FCL Renderer Plugin](https://github.com/FCL-Team/FCLRendererPlugin)
 */
object RendererPluginManager {
    private val rendererPluginList: MutableList<RendererPlugin> = mutableListOf()
    private val apkRendererPluginList: MutableList<ApkRendererPlugin> = mutableListOf()
    private val localRendererPluginList: MutableList<LocalRendererPlugin> = mutableListOf()

    /**
     * 获取当前渲染器插件加载的所有渲染器
     */
    @JvmStatic
    fun getRendererList() = rendererPluginList

    /**
     * 移除某些已加载的渲染器
     */
    @JvmStatic
    fun removeRenderer(rendererPlugins: Collection<RendererPlugin>) {
        rendererPluginList.removeAll(rendererPlugins)
    }

    /**
     * 获取当前本地渲染器插件加载的所有渲染器
     */
    @JvmStatic
    fun getAllLocalRendererList() = localRendererPluginList

    /**
     * @return 是可用的
     */
    @JvmStatic
    fun isAvailable(): Boolean {
        return rendererPluginList.isNotEmpty()
    }

    /**
     * 当前选择的渲染器插件所加载的渲染器
     * 根据总渲染器管理者选择的渲染器的渲染器唯一标识符进行判断
     */
    @JvmStatic
    val selectedRendererPlugin: RendererPlugin?
        get() {
            val currentRenderer = runCatching {
                Renderers.getCurrentRenderer().getUniqueIdentifier()
            }.getOrNull()
            return rendererPluginList.find { it.uniqueIdentifier == currentRenderer }
        }

    /**
     * 清除渲染器插件
     */
    fun clearPlugin() {
        rendererPluginList.clear()
        apkRendererPluginList.clear()
        localRendererPluginList.clear()
    }

    /**
     * 当前渲染器插件是否带有配置项（软件式插件、白名单包名）
     */
    @JvmStatic
    fun getConfigurablePluginOrNull(rendererUniqueIdentifier: String): RendererPlugin? {
        val renderer = apkRendererPluginList.find { it.uniqueIdentifier == rendererUniqueIdentifier }
        return renderer?.takeIf { it.packageName in setOf(
                "com.bzlzhh.plugin.ngg",
                "com.bzlzhh.plugin.ngg.angleless",
                "com.fcl.plugin.mobileglues"
            ) }
    }

    /**
     * 解析 ZalithLauncher、FCL 渲染器插件
     */
    fun parseApkPlugin(context: Context, info: ApplicationInfo) {
        if (info.flags and ApplicationInfo.FLAG_SYSTEM == 0) {
            val metaData = info.metaData ?: return
            if (
                metaData.getBoolean("fclPlugin", false) ||
                metaData.getBoolean("zalithRendererPlugin", false)
            ) {
                val rendererString = metaData.getString("renderer") ?: return
                val des = metaData.getString("des") ?: return
                val pojavEnvString = metaData.getString("pojavEnv") ?: return
                val nativeLibraryDir = info.nativeLibraryDir
                val renderer = rendererString.split(":")

                var rendererId: String = renderer[0]
                val envList = mutableMapOf<String, String>()
                val dlopenList = mutableListOf<String>()
                pojavEnvString.split(":").forEach { envString ->
                    if (envString.contains("=")) {
                        val stringList = envString.split("=")
                        val key = stringList[0]
                        val value = stringList[1]
                        when (key) {
                            "POJAV_RENDERER" -> rendererId = value
                            "DLOPEN" -> {
                                value.split(",").forEach { lib ->
                                    dlopenList.add(lib)
                                }
                            }
                            "LIB_MESA_NAME", "MESA_LIBRARY" -> envList[key] = "$nativeLibraryDir/$value"
                            else -> envList[key] = value
                        }
                    }
                }

                val packageName = info.packageName

                val plugin = ApkRendererPlugin(
                    rendererId,
                    "$des (${
                        context.getString(
                            R.string.setting_renderer_from_plugins,
                            runCatching {
                                context.packageManager.getApplicationLabel(info)
                            }.getOrElse {
                                context.getString(R.string.generic_unknown)
                            }
                        )
                    })",
                    packageName,
                    renderer[1],
                    renderer[2].progressEglName(nativeLibraryDir),
                    nativeLibraryDir,
                    envList,
                    dlopenList,
                    packageName
                )

                rendererPluginList.add(plugin)
                apkRendererPluginList.add(plugin)
            } else {
                parseApkPluginV2(context, info, metaData)
            }
        }
    }

    /**
     * 解析 Renderer Plugin V2 插件 (ZalithLauncher2/FCL 格式)
     *
     * 元数据 `fclPlugin_V2` 是一个 string 资源 ID, 资源内容是 JSON 配置:
     * displayName / rendererId / rendererGLPath / rendererEGLPath /
     * dlopenLibPaths / env(typed) / minMCVer / maxMCVer。
     * 路径可用 `**|相对路径` 前缀, 解析时替换为插件 nativeLibraryDir 绝对路径。
     * env 条目按 type 折叠为默认生效的键值 (Normal/Toggleable=true 默认值 /
     * Selectable 默认选项 / Customizable 默认值)。
     */
    private fun parseApkPluginV2(context: Context, info: ApplicationInfo, metaData: Bundle) {
        val configResId = metaData.getInt("fclPlugin_V2", -1)
        if (configResId <= 0) return
        val configString = runCatching {
            context.packageManager.getResourcesForApplication(info).getString(configResId)
        }.getOrNull() ?: return
        val config = runCatching { JsonParser.parseString(configString).asJsonObject }
            .getOrElse { e ->
                Logging.e("RendererPluginV2", "Failed to parse config from ${info.packageName}", e)
                return
            }
        val nativeLibraryDir = info.nativeLibraryDir
        val rendererId = config.get("rendererId")?.asString ?: return
        val displayName = config.get("displayName")?.asString ?: info.packageName
        val glPath = config.get("rendererGLPath")?.asString
            ?.let { resolveV2Path(it, nativeLibraryDir) } ?: return
        val eglPath = config.get("rendererEGLPath")?.asString
            ?.let { resolveV2Path(it, nativeLibraryDir) } ?: ""
        val dlopenList = config.getAsJsonArray("dlopenLibPaths")
            ?.mapNotNull { element ->
                runCatching { resolveV2Path(element.asString, nativeLibraryDir) }.getOrNull()
            } ?: emptyList()
        val envMap = flattenV2Env(
            config.getAsJsonArray("env")?.mapNotNull { element ->
                runCatching { element.asJsonObject }.getOrNull()
            },
            nativeLibraryDir
        ).filterKeys { it != "POJAV_RENDERER" }

        val appLabel = runCatching { context.packageManager.getApplicationLabel(info) }
            .getOrElse { info.packageName }
        val plugin = ApkRendererPlugin(
            rendererId,
            "$displayName (${
                context.getString(
                    R.string.setting_renderer_from_plugins,
                    appLabel
                )
            })",
            info.packageName,
            glPath,
            eglPath,
            nativeLibraryDir,
            envMap,
            dlopenList,
            info.packageName
        )
        plugin.minMcVersion = config.get("minMCVer")?.asString
        plugin.maxMcVersion = config.get("maxMCVer")?.asString
        plugin.pluginVersionName = runCatching {
            context.packageManager.getPackageInfo(info.packageName, 0).versionName ?: ""
        }.getOrDefault("")

        rendererPluginList.add(plugin)
        apkRendererPluginList.add(plugin)
    }

    /** 将 `**|相对路径` 替换为基于 [baseDir] 的绝对路径, 其余路径原样返回。 */
    private fun resolveV2Path(path: String, baseDir: String): String {
        return if (path.startsWith("**|")) {
            File(baseDir, path.removePrefix("**|")).absolutePath
        } else {
            path
        }
    }

    /** 把 V2 typed env 列表折叠为生效的默认键值映射。 */
    private fun flattenV2Env(envList: List<com.google.gson.JsonObject>?, baseDir: String): Map<String, String> {
        if (envList == null) return emptyMap()
        val result = mutableMapOf<String, String>()
        envList.forEach { obj ->
            val key = obj.get("key")?.asString ?: return@forEach
            val type = obj.get("type")?.asString
            val value: String? = when (type) {
                "NormalEnv" -> obj.get("value")?.asString
                "ToggleableEnv" ->
                    if (obj.get("toggle")?.asBoolean != false) obj.get("value")?.asString else null
                "SelectableEnv" -> obj.getAsJsonObject("items")?.get("defaultValue")?.asString
                "CustomizableEnv" -> obj.get("defaultValue")?.asString?.takeIf { it.isNotBlank() }
                else -> when {
                    obj.has("items") ->
                        obj.getAsJsonObject("items")?.get("defaultValue")?.asString
                    obj.has("value") ->
                        if (obj.get("toggle")?.asBoolean != false) obj.get("value")?.asString else null
                    else -> obj.get("defaultValue")?.asString?.takeIf { it.isNotBlank() }
                }
            }
            value?.let { result[key] = resolveV2Path(it, baseDir) }
        }
        return result
    }

    /**
     * 从本地 `/files/renderer_plugins/` 目录下尝试解析渲染器插件
     * @return 是否是符合要求的插件
     *
     * 渲染器文件夹格式
     * renderer_plugins/
     * ----文件夹名称/
     * --------renderer_config.json (存放渲染器具体信息的配置文件)
     * --------libs/ (渲染器`.so`文件的存放目录)
     * ------------arm64-v8a/ (arm64架构)
     * ----------------渲染器库文件.so
     * ------------armeabi-v7a/ (arm32架构)
     * ----------------渲染器库文件.so
     * ------------x86/ (x86架构)
     * ----------------渲染器库文件.so
     * ------------x86_64/ (x86_64架构)
     * ----------------渲染器库文件.so
     */
    fun parseLocalPlugin(context: Context, directory: File): Boolean {
        val archModel: String = UpdateUtils.getArchModel(Architecture.getDeviceArchitecture()) ?: return false
        val libsDirectory: File = File(directory, "libs/$archModel").takeIf { it.exists() && it.isDirectory } ?: return false
        val rendererConfigFile: File = File(directory, "config").takeIf { it.exists() && it.isFile } ?: return false
        val rendererConfig: RendererConfig = runCatching {
            Tools.GLOBAL_GSON.fromJson(readLocalRendererPluginConfig(rendererConfigFile), RendererConfig::class.java)
        }.getOrElse { e ->
            Logging.e("LocalRendererPlugin", "Failed to parse the configuration file", e)
            return false
        }
        val uniqueIdentifier = directory.name
        rendererConfig.run {
            val libPath = libsDirectory.absolutePath

            // Normalize V1 (glName/pojavEnv/...) and V2 (rendererGLPath/env/...)
            // configs into effective values. Fields absent from the JSON are
            // null at runtime despite Kotlin types, hence the safe calls.
            val effectiveRendererId = rendererId?.takeIf { it.isNotBlank() } ?: return false
            val effectiveDisplayName = rendererDisplayName ?: displayName ?: "Unknown"
            val rawGlName = glName ?: rendererGLPath ?: return false
            val effectiveGlName = if (rendererGLPath != null) {
                resolveV2Path(rawGlName, libPath)
            } else {
                rawGlName
            }
            val rawEglName = eglName ?: rendererEGLPath ?: ""
            val effectiveEglName = when {
                rawEglName.isEmpty() -> ""
                rendererEGLPath != null -> resolveV2Path(rawEglName, libPath)
                    .let { resolved -> if (File(resolved).isAbsolute) resolved else File(libPath, resolved).absolutePath }
                else -> rawEglName.progressEglName(libPath)
            }
            val effectiveEnv = mutableMapOf<String, String>()
            pojavEnv?.let { effectiveEnv.putAll(it) }
            effectiveEnv.putAll(flattenV2Env(env, libPath))
            val effectiveDlopen = dlopenList
                ?: dlopenLibPaths?.map { resolveV2Path(it, libPath) }
                ?: emptyList()

            val plugin = LocalRendererPlugin(
                effectiveRendererId,
                "$effectiveDisplayName (${
                    context.getString(
                        R.string.setting_renderer_from_plugins,
                        uniqueIdentifier
                    )
                })",
                uniqueIdentifier,
                effectiveGlName,
                effectiveEglName,
                libPath,
                effectiveEnv.filterKeys { it != "POJAV_RENDERER" },
                effectiveDlopen,
                directory
            )
            plugin.minMcVersion = minMCVer
            plugin.maxMcVersion = maxMCVer
            plugin.pluginVersionName = pluginVersion.takeIf { it > 0 }?.toString() ?: ""

            rendererPluginList.add(plugin)
            localRendererPluginList.add(plugin)
        }
        return true
    }

    private fun String.progressEglName(libPath: String): String =
        if (startsWith("/")) "$libPath$this"
        else this

    private fun readLocalRendererPluginConfig(configFile: File): String {
        return FileInputStream(configFile).use { fileInputStream ->
            DataInputStream(fileInputStream).use { dataInputStream ->
                dataInputStream.readUTF()
            }
        }
    }

    /**
     * 导入本地渲染器插件
     */
    fun importLocalRendererPlugin(pluginFile: File): Boolean {
        if (!pluginFile.exists() || !pluginFile.isFile) {
            Logging.i("importLocalRendererPlugin", "The compressed file does not exist or is not a valid file.")
            return false
        }

        return try {
            ZipFile(pluginFile).use { pluginZip ->
                val configEntry = pluginZip.entries().asSequence().find { it.name == "config" }
                    ?: throw IllegalArgumentException("The plugin package does not meet the requirements!")

                pluginZip.getInputStream(configEntry).use { inputStream ->
                    DataInputStream(inputStream).use { dataInputStream ->
                        val configContent = dataInputStream.readUTF()
                        Tools.GLOBAL_GSON.fromJson(configContent, RendererConfig::class.java)
                    }
                }

                val pluginFolder = File(
                    PathManager.DIR_INSTALLED_RENDERER_PLUGIN,
                    StringUtilsKt.generateUniqueUUID(
                        { string ->
                            string.replace("-", "").substring(0, 8)
                        },
                        { uuid ->
                            File(PathManager.DIR_INSTALLED_RENDERER_PLUGIN, uuid).exists()
                        }
                    )
                )

                ZipUtils.zipExtract(pluginZip, "", pluginFolder)

                // Validate now (device ABI libs + GL library present) instead of
                // silently deleting the plugin on the next load.
                val archModel = UpdateUtils.getArchModel(Architecture.getDeviceArchitecture())
                    ?: throw IllegalArgumentException("Unsupported device architecture")
                val libsDir = File(pluginFolder, "libs/$archModel")
                if (!libsDir.isDirectory) {
                    throw IllegalArgumentException("Plugin has no native libraries for $archModel")
                }
                val parsedConfig = Tools.GLOBAL_GSON.fromJson(
                    readLocalRendererPluginConfig(File(pluginFolder, "config")),
                    RendererConfig::class.java
                )
                val rawGlName = parsedConfig.glName ?: parsedConfig.rendererGLPath
                    ?: throw IllegalArgumentException("Plugin config is missing the renderer GL library")
                val glCandidates = listOf(
                    File(libsDir, File(rawGlName.removePrefix("**|")).name),
                    File(resolveV2Path(rawGlName, libsDir.absolutePath))
                )
                if (glCandidates.none { it.exists() }) {
                    pluginFolder.deleteRecursively()
                    throw IllegalArgumentException("Plugin GL library not found: $rawGlName")
                }
            }
            true
        } catch (e: Exception) {
            Logging.i("importLocalRendererPlugin", "Error: ${e.message}")
            false
        }
    }
}