package com.dsh.simultrans.data

/**
 * 常见大模型服务商预设。全部走 OpenAI 兼容的 /chat/completions 协议，
 * 所以新增一家（或自建 vLLM / one-api 网关）只要填对 Base URL + 模型名即可。
 */
enum class Provider(
    val label: String,
    val baseUrl: String,
    val model: String,
    val needsKey: Boolean = true,
) {
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    MOONSHOT("Kimi 月之暗面", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
    ZHIPU("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
    SILICONFLOW("硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct"),
    DASHSCOPE("通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    OLLAMA("本地 Ollama", "http://127.0.0.1:11434/v1", "qwen2.5:7b", needsKey = false),
    CUSTOM("自定义（OpenAI 兼容）", "", "", needsKey = false);

    companion object {
        fun fromName(name: String?): Provider = entries.firstOrNull { it.name == name } ?: DEEPSEEK

        fun labels(): List<String> = entries.map { it.label }

        fun fromLabel(label: String?): Provider = entries.firstOrNull { it.label == label } ?: CUSTOM
    }
}
