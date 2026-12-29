package com.movtery.zalithlauncher.utils.content

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.gson.JsonParser
import com.moandjiezana.toml.Toml
import java.io.File
import java.util.zip.ZipFile

/**
 * Loads local icons for installed content, following Copper's approach:
 *  - folders (shader packs, extracted resource packs, worlds): `pack.png`,
 *    then `icon.png` inside the folder
 *  - zips (resource/shader packs, world archives): `pack.png` / `icon.png`
 *    entries
 *  - jars (mods): the embedded icon referenced by `fabric.mod.json`
 *    (`icon`) or Forge's `mods.toml` (`logoFile`)
 *
 * Decoding is sampled down to at most [MAX_ICON_SIZE]px. Blocking IO:
 * call from a background thread. Returns null when no icon is found.
 */
object ContentIconLoader {
    private const val MAX_ICON_SIZE = 128
    private const val MAX_ENTRY_BYTES = 2L * 1024 * 1024

    fun loadLocalIcon(file: File): Bitmap? {
        return try {
            when {
                file.isDirectory -> loadFromDirectory(file)
                file.isFile -> loadFromArchive(file)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun loadFromDirectory(dir: File): Bitmap? {
        for (name in listOf("pack.png", "icon.png")) {
            val candidate = File(dir, name)
            if (candidate.isFile) {
                decodeSampled(candidate.readBytes())?.let { return it }
            }
        }
        return null
    }

    private fun loadFromArchive(file: File): Bitmap? {
        ZipFile(file).use { zip ->
            findEntryBitmap(zip, listOf("pack.png", "icon.png"))?.let { return it }

            // Jar mod descriptors.
            zip.getEntry("fabric.mod.json")?.let { entry ->
                runCatching {
                    val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    val icon = JsonParser.parseString(text).asJsonObject.get("icon")?.asString
                    if (!icon.isNullOrBlank()) {
                        findEntryBitmap(zip, listOf(icon.removePrefix("./")))
                    } else {
                        null
                    }
                }.getOrNull()?.let { return it }
            }
            for (descriptor in listOf("META-INF/mods.toml", "META-INF/neoforge.mods.toml")) {
                zip.getEntry(descriptor)?.let { entry ->
                    runCatching {
                        val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                        val logoFile = Toml().read(text).getTables("mods")
                            .firstOrNull()?.getString("logoFile")
                        if (!logoFile.isNullOrBlank()) {
                            findEntryBitmap(zip, listOf(logoFile))
                        } else {
                            null
                        }
                    }.getOrNull()?.let { return it }
                }
            }
        }
        return null
    }

    private fun findEntryBitmap(zip: ZipFile, entryNames: List<String>): Bitmap? {
        for (name in entryNames) {
            val entry = zip.getEntry(name) ?: continue
            if (entry.size > MAX_ENTRY_BYTES) continue
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            decodeSampled(bytes)?.let { return it }
        }
        return null
    }

    private fun decodeSampled(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_ICON_SIZE ||
            bounds.outHeight / sampleSize > MAX_ICON_SIZE
        ) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
