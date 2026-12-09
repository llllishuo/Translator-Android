package com.dsh.simultrans.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.dsh.simultrans.R
import com.dsh.simultrans.data.HistoryEntry
import com.dsh.simultrans.data.HistoryStore
import com.dsh.simultrans.databinding.ActivityHistoryBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * 历史记录：与同传页同一个对话气泡列表（原文 + 译文对照），
 * 支持导出成 txt（系统文件选择器）、分享、清空、长按删除单条。
 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var store: HistoryStore
    private lateinit var adapter: TurnAdapter

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri == null) return@registerForActivityResult
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(store.exportText().toByteArray(Charsets.UTF_8))
                }
                toast(getString(R.string.msg_exported))
            } catch (e: Exception) {
                toast(getString(R.string.msg_export_failed, e.message ?: ""))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        store = HistoryStore(this)
        adapter = TurnAdapter(
            onClick = { entry -> copyEntry(entry) },
            onLongClick = { entry -> confirmDelete(entry) },
        )

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_export -> {
                    exportToFile()
                    true
                }

                R.id.action_share -> {
                    share()
                    true
                }

                R.id.action_clear -> {
                    confirmClear()
                    true
                }

                else -> false
            }
        }

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        reload()
    }

    private fun applyInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun reload() {
        val items = store.load().sortedBy { it.time }
        adapter.submitList(items) {
            if (items.isNotEmpty()) binding.list.scrollToPosition(items.size - 1)
        }
        binding.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun exportToFile() {
        if (store.exportText().isBlank()) {
            toast(getString(R.string.msg_nothing_to_export))
            return
        }
        exportLauncher.launch(store.suggestedFileName())
    }

    private fun share() {
        val text = store.exportText()
        if (text.isBlank()) {
            toast(getString(R.string.msg_nothing_to_export))
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, getString(R.string.menu_share)))
    }

    private fun copyEntry(entry: HistoryEntry) {
        val manager = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        manager.setPrimaryClip(android.content.ClipData.newPlainText("translation", entry.target))
        toast(getString(R.string.msg_copied))
    }

    private fun confirmDelete(entry: HistoryEntry) {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.msg_delete_confirm)
            .setPositiveButton(R.string.delete) { _, _ ->
                store.delete(entry.id)
                reload()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.msg_clear_confirm)
            .setPositiveButton(R.string.confirm) { _, _ ->
                store.clear()
                reload()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toast(message: String) {
        if (message.isBlank()) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
