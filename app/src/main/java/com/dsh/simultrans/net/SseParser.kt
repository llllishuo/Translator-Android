package com.dsh.simultrans.net

import org.json.JSONObject

/**
 * OpenAI 兼容接口的响应解析（纯函数，便于单元测试）。
 */
object SseParser {

    /** 是否为流结束标记 `data: [DONE]`。 */
    fun isDone(line: String): Boolean {
        val t = line.trim()
        return t == "data: [DONE]" || t == "data:[DONE]"
    }

    /**
     * 从一条 SSE 行里取出增量文本。
     * 心跳行（`: keep-alive`）、空增量、非 data 行、以及 [DONE] 都返回 null。
     */
    fun extractDelta(line: String): String? {
        val t = line.trim()
        if (!t.startsWith("data:")) return null
        val payload = t.substring(5).trim()
        if (payload.isEmpty() || payload == "[DONE]") return null
        return runCatching {
            val choices = JSONObject(payload).optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: return null
            val content = delta.optString("content", "")
            if (content.isEmpty()) null else content
        }.getOrNull()
    }

    /** 非流式响应：取 `choices[0].message.content`。 */
    fun extractFull(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            val choices = JSONObject(body).optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val message = choices.optJSONObject(0)?.optJSONObject("message") ?: return null
            val content = message.optString("content", "")
            if (content.isEmpty()) null else content
        }.getOrNull()
    }
}
