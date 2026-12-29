package com.movtery.zalithlauncher.utils.skin

import com.google.gson.JsonObject
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.utils.path.UrlManager
import com.movtery.zalithlauncher.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.DownloadUtils
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class SkinFileDownloader {
    private val mClient = UrlManager.createOkHttpClient()

    /**
     * 尝试下载yggdrasil皮肤
     */
    @Throws(Exception::class)
    fun yggdrasil(url: String, skinFile: File, uuid: String) {
        yggdrasil(url, skinFile, null, uuid)
    }

    /**
     * Downloads the profile skin and, when [capeFile] is given and the profile
     * has a cape texture, the cape as well.
     */
    @Throws(Exception::class)
    fun yggdrasil(url: String, skinFile: File, capeFile: File?, uuid: String) {
        val profileJson = DownloadUtils.downloadString("${url.removeSuffix("/")}/session/minecraft/profile/$uuid")
        val profileObject = Tools.GLOBAL_GSON.fromJson(profileJson, JsonObject::class.java)
        val properties = profileObject.get("properties").asJsonArray
        val rawValue = properties.get(0).asJsonObject.get("value").asString

        val value = StringUtils.decodeBase64(rawValue)

        val valueObject = Tools.GLOBAL_GSON.fromJson(value, JsonObject::class.java)
        val textures = valueObject.get("textures").asJsonObject
        val skinUrl = textures.get("SKIN").asJsonObject.get("url").asString

        downloadSkin(skinUrl, skinFile)

        if (capeFile != null) {
            textures.get("CAPE")?.asJsonObject?.get("url")?.asString?.let { capeUrl ->
                runCatching { downloadSkin(capeUrl, capeFile) }
                    .onFailure { e ->
                        Logging.e("SkinFileDownloader", "Failed to download cape file", e)
                    }
            }
        }
    }

    private fun downloadSkin(url: String, skinFile: File) {
        skinFile.parentFile?.apply {
            if (!exists()) mkdirs()
        }

        val request = Request.Builder()
            .url(url)
            .build()

        mClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException("Unexpected code $response")
            }

            try {
                response.body?.byteStream()?.use { inputStream ->
                    FileOutputStream(skinFile).use { outputStream ->
                        val buffer = ByteArray(4096)
                        var bytesRead: Int
                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                            outputStream.write(buffer, 0, bytesRead)
                        }
                    }
                }
            } catch (e: Exception) {
                Logging.e("SkinFileDownloader", "Failed to download skin file", e)
            }
        }
    }
}