package com.movtery.zalithlauncher.ui.dialog

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.kdt.mcgui.ProgressLayout
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.databinding.DialogTaskManagerBinding
import com.movtery.zalithlauncher.databinding.ItemTaskManagerBinding
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper

/**
 * Task management panel.
 *
 * Reads live state from [ProgressKeeper] (the same registry that feeds the
 * old bottom loading bar): running tasks with real progress/messages plus
 * recently finished tasks. Background [com.movtery.zalithlauncher.task.Task]s
 * currently have no cancellation handle, so no cancel buttons are shown.
 */
class TaskManagerDialog(context: Context) : BottomSheetDialog(context) {

    private val binding: DialogTaskManagerBinding =
        DialogTaskManagerBinding.inflate(layoutInflater)
    private val adapter = TaskAdapter()

    private val refreshRunnable: Runnable = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }
    private val handler = Handler(Looper.getMainLooper())

    init {
        setContentView(binding.root)
        binding.taskRecycler.layoutManager = LinearLayoutManager(context)
        binding.taskRecycler.adapter = adapter
        setOnShowListener {
            refresh()
            handler.postDelayed(refreshRunnable, REFRESH_INTERVAL_MS)
        }
        setOnDismissListener {
            handler.removeCallbacks(refreshRunnable)
        }
    }

    private fun refresh() {
        val items = buildItems()
        adapter.submit(items)
        binding.taskEmptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun buildItems(): List<TaskItem> {
        val items = ArrayList<TaskItem>()
        ProgressKeeper.getProgressSnapshot().forEach { (key, state) ->
            items += TaskItem(
                key = key,
                title = labelForKey(key),
                message = messageFor(state.resid, state.varArg),
                percent = state.progress.coerceIn(0, 100),
                finished = false
            )
        }
        ProgressKeeper.getFinishedHistory().forEach { finished ->
            items += TaskItem(
                key = finished.key,
                title = labelForKey(finished.key),
                message = messageFor(finished.resid, finished.varArg),
                percent = 100,
                finished = true
            )
        }
        return items
    }

    private fun labelForKey(key: String): String {
        val resid = when (key) {
            ProgressLayout.DOWNLOAD_MINECRAFT -> R.string.task_manager_download_minecraft
            ProgressLayout.UNPACK_RUNTIME -> R.string.task_manager_unpack_runtime
            ProgressLayout.INSTALL_RESOURCE -> R.string.task_manager_install_resource
            ProgressLayout.LOGIN_ACCOUNT -> R.string.task_manager_login_account
            ProgressLayout.DOWNLOAD_VERSION_LIST -> R.string.task_manager_download_version_list
            ProgressLayout.CHECKING_MODS -> R.string.task_manager_checking_mods
            else -> return key
        }
        return context.getString(resid)
    }

    private fun messageFor(resid: Int, varArg: Array<out Any?>?): String {
        if (resid <= 0) return ""
        return try {
            if (varArg.isNullOrEmpty()) {
                context.getString(resid)
            } else {
                val safeArgs: Array<Any> = Array(varArg.size) { index -> varArg[index] ?: "" }
                context.getString(resid, *safeArgs)
            }
        } catch (e: Exception) {
            ""
        }
    }

    private data class TaskItem(
        val key: String,
        val title: String,
        val message: String,
        val percent: Int,
        val finished: Boolean
    )

    private inner class TaskAdapter : RecyclerView.Adapter<TaskAdapter.ViewHolder>() {
        private var items: List<TaskItem> = emptyList()

        fun submit(newItems: List<TaskItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            return ViewHolder(
                ItemTaskManagerBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            )
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(
            private val itemBinding: ItemTaskManagerBinding
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(item: TaskItem) {
                itemBinding.apply {
                    taskTitle.text = item.title
                    taskMessage.text = item.message
                    taskMessage.visibility = if (item.message.isEmpty()) View.GONE else View.VISIBLE
                    taskProgress.setProgressCompat(item.percent, true)
                    taskProgress.isIndeterminate = !item.finished && item.percent <= 0
                    taskPercent.text = itemBinding.root.context.getString(
                        R.string.task_manager_percent, item.percent
                    )
                    taskState.text = itemBinding.root.context.getString(
                        if (item.finished) R.string.task_manager_finished else R.string.task_manager_active
                    )
                }
            }
        }
    }

    companion object {
        private const val REFRESH_INTERVAL_MS = 800L
    }
}
