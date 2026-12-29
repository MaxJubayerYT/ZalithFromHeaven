package com.movtery.zalithlauncher.ui.activity

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.databinding.ActivitySkinManageBinding
import com.movtery.zalithlauncher.feature.accounts.AccountUtils
import com.movtery.zalithlauncher.feature.accounts.AccountsManager
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.task.Task
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.ui.dialog.TipDialog
import com.movtery.zalithlauncher.ui.view.SkinPreviewView
import com.movtery.zalithlauncher.utils.ZHTools
import com.movtery.zalithlauncher.utils.path.UrlManager
import com.movtery.zalithlauncher.utils.skin.LocalSkinServer
import com.movtery.zalithlauncher.utils.skin.SkinLibrary
import net.kdt.pojavlaunch.value.MinecraftAccount
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.FileOutputStream
import java.text.DateFormat
import java.util.Date

/**
 * Skin & cape manager.
 *
 * Preview/import works for every account type. Applying is only offered
 * where the provider really supports it:
 *  - Microsoft: uploaded via the official Minecraft profile skins API
 *    (after refreshing the access token through the normal login flow).
 *  - Local: written to the launcher-local skin file.
 *  - Ely.by / external Yggdrasil: no public skin-upload API is available to
 *    this OAuth client, so the UI explains that and offers to open the
 *    provider website instead of showing a button that cannot work.
 */
class SkinManageActivity : BaseActivity() {

    companion object {
        const val EXTRA_UNIQUE_UUID = "unique_uuid"
        private const val ELY_SKIN_URL = "https://skinsystem.ely.by/skins/%s.png"
        private const val ELY_SKIN_UPLOAD_URL = "https://ely.by/skins/add"
        private const val MOJANG_SKIN_UPLOAD_URL = "https://api.minecraftservices.com/minecraft/profile/skins"
    }

    private lateinit var binding: ActivitySkinManageBinding
    private var accounts: List<MinecraftAccount> = emptyList()
    private var selectedAccount: MinecraftAccount? = null
    private var pendingSkinFile: File? = null
    private var applying = false
    private var elySkinFetchAttemptedFor: String? = null
    private var libraryEntries: List<SkinLibrary.Entry> = emptyList()
    private var suppressLibrarySelection = false

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { importSkin(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySkinManageBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.backButton.setOnClickListener { finish() }
        binding.accountSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                accounts.getOrNull(position)?.let { selectAccount(it) }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        binding.modelGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                binding.skinPreview.slimModel = checkedId == binding.modelSlim.id
            }
        }
        binding.librarySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressLibrarySelection) return
                val entry = libraryEntries.getOrNull(position) ?: return
                selectLibraryEntry(entry)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        binding.librarySaveButton.setOnClickListener { saveToLibrary() }
        binding.libraryDeleteButton.setOnClickListener { deleteSelectedLibrarySkin() }
        binding.importButton.setOnClickListener {
            importLauncher.launch(arrayOf("image/png", "image/jpeg"))
        }
        binding.applyButton.setOnClickListener { applySkin() }

        // Accounts are cached by AccountsManager; reload off the UI thread first.
        Task.runTask {
            AccountsManager.reload()
            AccountsManager.allAccounts
        }.ended(TaskExecutors.getAndroidUI()) { list ->
            setupAccounts(list.orEmpty())
        }.onThrowable { e ->
            Logging.e("SkinManageActivity", "Failed to load accounts", e)
            setupAccounts(emptyList())
        }.execute()
    }

    private fun setupAccounts(list: List<MinecraftAccount>) {
        accounts = list
        if (list.isEmpty()) {
            binding.skinStatusText.text = getString(R.string.skin_no_accounts)
            return
        }
        val preferredId = intent.getStringExtra(EXTRA_UNIQUE_UUID)
            ?: AccountsManager.currentAccount?.uniqueUUID
        val initialIndex = list.indexOfFirst { it.uniqueUUID == preferredId }.takeIf { it >= 0 } ?: 0
        val adapter = ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            list.map { it.username }
        )
        binding.accountSpinner.adapter = adapter
        binding.accountSpinner.setSelection(initialIndex)
        // setSelection triggers onItemSelected, which selects the account.
    }

    private fun selectAccount(account: MinecraftAccount) {
        selectedAccount = account
        pendingSkinFile = null
        binding.accountTypeText.text = getString(
            R.string.skin_account_type,
            account.username,
            AccountUtils.getAccountTypeName(this, account)
        )
        configureProviderActions(account)
        loadPreview()
    }

    private fun configureProviderActions(account: MinecraftAccount) {
        val isMicrosoft = AccountUtils.isMicrosoftAccount(account)
        val isElyBy = AccountUtils.isElyByAccount(account)
        val isLocal = AccountUtils.isNoLoginRequired(account)
        val canApplyInApp = isMicrosoft || isLocal

        binding.applyButton.visibility = if (canApplyInApp) View.VISIBLE else View.GONE
        binding.providerNoteText.visibility = if (canApplyInApp) View.GONE else View.VISIBLE
        binding.providerButton.visibility = if (canApplyInApp) View.GONE else View.VISIBLE

        // The skin library is a local-account feature (offline skins are
        // served to the game by LocalSkinServer at launch).
        val libraryVisibility = if (isLocal) View.VISIBLE else View.GONE
        binding.libraryLabel.visibility = libraryVisibility
        binding.libraryButtonsLayout.visibility = libraryVisibility
        binding.librarySpinner.visibility = if (isLocal && libraryEntries.isNotEmpty()) {
            View.VISIBLE
        } else {
            View.GONE
        }
        if (isLocal) {
            refreshLibrary()
        }

        when {
            isMicrosoft -> {
                binding.providerNoteText.text = getString(R.string.skin_microsoft_note)
            }
            isLocal -> {
                binding.providerNoteText.text = getString(R.string.skin_local_note)
            }
            isElyBy -> {
                binding.providerNoteText.text = getString(R.string.skin_elyby_note)
                binding.providerButton.text = getString(R.string.skin_open_elyby)
                binding.providerButton.setOnClickListener { ZHTools.openLink(this, ELY_SKIN_UPLOAD_URL) }
            }
            else -> {
                binding.providerNoteText.text = getString(R.string.skin_other_note)
                binding.providerButton.text = getString(R.string.skin_open_website)
                val website = account.otherBaseUrl?.takeIf { it.isNotBlank() }
                binding.providerButton.isEnabled = website != null
                binding.providerButton.setOnClickListener {
                    website?.let { ZHTools.openLink(this, it) }
                }
            }
        }
    }

    private fun loadPreview() {
        val account = selectedAccount ?: return
        pendingSkinFile = null
        val skinFile = account.skinFile
        val capeFile = account.capeFile

        val skinBitmap = if (skinFile.exists()) {
            runCatching { BitmapFactory.decodeFile(skinFile.absolutePath) }.getOrNull()
        } else {
            null
        }
        val capeBitmap = if (capeFile.exists()) {
            runCatching { BitmapFactory.decodeFile(capeFile.absolutePath) }.getOrNull()
        } else {
            null
        }

        binding.skinPreview.skinBitmap = skinBitmap
        binding.skinPreview.capeBitmap = capeBitmap
        if (skinBitmap != null) {
            setModelChecked(SkinPreviewView.detectSlimModel(skinBitmap))
        }
        binding.skinStatusText.text = getString(
            if (skinBitmap != null) R.string.skin_current_loaded else R.string.skin_not_set,
            if (capeBitmap != null) getString(R.string.skin_cape_available) else getString(R.string.skin_cape_none)
        )

        if (skinBitmap == null && AccountUtils.isElyByAccount(account) &&
            elySkinFetchAttemptedFor != account.uniqueUUID
        ) {
            elySkinFetchAttemptedFor = account.uniqueUUID
            fetchElySkin(account)
        }
    }

    private fun fetchElySkin(account: MinecraftAccount) {
        Task.runTask {
            val url = ELY_SKIN_URL.format(account.username)
            val request = Request.Builder().url(url).build()
            UrlManager.createOkHttpClient().newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    response.body?.byteStream()?.use { input ->
                        account.skinFile.parentFile?.mkdirs()
                        FileOutputStream(account.skinFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
            account.skinFile.exists()
        }.ended(TaskExecutors.getAndroidUI()) { success ->
            if (success == true && selectedAccount?.uniqueUUID == account.uniqueUUID) {
                loadPreview()
            }
        }.onThrowable { e ->
            Logging.e("SkinManageActivity", "Failed to fetch Ely.by skin", e)
        }.execute()
    }

    private fun importSkin(uri: Uri) {
        Task.runTask {
            val contentResolver = contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            } ?: throw IllegalArgumentException(getString(R.string.skin_import_failed))
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (!((width == 64 && height == 64) || (width == 64 && height == 32))) {
                throw IllegalArgumentException(getString(R.string.skin_invalid_size, width, height))
            }
            val tempFile = File(cacheDir, "imported_skin.png")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            } ?: throw IllegalArgumentException(getString(R.string.skin_import_failed))
            tempFile
        }.ended(TaskExecutors.getAndroidUI()) { file ->
            if (file == null) return@ended
            pendingSkinFile = file
            val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            binding.skinPreview.skinBitmap = bitmap
            if (bitmap != null) {
                setModelChecked(SkinPreviewView.detectSlimModel(bitmap))
            }
            binding.skinStatusText.text = getString(R.string.skin_imported_preview)
        }.onThrowable { e ->
            TipDialog.Builder(this)
                .setTitle(R.string.generic_error)
                .setMessage(e.message ?: getString(R.string.skin_import_failed))
                .setWarning()
                .setConfirm(android.R.string.ok)
                .showDialog()
        }.execute()
    }

    private fun refreshLibrary() {
        Task.runTask {
            SkinLibrary.list()
        }.ended(TaskExecutors.getAndroidUI()) { entries ->
            libraryEntries = entries.orEmpty()
            val isLocal = selectedAccount?.let { AccountUtils.isNoLoginRequired(it) } == true
            binding.librarySpinner.visibility =
                if (isLocal && libraryEntries.isNotEmpty()) View.VISIBLE else View.GONE
            binding.libraryDeleteButton.isEnabled = libraryEntries.isNotEmpty()
            if (libraryEntries.isEmpty()) return@ended
            suppressLibrarySelection = true
            binding.librarySpinner.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                libraryEntries.map { it.name }
            )
            binding.librarySpinner.post {
                suppressLibrarySelection = false
            }
        }.onThrowable { e ->
            Logging.e("SkinManageActivity", "Failed to load skin library", e)
        }.execute()
    }

    private fun selectLibraryEntry(entry: SkinLibrary.Entry) {
        val file = SkinLibrary.fileOf(entry)
        pendingSkinFile = file
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        binding.skinPreview.skinBitmap = bitmap
        setModelChecked(entry.slim)
        binding.skinStatusText.text = getString(R.string.skin_library_preview, entry.name)
    }

    private fun saveToLibrary() {
        val account = selectedAccount ?: return
        val source = pendingSkinFile ?: account.skinFile.takeIf { it.isFile } ?: run {
            Toast.makeText(this, R.string.skin_import_first, Toast.LENGTH_SHORT).show()
            return
        }
        val displayName = DateFormat.getDateTimeInstance().format(Date())
        Task.runTask {
            SkinLibrary.importSkin(source, displayName)
        }.ended(TaskExecutors.getAndroidUI()) {
            Toast.makeText(this, R.string.skin_library_saved, Toast.LENGTH_SHORT).show()
            refreshLibrary()
        }.onThrowable { e ->
            showSkinError(e)
        }.execute()
    }

    private fun deleteSelectedLibrarySkin() {
        val entry = libraryEntries.getOrNull(binding.librarySpinner.selectedItemPosition) ?: return
        TipDialog.Builder(this)
            .setTitle(R.string.generic_warning)
            .setMessage(getString(R.string.skin_library_delete_message, entry.name))
            .setWarning()
            .setConfirm(R.string.skin_library_delete)
            .setConfirmClickListener {
                Task.runTask {
                    SkinLibrary.delete(entry)
                    if (pendingSkinFile == SkinLibrary.fileOf(entry)) {
                        pendingSkinFile = null
                    }
                    true
                }.ended(TaskExecutors.getAndroidUI()) {
                    loadPreview()
                    refreshLibrary()
                }.onThrowable { e ->
                    showSkinError(e)
                }.execute()
            }.showDialog()
    }

    private fun setModelChecked(slim: Boolean) {
        binding.modelGroup.check(if (slim) binding.modelSlim.id else binding.modelClassic.id)
        binding.skinPreview.slimModel = slim
    }

    private fun applySkin() {
        val account = selectedAccount ?: return
        val pending = pendingSkinFile ?: run {
            Toast.makeText(this, R.string.skin_import_first, Toast.LENGTH_SHORT).show()
            return
        }
        if (applying) return
        when {
            AccountUtils.isMicrosoftAccount(account) -> applyMicrosoftSkin(account, pending)
            AccountUtils.isNoLoginRequired(account) -> applyLocalSkin(account, pending)
            else -> Unit // Apply is hidden for providers without an upload API.
        }
    }

    private fun applyLocalSkin(account: MinecraftAccount, pending: File) {
        applying = true
        Task.runTask {
            account.skinFile.parentFile?.mkdirs()
            FileUtils.copyFile(pending, account.skinFile)
            // Warm up the loopback skin server (RSA key generation) now so
            // the first game launch stays fast.
            runCatching { LocalSkinServer.prepare(account) }
            true
        }.ended(TaskExecutors.getAndroidUI()) {
            applying = false
            Toast.makeText(this, R.string.skin_apply_local_done, Toast.LENGTH_SHORT).show()
            loadPreview()
        }.onThrowable { e ->
            applying = false
            showSkinError(e)
        }.execute()
    }

    private fun applyMicrosoftSkin(account: MinecraftAccount, pending: File) {
        applying = true
        val progressDialog = ZHTools.createTaskRunningDialog(this)
        progressDialog.show()
        val slim = binding.skinPreview.slimModel
        // Refresh the Microsoft access token first (fills account.accessToken),
        // then upload. Mirrors the normal pre-launch login flow.
        AccountsManager.performLogin(
            this, account,
            {
                Task.runTask {
                    uploadSkinToMicrosoft(account, pending, slim)
                }.ended(TaskExecutors.getAndroidUI()) { success ->
                    progressDialog.dismiss()
                    applying = false
                    if (success == true) {
                        Task.runTask {
                            account.updateMicrosoftSkin()
                        }.ended(TaskExecutors.getAndroidUI()) {
                            pendingSkinFile = null
                            Toast.makeText(this, R.string.skin_apply_microsoft_done, Toast.LENGTH_SHORT).show()
                            loadPreview()
                        }.execute()
                    } else {
                        showSkinError(IllegalStateException(getString(R.string.skin_apply_microsoft_failed)))
                    }
                }.onThrowable { e ->
                    progressDialog.dismiss()
                    applying = false
                    showSkinError(e)
                }.execute()
            },
            { error ->
                progressDialog.dismiss()
                applying = false
                showSkinError(error)
            }
        )
    }

    private fun uploadSkinToMicrosoft(account: MinecraftAccount, pending: File, slim: Boolean): Boolean {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file", "skin.png",
                pending.asRequestBody("image/png".toMediaTypeOrNull())
            )
            .addFormDataPart("variant", if (slim) "slim" else "classic")
            .build()
        val request = Request.Builder()
            .url(MOJANG_SKIN_UPLOAD_URL)
            .header("Authorization", "Bearer ${account.accessToken}")
            .post(body)
            .build()
        return UrlManager.createOkHttpClient().newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Logging.e(
                    "SkinManageActivity",
                    "Microsoft skin upload failed: HTTP ${response.code}"
                )
            }
            response.isSuccessful
        }
    }

    private fun showSkinError(error: Throwable) {
        TipDialog.Builder(this)
            .setTitle(R.string.generic_error)
            .setMessage(error.message ?: getString(R.string.skin_apply_failed))
            .setWarning()
            .setConfirm(android.R.string.ok)
            .showDialog()
    }
}
