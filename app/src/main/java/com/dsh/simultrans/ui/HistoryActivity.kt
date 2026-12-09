package com.dsh.simultrans.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.dsh.simultrans.R
import com.dsh.simultrans.data.HistoryStore
import com.dsh.simultrans.databinding.ActivityHistoryBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var store: HistoryStore
    private lateinit var adapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        store = HistoryStore(this)
        adapter = HistoryAdapter(
            onClick = { entry ->
                val data = Intent()
                    .putExtra(EXTRA_SOURCE, entry.source)
                    .putExtra(EXTRA_TARGET, entry.target)
                    .putExtra(EXTRA_FROM, entry.fromLabel)
                    .putExtra(EXTRA_TO, entry.toLabel)
                setResult(RESULT_OK, data)
                finish()
            },
            onLongClick = { entry -> confirmDelete(entry.id) },
        )

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_clear) {
                confirmClear()
                true
            } else {
                false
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
        val items = store.load()
        adapter.submitList(items)
        binding.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun confirmDelete(id: Long) {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.msg_delete_confirm)
            .setPositiveButton(R.string.delete) { _, _ ->
                store.delete(id)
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

    companion object {
        const val EXTRA_SOURCE = "source"
        const val EXTRA_TARGET = "target"
        const val EXTRA_FROM = "from"
        const val EXTRA_TO = "to"
    }
}
