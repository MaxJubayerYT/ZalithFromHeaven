package com.movtery.zalithlauncher.utils.skin

import android.graphics.BitmapFactory
import com.google.gson.reflect.TypeToken
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.ui.view.SkinPreviewView
import com.movtery.zalithlauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import java.io.File
import java.util.UUID

/**
 * Local skin library: user-saved skins kept in `files/skins/` with a small
 * JSON index (`skins.json`). Adapted in spirit from Copper's SkinLibrary:
 * local (offline) accounts pick a library skin, which is then served to the
 * game by [LocalSkinServer] at launch.
 *
 * Blocking IO: call from a background thread.
 */
object SkinLibrary {

    data class Entry(
        val id: String,
        val name: String,
        val slim: Boolean,
        val fileName: String,
        val createdAt: Long
    )

    private val libraryDir: File
        get() = File(PathManager.DIR_FILE, "skins")

    private val metaFile: File
        get() = File(libraryDir, "skins.json")

    fun fileOf(entry: Entry): File = File(libraryDir, entry.fileName)

    fun list(): List<Entry> {
        val meta = metaFile
        if (!meta.isFile) return emptyList()
        return runCatching {
            Tools.GLOBAL_GSON.fromJson<List<Entry>>(
                Tools.read(meta),
                object : TypeToken<List<Entry>>() {}.type
            ) ?: emptyList()
        }.getOrElse { e ->
            Logging.e("SkinLibrary", "Failed to read skin library index", e)
            emptyList()
        }.filter { fileOf(it).isFile }
            .sortedByDescending { it.createdAt }
    }

    fun importSkin(source: File, displayName: String): Entry {
        libraryDir.mkdirs()
        val id = UUID.randomUUID().toString()
        val fileName = "$id.png"
        val target = File(libraryDir, fileName)
        FileUtils.copyFile(source, target)

        val slim = runCatching {
            BitmapFactory.decodeFile(target.absolutePath)
                ?.let { SkinPreviewView.detectSlimModel(it) } ?: false
        }.getOrDefault(false)

        val entry = Entry(
            id = id,
            name = displayName,
            slim = slim,
            fileName = fileName,
            createdAt = System.currentTimeMillis()
        )
        save(list() + entry)
        return entry
    }

    fun delete(entry: Entry) {
        runCatching { fileOf(entry).delete() }
        save(list().filter { it.id != entry.id })
    }

    private fun save(entries: List<Entry>) {
        runCatching {
            libraryDir.mkdirs()
            Tools.write(
                metaFile.absolutePath,
                Tools.GLOBAL_GSON.toJson(entries)
            )
        }.onFailure { e ->
            Logging.e("SkinLibrary", "Failed to save skin library index", e)
        }
    }
}
