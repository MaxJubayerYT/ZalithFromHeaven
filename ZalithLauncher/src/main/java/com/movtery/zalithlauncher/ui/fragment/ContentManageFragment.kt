package com.movtery.zalithlauncher.ui.fragment

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.movtery.anim.AnimPlayer
import com.movtery.anim.animations.Animations
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.databinding.FragmentContentManageBinding
import com.movtery.zalithlauncher.databinding.ItemContentManageBinding
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.feature.version.Version
import com.movtery.zalithlauncher.feature.version.VersionsManager
import com.movtery.zalithlauncher.feature.world.LevelDatParser
import com.movtery.zalithlauncher.task.Task
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.ui.dialog.TipDialog
import com.movtery.zalithlauncher.utils.ZHTools
import com.movtery.zalithlauncher.utils.content.ContentIconLoader
import com.movtery.zalithlauncher.utils.file.FileTools
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.contracts.OpenDocumentWithExtension
import net.kdt.pojavlaunch.utils.ZipUtils
import org.apache.commons.io.FileUtils
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.zip.ZipFile

/**
 * Centralized installed-content manager for resource packs, shader packs
 * and worlds inside the current version's game directory.
 *
 * Enable/disable conventions (all reversible renames/moves):
 *  - packs: `<name>.zip` <-> `<name>.zip.disabled` (Minecraft only loads .zip)
 *  - shader packs: same suffix convention (directories stay directories,
 *    suffix added to the folder name)
 *  - worlds: `saves/<world>` <-> `saves_disabled/<world>` (folder moved out
 *    of Minecraft's saves list)
 *
 * World names/gamemodes are read from each world's `level.dat` via
 * [LevelDatParser]. Imports validate archives (world zips must contain a
 * `level.dat`) and report failures instead of leaving broken entries behind.
 */
class ContentManageFragment : FragmentWithAnim(R.layout.fragment_content_manage) {

    companion object {
        const val TAG = "ContentManageFragment"
        const val BUNDLE_GAME_DIR = "game_dir"
        const val BUNDLE_TYPE = "type"
        const val TYPE_RESOURCE_PACKS = "resourcepacks"
        const val TYPE_SHADER_PACKS = "shaderpacks"
        const val TYPE_WORLDS = "saves"
    }

    private data class ContentItem(
        val displayName: String,
        val file: File,
        val enabled: Boolean,
        val meta: String,
        val icon: Bitmap? = null
    )

    private lateinit var binding: FragmentContentManageBinding
    private lateinit var gameDir: File
    private var type: String = TYPE_RESOURCE_PACKS
    private val items: MutableList<ContentItem> = ArrayList()
    private var installedVersions: List<Version> = emptyList()
    private lateinit var adapter: ContentAdapter
    private lateinit var openDocumentLauncher: ActivityResultLauncher<Any>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openDocumentLauncher = registerForActivityResult(OpenDocumentWithExtension("zip", true)) { uris: List<Uri>? ->
            uris?.let { importUris(it) }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentContentManageBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val bundle = arguments ?: throw NullPointerException("The argument is null!")
        gameDir = File(bundle.getString(BUNDLE_GAME_DIR) ?: throw IllegalStateException("game dir is not set"))
        type = bundle.getString(BUNDLE_TYPE) ?: TYPE_RESOURCE_PACKS

        binding.contentTitle.text = getString(
            when (type) {
                TYPE_SHADER_PACKS -> R.string.content_shaderpacks_title
                TYPE_WORLDS -> R.string.content_worlds_title
                else -> R.string.content_resourcepacks_title
            }
        )

        adapter = ContentAdapter(
            onToggle = { item, enabled -> toggleItem(item, enabled) },
            onDelete = { item -> confirmDelete(item) }
        )
        binding.contentRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.contentRecycler.adapter = adapter

        binding.returnButton.setOnClickListener { ZHTools.onBackPressed(requireActivity()) }
        binding.refreshButton.setOnClickListener { loadItems() }
        binding.importButton.setOnClickListener { openDocumentLauncher.launch("zip") }
        binding.downloadButton.setOnClickListener {
            ZHTools.swapFragmentWithAnim(
                this,
                DownloadFragment::class.java,
                DownloadFragment.TAG,
                null
            )
        }

        typeDir().mkdirs()
        loadVersions()
        loadItems()
    }

    /**
     * Version switcher: content is managed per installed Minecraft version,
     * switching the spinner retargets this screen at that version's game
     * directory (Copper-style instance content switching).
     */
    private fun loadVersions() {
        binding.versionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val version = installedVersions.getOrNull(position) ?: return
                val targetDir = version.getGameDir()
                if (targetDir.absolutePath != gameDir.absolutePath) {
                    gameDir = targetDir
                    typeDir().mkdirs()
                    loadItems()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        Task.runTask {
            VersionsManager.refresh(TAG)
            var list = VersionsManager.getVersions()
            var waited = 0
            while (list.isEmpty() && waited < 15) {
                Thread.sleep(200)
                list = VersionsManager.getVersions()
                waited++
            }
            list
        }.ended(TaskExecutors.getAndroidUI()) { list ->
            installedVersions = list.orEmpty()
            if (installedVersions.isEmpty()) {
                binding.versionSpinner.visibility = View.GONE
                return@ended
            }
            binding.versionSpinner.visibility = View.VISIBLE
            val names = installedVersions.map { it.getVersionName() }
            binding.versionSpinner.adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_dropdown_item,
                names
            )
            val initialIndex = installedVersions.indexOfFirst {
                it.getGameDir().absolutePath == gameDir.absolutePath
            }.takeIf { it >= 0 }
                ?: installedVersions.indexOfFirst {
                    it.getVersionName() == VersionsManager.getCurrentVersion()?.getVersionName()
                }.takeIf { it >= 0 }
                ?: 0
            binding.versionSpinner.setSelection(initialIndex)
        }.onThrowable { e ->
            Logging.e(TAG, "Failed to load versions for switcher", e)
            binding.versionSpinner.visibility = View.GONE
        }.execute()
    }

    private fun typeDir(): File = File(gameDir, type)

    private fun worldsDisabledDir(): File = File(gameDir, "saves_disabled")

    private fun loadItems() {
        Task.runTask {
            buildItems()
        }.ended(TaskExecutors.getAndroidUI()) { loaded ->
            items.clear()
            items.addAll(loaded.orEmpty())
            adapter.notifyDataSetChanged()
            binding.contentEmptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            binding.contentRecycler.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        }.onThrowable { e ->
            Logging.e(TAG, "Failed to load content list", e)
        }.execute()
    }

    private fun buildItems(): List<ContentItem> {
        return if (type == TYPE_WORLDS) buildWorldItems() else buildPackItems()
    }

    private fun buildPackItems(): List<ContentItem> {
        val dir = typeDir()
        if (!dir.exists()) return emptyList()
        val dateFormat = DateFormat.getDateInstance()
        return dir.listFiles().orEmpty()
            .filter { entry ->
                entry.isDirectory ||
                    entry.name.endsWith(".zip", ignoreCase = true) ||
                    entry.name.endsWith(".zip.disabled", ignoreCase = true)
            }
            .sortedBy { it.name.lowercase() }
            .map { entry ->
                val disabled = entry.name.endsWith(".disabled")
                val displayName = if (disabled) entry.name.removeSuffix(".disabled") else entry.name
                val size = if (entry.isDirectory) {
                    runCatching { FileUtils.sizeOfDirectory(entry) }.getOrDefault(0L)
                } else {
                    entry.length()
                }
                val meta = "${Formatter.formatShortFileSize(requireContext(), size)} · " +
                    dateFormat.format(Date(entry.lastModified()))
                ContentItem(displayName, entry, !disabled, meta, ContentIconLoader.loadLocalIcon(entry))
            }
    }

    private fun buildWorldItems(): List<ContentItem> {
        val dateFormat = DateFormat.getDateInstance()
        val result = ArrayList<ContentItem>()
        fun collect(dir: File, enabled: Boolean) {
            if (!dir.exists()) return
            dir.listFiles().orEmpty()
                .filter { it.isDirectory }
                .sortedBy { it.name.lowercase() }
                .forEach { worldDir ->
                    val info = LevelDatParser.parse(File(worldDir, "level.dat"))
                    val size = runCatching { FileUtils.sizeOfDirectory(worldDir) }.getOrDefault(0L)
                    val parts = ArrayList<String>()
                    parts += Formatter.formatShortFileSize(requireContext(), size)
                    info?.gameType?.let { gameType ->
                        parts += getString(
                            when (gameType) {
                                1 -> R.string.world_gamemode_creative
                                2 -> R.string.world_gamemode_adventure
                                3 -> R.string.world_gamemode_spectator
                                else -> R.string.world_gamemode_survival
                            }
                        )
                    }
                    info?.lastPlayed?.takeIf { it > 0 }?.let { lastPlayed ->
                        parts += dateFormat.format(Date(lastPlayed))
                    }
                    result += ContentItem(
                        displayName = info?.levelName?.takeIf { it.isNotBlank() } ?: worldDir.name,
                        file = worldDir,
                        enabled = enabled,
                        meta = parts.joinToString(" · "),
                        icon = ContentIconLoader.loadLocalIcon(worldDir)
                    )
                }
        }
        collect(File(gameDir, TYPE_WORLDS), enabled = true)
        collect(worldsDisabledDir(), enabled = false)
        return result
    }

    private fun toggleItem(item: ContentItem, enabled: Boolean) {
        Task.runTask {
            if (type == TYPE_WORLDS) {
                val targetDir = if (enabled) File(gameDir, TYPE_WORLDS) else worldsDisabledDir()
                targetDir.mkdirs()
                val target = File(targetDir, item.file.name)
                if (target.exists()) {
                    false
                } else {
                    FileUtils.moveDirectory(item.file, target)
                    true
                }
            } else {
                val targetName = if (enabled) {
                    item.file.name.removeSuffix(".disabled")
                } else {
                    item.file.name + ".disabled"
                }
                val target = File(item.file.parentFile, targetName)
                !target.exists() && item.file.renameTo(target)
            }
        }.ended(TaskExecutors.getAndroidUI()) { success ->
            if (success == true) {
                loadItems()
            } else {
                Toast.makeText(requireContext(), R.string.content_toggle_failed, Toast.LENGTH_SHORT).show()
                loadItems()
            }
        }.onThrowable { e ->
            Logging.e(TAG, "Failed to toggle content", e)
            Toast.makeText(requireContext(), R.string.content_toggle_failed, Toast.LENGTH_SHORT).show()
            loadItems()
        }.execute()
    }

    private fun confirmDelete(item: ContentItem) {
        TipDialog.Builder(requireContext())
            .setTitle(R.string.generic_warning)
            .setMessage(getString(R.string.content_delete_message, item.displayName))
            .setWarning()
            .setConfirm(R.string.generic_delete)
            .setConfirmClickListener {
                Task.runTask {
                    if (item.file.isDirectory) {
                        FileUtils.deleteDirectory(item.file)
                    } else {
                        FileUtils.deleteQuietly(item.file)
                    }
                    true
                }.ended(TaskExecutors.getAndroidUI()) {
                    loadItems()
                }.onThrowable { e ->
                    Logging.e(TAG, "Failed to delete content", e)
                    Tools.showErrorRemote(e)
                }.execute()
            }.showDialog()
    }

    private fun importUris(uris: List<Uri>) {
        val dialog = ZHTools.showTaskRunningDialog(requireContext())
        Task.runTask {
            if (type == TYPE_WORLDS) {
                importWorlds(uris)
            } else {
                val dir = typeDir()
                dir.mkdirs()
                uris.forEach { uri ->
                    FileTools.copyFileInBackground(requireContext(), uri, dir.absolutePath)
                }
            }
            true
        }.ended(TaskExecutors.getAndroidUI()) {
            Toast.makeText(requireContext(), R.string.content_imported, Toast.LENGTH_SHORT).show()
            loadItems()
        }.onThrowable { e ->
            Tools.showErrorRemote(e)
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            dialog.dismiss()
        }.execute()
    }

    private fun importWorlds(uris: List<Uri>) {
        val savesDir = File(gameDir, TYPE_WORLDS)
        savesDir.mkdirs()
        uris.forEach { uri ->
            val zipOnDisk = FileTools.copyFileInBackground(
                requireContext(), uri, requireContext().cacheDir.absolutePath
            )
            try {
                val baseName = FileTools.ensureValidFilename(zipOnDisk.nameWithoutExtension)
                var target = File(savesDir, baseName)
                var suffix = 1
                while (target.exists()) {
                    target = File(savesDir, "$baseName-$suffix")
                    suffix++
                }
                ZipFile(zipOnDisk).use { zip ->
                    ZipUtils.zipExtract(zip, "", target)
                }
                val levelDat = locateWorldLevelDat(target)
                if (levelDat == null) {
                    FileUtils.deleteDirectory(target)
                    throw IllegalArgumentException(getString(R.string.content_world_invalid_archive))
                }
            } finally {
                zipOnDisk.delete()
            }
        }
    }

    /**
     * Finds the extracted `level.dat`. Some world archives wrap the world in
     * an extra folder; in that case the inner folder is moved up into saves/.
     */
    private fun locateWorldLevelDat(target: File): File? {
        val direct = File(target, "level.dat")
        if (direct.exists()) return direct
        val savesDir = File(gameDir, TYPE_WORLDS)
        val child = target.listFiles().orEmpty()
            .firstOrNull { it.isDirectory && File(it, "level.dat").exists() }
            ?: return null
        var destination = File(savesDir, child.name)
        var suffix = 1
        while (destination.exists() && destination.absolutePath != child.absolutePath) {
            destination = File(savesDir, "${child.name}-$suffix")
            suffix++
        }
        FileUtils.moveDirectory(child, destination)
        FileUtils.deleteDirectory(target)
        return File(destination, "level.dat")
    }

    private inner class ContentAdapter(
        private val onToggle: (ContentItem, Boolean) -> Unit,
        private val onDelete: (ContentItem) -> Unit
    ) : RecyclerView.Adapter<ContentAdapter.ViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            return ViewHolder(
                ItemContentManageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            )
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(
            private val itemBinding: ItemContentManageBinding
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(item: ContentItem) {
                itemBinding.apply {
                    contentName.text = item.displayName
                    contentMeta.text = item.meta
                    if (item.icon != null) {
                        contentIcon.setImageBitmap(item.icon)
                        contentIcon.imageTintList = null
                    } else {
                        contentIcon.setImageResource(
                            when (type) {
                                TYPE_SHADER_PACKS -> R.drawable.ic_content_shader
                                TYPE_WORLDS -> R.drawable.ic_content_world
                                else -> R.drawable.ic_content_pack
                            }
                        )
                        val typedValue = android.util.TypedValue()
                        itemBinding.root.context.theme.resolveAttribute(
                            com.google.android.material.R.attr.colorPrimary, typedValue, true
                        )
                        contentIcon.imageTintList = ColorStateList.valueOf(typedValue.data)
                    }
                    enableSwitch.isChecked = item.enabled
                    enableSwitch.setOnCheckedChangeListener { _, checked ->
                        if (checked != item.enabled) {
                            onToggle(item, checked)
                        }
                    }
                    deleteButton.setOnClickListener { onDelete(item) }
                }
            }
        }
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.contentContainer, Animations.BounceInDown))
    }

    override fun slideOut(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.contentContainer, Animations.FadeOutUp))
    }
}
