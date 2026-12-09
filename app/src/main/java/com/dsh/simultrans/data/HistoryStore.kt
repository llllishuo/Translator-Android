package com.dsh.simultrans.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryEntry(
    val id: Long,
    val time: Long,
    val fromLabel: String,
    val toLabel: String,
    val source: String,
    val target: String,
)

/** 翻译历史：一个 JSON 文件，最多保留 [MAX] 条。 */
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
        items.take(MAX).forEach { e ->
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
        val entry = HistoryEntry(
            id = System.currentTimeMillis(),
            time = System.currentTimeMillis(),
            fromLabel = from,
            toLabel = to,
            source = source,
            target = target,
        )
        val list = (listOf(entry) + load()).take(MAX)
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

    private companion object {
        const val MAX = 200
    }
}
