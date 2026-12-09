package com.dsh.simultrans.net

import java.net.URI

/**
 * Base URL 归一化。
 *
 * 规则（覆盖 DeepSeek / OpenAI / 智谱 / 通义 / Ollama 等常见写法）：
 * - 只写域名：https://api.deepseek.com      → https://api.deepseek.com/v1/chat/completions
 * - 已带 API 根路径：https://api.deepseek.com/v1 → …/v1/chat/completions
 * - 已带完整端点：…/chat/completions        → 原样返回
 * - 特殊路径：https://open.bigmodel.cn/api/paas/v4 → …/api/paas/v4/chat/completions
 */
object Endpoint {

    fun chatUrl(baseUrl: String): String {
        var b = baseUrl.trim()
        require(b.isNotEmpty()) { "未配置 API 地址" }
        if (!b.startsWith("http://", ignoreCase = true) && !b.startsWith("https://", ignoreCase = true)) {
            b = "https://$b"
        }
        while (b.endsWith("/")) b = b.dropLast(1)

        if (b.lowercase().endsWith("/chat/completions")) return b

        val path = runCatching { URI(b).path.orEmpty() }.getOrDefault("")
        val hasApiPath = path.isNotBlank() && path != "/"
        return if (hasApiPath) "$b/chat/completions" else "$b/v1/chat/completions"
    }
}
