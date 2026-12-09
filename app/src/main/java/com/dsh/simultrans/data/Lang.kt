package com.dsh.simultrans.data

/**
 * 支持的语言。
 *
 * @param code   内部短码（用于持久化）
 * @param label  界面上显示的中文名，同时作为提示词里的目标语言名
 * @param bcp47  语音识别 / TTS 使用的 BCP-47 语言标签
 * @param latin  是否使用拉丁字母（用于双向同传的方向判断）
 */
enum class Lang(
    val code: String,
    val label: String,
    val bcp47: String,
    val latin: Boolean = false,
) {
    ZH("zh", "中文", "zh-CN"),
    EN("en", "英语", "en-US", latin = true),
    JA("ja", "日语", "ja-JP"),
    KO("ko", "韩语", "ko-KR"),
    FR("fr", "法语", "fr-FR", latin = true),
    DE("de", "德语", "de-DE", latin = true),
    ES("es", "西班牙语", "es-ES", latin = true),
    PT("pt", "葡萄牙语", "pt-PT", latin = true),
    IT("it", "意大利语", "it-IT", latin = true),
    RU("ru", "俄语", "ru-RU"),
    AR("ar", "阿拉伯语", "ar-SA"),
    TH("th", "泰语", "th-TH"),
    VI("vi", "越南语", "vi-VN", latin = true),
    HI("hi", "印地语", "hi-IN");

    companion object {
        fun fromCode(code: String?): Lang = entries.firstOrNull { it.code == code } ?: ZH

        /** 界面下拉列表用（顺序即展示顺序）。 */
        fun labels(): List<String> = entries.map { it.label }

        fun fromLabel(label: String?): Lang = entries.firstOrNull { it.label == label } ?: ZH
    }
}
