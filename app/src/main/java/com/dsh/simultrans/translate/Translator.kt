package com.dsh.simultrans.translate

import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.net.ApiConfig
import com.dsh.simultrans.net.LlmClient

/**
 * 翻译器：拼提示词、调模型、清洗结果。
 * 配置通过 lambda 读取，改设置后立即生效，无需重建对象。
 */
class Translator(
    private val configProvider: () -> ApiConfig,
    private val customPromptProvider: () -> String,
) {

    data class Result(val text: String, val from: Lang, val to: Lang) {
        val fromLabel: String get() = from.label
    }

    /**
     * 指定方向的翻译。
     * @param onProgress 收到**累计**文本时回调（用于界面边收边显示）
     */
    suspend fun translate(
        source: String,
        from: Lang,
        to: Lang,
        onProgress: (String) -> Unit = {},
    ): Result {
        val client = LlmClient(configProvider())
        val acc = StringBuilder()
        val text = client.complete(
            systemPrompt = systemPrompt(from, to),
            userText = source.trim(),
        ) { delta ->
            acc.append(delta)
            onProgress(acc.toString())
        }
        return Result(clean(text), from, to)
    }

    /**
     * **语言对互译**：不做方向选择——输入更像哪一边就翻成另一边。
     *
     * 这就是界面上的「中文 ⇄ 越南语」：打中文出越南语，打越南语出中文，
     * 不用切换左右。判断用 [DirectionPlanner.resolve]（书写系统，纯本地、零开销）。
     * 两种语言都是拉丁字母（如英语/越南语）时无法靠字形区分，按 [a] 当作原文。
     */
    suspend fun translateWithinPair(
        source: String,
        a: Lang,
        b: Lang,
        onProgress: (String) -> Unit = {},
    ): Result {
        val (from, to) = DirectionPlanner.resolve(source, a, a, b)
        return translate(source, from, to, onProgress)
    }

    /** 用当前配置做一次真实请求，返回 (结果, 耗时毫秒)。 */
    suspend fun testConnection(): Pair<String, Long> {
        val cfg = configProvider().copy(streaming = false, temperature = 0.0)
        val client = LlmClient(cfg)
        val started = System.currentTimeMillis()
        val text = client.complete(
            systemPrompt = "你是一名翻译，只输出译文，不要任何解释。",
            userText = "Good morning. 请翻译成中文。",
        )
        return clean(text) to (System.currentTimeMillis() - started)
    }

    fun systemPrompt(from: Lang, to: Lang): String {
        val custom = customPromptProvider().trim()
        if (custom.isNotEmpty()) return expand(custom, from, to)
        return """
            你是一名专业口译员兼笔译员，负责把${from.label}翻译成${to.label}。
            规则：
            1. 只输出译文本身：不要原文、不要解释、不要加引号、不要写「译文：」。
            2. 输入通常来自语音识别，可能有错别字、缺标点或口语重复，请按语境理解后译得通顺。
            3. 保留原文的换行、编号和列表结构；数字、人名、专有名词、代码与网址保持准确。
            4. 语气与原文一致：口语保持口语，正式保持正式，简洁不扩写。
            5. 如果原文已经是${to.label}，原样输出。
        """.trimIndent()
    }

    private fun expand(template: String, from: Lang, to: Lang): String = template
        .replace("{from}", from.label)
        .replace("{src}", from.label)
        .replace("{to}", to.label)
        .replace("{dst}", to.label)

    /** 去掉模型偶尔多给的外壳：代码块、`译文：` 前缀、整体包裹的引号。 */
    fun clean(raw: String): String {
        var text = raw.trim()
        if (text.length > 6 && text.startsWith("```") && text.endsWith("```")) {
            text = text.removePrefix("```").removeSuffix("```").trim()
            val newline = text.indexOf('\n')
            if (newline in 1..12) {
                val firstLine = text.substring(0, newline).trim()
                if (firstLine.none { it.isWhitespace() }) text = text.substring(newline + 1).trim()
            }
        }
        val prefixes = listOf(
            "**译文**：", "**译文**:", "**Translation**:", "**Translation**：",
            "译文：", "译文:", "翻译：", "翻译:", "Translation:", "Translation：",
        )
        for (prefix in prefixes) {
            if (text.startsWith(prefix)) {
                text = text.removePrefix(prefix).trim()
                break
            }
        }
        if (text.length >= 2) {
            val first = text.first()
            val last = text.last()
            val wrapped = (first == '「' && last == '」') ||
                (first == '“' && last == '”') ||
                (first == '『' && last == '』') ||
                (first == '"' && last == '"')
            if (wrapped) text = text.substring(1, text.length - 1).trim()
        }
        return text
    }
}
