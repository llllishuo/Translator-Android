package com.dsh.simultrans.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dsh.simultrans.R
import com.dsh.simultrans.data.HistoryEntry
import com.dsh.simultrans.databinding.ItemTurnBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 对话列表：每一条把「原文」和「译文」放在同一个气泡里对照显示。
 * 正在识别/翻译的那一轮（[HistoryEntry.live]）也走同一个布局，只是标一个跳动的小点。
 */
class TurnAdapter(
    private val onClick: ((HistoryEntry) -> Unit)? = null,
    private val onLongClick: ((HistoryEntry) -> Unit)? = null,
) : ListAdapter<HistoryEntry, TurnAdapter.ViewHolder>(DIFF) {

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    class ViewHolder(val binding: ItemTurnBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ItemTurnBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val context = holder.binding.root.context
        with(holder.binding) {
            liveDot.visibility = if (item.live) View.VISIBLE else View.GONE
            pair.text = if (item.fromLabel.isBlank()) {
                context.getString(R.string.translating_now)
            } else {
                context.getString(R.string.pair_arrow_dir, item.fromLabel, item.toLabel)
            }
            time.text = if (item.live) {
                context.getString(R.string.state_translating)
            } else {
                timeFormat.format(Date(item.time))
            }
            source.text = item.source.ifBlank { "…" }
            val hasTarget = item.target.isNotBlank()
            target.visibility = if (hasTarget) View.VISIBLE else View.GONE
            divider.visibility = if (hasTarget) View.VISIBLE else View.GONE
            target.text = item.target

            root.setOnClickListener { if (onClick != null && !item.live) onClick(item) }
            root.setOnLongClickListener {
                if (onLongClick != null && !item.live) onLongClick(item)
                onLongClick != null && !item.live
            }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<HistoryEntry>() {
            override fun areItemsTheSame(oldItem: HistoryEntry, newItem: HistoryEntry): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: HistoryEntry, newItem: HistoryEntry): Boolean =
                oldItem == newItem
        }
    }
}
