package com.dsh.simultrans.data

/**
 * 支持的语言。
 *
 * @param code    内部短码（用于持久化）
 * @param label   界面上显示的中文名，同时作为提示词里的目标语言名
 * @param bcp47   语音识别 / TTS 使用的 BCP-47 语言标签
 * @param sample  试听这句话（用该语言写的一句自然话）
 * @param latin   是否使用拉丁字母（用于双向同传的方向判断）
 */
enum class Lang(
    val code: String,
    val label: String,
    val bcp47: String,
    val sample: String,
    val latin: Boolean = false,
) {
    ZH("zh", "中文", "zh-CN", "你好，这是语音试听", latin = false),
    EN("en", "英语", "en-US", "Hello, this is a voice test", latin = true),
    JA("ja", "日语", "ja-JP", "こんにちは、音声テストです"),
    KO("ko", "韩语", "ko-KR", "안녕하세요, 음성 테스트입니다"),
    FR("fr", "法语", "fr-FR", "Bonjour, ceci est un test de voix", latin = true),
    DE("de", "德语", "de-DE", "Hallo, das ist ein Sprachtest", latin = true),
    ES("es", "西班牙语", "es-ES", "Hola, esta es una prueba de voz", latin = true),
    PT("pt", "葡萄牙语", "pt-PT", "Olá, este é um teste de voz", latin = true),
    IT("it", "意大利语", "it-IT", "Ciao, questo è un test vocale", latin = true),
    RU("ru", "俄语", "ru-RU", "Здравствуйте, это проверка голоса"),
    AR("ar", "阿拉伯语", "ar-SA", "مرحبا، هذا اختبار صوتي"),
    TH("th", "泰语", "th-TH", "สวัสดี นี่คือการทดสอบเสียง"),
    VI("vi", "越南语", "vi-VN", "Xin chào, đây là bài kiểm tra giọng nói", latin = true),
    HI("hi", "印地语", "hi-IN", "नमस्ते, यह एक आवाज़ परीक्षण है");

    companion object {
        fun fromCode(code: String?): Lang = entries.firstOrNull { it.code == code } ?: ZH

        /** 界面下拉列表用（顺序即展示顺序）。 */
        fun labels(): List<String> = entries.map { it.label }

        fun fromLabel(label: String?): Lang = entries.firstOrNull { it.label == label } ?: ZH
    }
}
