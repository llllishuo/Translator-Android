package com.dsh.simultrans.speech

import com.dsh.simultrans.data.Lang

/** 一个可用音色（把系统 Voice 归一化成可测试的纯数据）。 */
data class VoiceInfo(
    val name: String,
    /** BCP-47 标签，如 "vi-VN"、"zho-CN" */
    val tag: String,
    /** 音质，越大越好 */
    val quality: Int,
    /** true = 需要联网合成 */
    val needsNetwork: Boolean,
)

/** 某语种在本机的语音包情况。 */
data class VoiceStatus(
    val lang: Lang,
    val voice: VoiceInfo?,
    val count: Int,
) {
    val installed: Boolean get() = voice != null
}

/**
 * 音色挑选：不同 TTS 引擎对语言的写法不一致（`zh` / `zho` / `chi`、`vi` / `vie`…），
 * 而且同一个语言可能有多个国家版本和在线/离线两种。这里做两件事：
 * 1. 判断某个音色是否属于目标语种（大小写、两字母/三字母写法都兼容）；
 * 2. 在候选里挑最合适的：语言完全一致 > 离线优先 > 音质高 > 名字稳定。
 */
object VoiceSelector {

    /** 每个语种可能出现的 ISO 639 主标签写法。 */
    private val aliases: Map<String, Set<String>> = mapOf(
        "zh" to setOf("zh", "zho", "chi", "cmn"),
        "en" to setOf("en", "eng"),
        "ja" to setOf("ja", "jpn"),
        "ko" to setOf("ko", "kor"),
        "fr" to setOf("fr", "fra", "fre"),
        "de" to setOf("de", "deu", "ger"),
        "es" to setOf("es", "spa"),
        "pt" to setOf("pt", "por"),
        "it" to setOf("it", "ita"),
        "ru" to setOf("ru", "rus"),
        "ar" to setOf("ar", "ara"),
        "th" to setOf("th", "tha"),
        "vi" to setOf("vi", "vie"),
        "hi" to setOf("hi", "hin"),
    )

    /** 取语言主标签（去掉国家/变体子标签，统一小写）。 */
    fun primaryOf(tag: String): String = tag
        .substringBefore('-')
        .substringBefore('_')
        .lowercase()

    /** 这个音色是不是目标语种。 */
    fun matches(tag: String, lang: Lang): Boolean {
        val primary = primaryOf(tag)
        if (primary.isEmpty()) return false
        return primary in (aliases[lang.code] ?: setOf(lang.code))
    }

    /** 挑最合适的音色；没有就返回 null。 */
    fun pick(voices: List<VoiceInfo>, lang: Lang): VoiceInfo? {
        val candidates = voices.filter { matches(it.tag, lang) }
        if (candidates.isEmpty()) return null
        val exact = lang.bcp47.lowercase()
        return candidates.sortedWith(
            compareByDescending<VoiceInfo> { it.tag.lowercase() == exact }
                .thenBy { it.needsNetwork }
                .thenByDescending { it.quality }
                .thenBy { it.name }
        ).first()
    }
}
