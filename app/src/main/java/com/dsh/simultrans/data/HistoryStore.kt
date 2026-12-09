package com.dsh.simultrans.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一轮对话：一句原文 + 它的译文。 */
data class HistoryEntry(
    val id: Long,
    val time: Long,
    val fromLabel: String,
    val toLabel: String,
    val source: String,
    val target: String,
    /** 仅用于界面：还在识别/翻译中的这一轮，不落盘 */
    val live: Boolean = false,
)

/** 翻译历史：一个 JSON 文件，最多保留 [MAX] 条；可导出为纯文本。 */
class HistoryStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "history.json")

    fun load(): List<HistoryEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                HistoryEntry(
                    id = o.optLong("id"),
                    time = o.optLong("time"),
                    fromLabel = o.optString("from"),
                    toLabel = o.optString("to"),
                    source = o.optString("source"),
                    target = o.optString("target"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(items: List<HistoryEntry>) {
        val arr = JSONArray()
        items.filterNot { it.live }.take(MAX).forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("time", e.time)
                    .put("from", e.fromLabel)
                    .put("to", e.toLabel)
                    .put("source", e.source)
                    .put("target", e.target)
            )
        }
        runCatching { file.writeText(arr.toString()) }
    }

    fun add(source: String, target: String, from: String, to: String): List<HistoryEntry> {
        if (source.isBlank() || target.isBlank()) return load()
        val now = System.currentTimeMillis()
        return addEntry(
            HistoryEntry(
                id = now,
                time = now,
                fromLabel = from,
                toLabel = to,
                source = source,
                target = target,
            )
        )
    }

    /**
     * 落盘一轮对话。id 由调用方给（同传里界面上的"正在识别"气泡沿用同一个 id，
     * 定稿时不会发生移除再插入的跳动）。
     */
    fun addEntry(entry: HistoryEntry): List<HistoryEntry> {
        if (entry.source.isBlank() || entry.target.isBlank()) return load()
        val list = (listOf(entry.copy(live = false)) + load()).take(MAX)
        save(list)
        return list
    }

    fun delete(id: Long): List<HistoryEntry> {
        val list = load().filterNot { it.id == id }
        save(list)
        return list
    }

    fun clear() {
        runCatching { file.delete() }
    }

    /** 导出成便于阅读、也便于再处理的纯文本（对话体）。 */
    fun exportText(): String {
        val items = load().sortedBy { it.time }
        if (items.isEmpty()) return ""
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val builder = StringBuilder()
        builder.append("同声译 · 对话记录\n")
        builder.append("导出时间：").append(stamp.format(Date())).append("\n")
        builder.append("共 ").append(items.size).append(" 轮\n")
        builder.append("────────────────────────\n")
        items.forEachIndexed { index, e ->
            builder.append("\n[").append(index + 1).append("] ")
                .append(stamp.format(Date(e.time)))
                .append("  ").append(e.fromLabel).append(" → ").append(e.toLabel).append("\n")
            builder.append("原文：").append(e.source).append("\n")
            builder.append("译文：").append(e.target).append("\n")
        }
        return builder.toString()
    }

    /** 导出用的建议文件名。 */
    fun suggestedFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault())
        return "同声译对话-${stamp.format(Date())}.txt"
    }

    private companion object {
        const val MAX = 300
    }
}
