package com.dsh.simultrans.speech

import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.translate.ScriptDetect

/**
 * 「我的语言 / 对方语言」只有两种候选，但系统识别引擎一次只能听一种。
 * 这里决定：这一句按什么顺序去听、听回来的结果算不算数、下一句优先听哪种。
 *
 * 为什么需要「算不算数」：用错语言的引擎听语音，引擎往往**不会报错**，
 * 而是吐出一段另一种语言的乱码（例如越南语引擎听中文 → 一串拉丁字母）。
 * 如果直接拿去翻译，就会出现「我说中文，它按越南语翻」。
 */
object RecognitionPolicy {

    /** 短于此长度的结果太不可靠 */
    const val MIN_LENGTH = 2

    /** 「对方语言」的结果：引擎给了置信度时，要求至少这么长 */
    const val MIN_FOREIGN_LENGTH = 4

    /** 「对方语言」的结果：引擎没给置信度时，要求更长（否则中文被误识别成拉丁串太容易混过去） */
    const val MIN_FOREIGN_LENGTH_UNKNOWN = 10

    /** 「我的语言」：引擎给了置信度且低于此值时视为不可信（-1 表示没给，不做限制） */
    const val MIN_CONFIDENCE = 0.30f

    /** 「对方语言」要求更高置信度 */
    const val MIN_FOREIGN_CONFIDENCE = 0.50f

    /** 对方语言连续成功这么多次，才把「优先听的语言」切过去 */
    const val FOREIGN_STREAK_TO_SWITCH = 2

    /**
     * 这一句要按什么顺序尝试识别。
     * 注意回退项永远是「另一种语言」——首选已经切到对方语言时，回退的是我的语言，否则等于没有回退。
     */
    fun order(myLang: Lang, otherLang: Lang, preferred: Lang, autoDetect: Boolean): List<Lang> {
        if (!autoDetect) return listOf(myLang)
        val fallback = if (preferred == myLang) otherLang else myLang
        return listOf(preferred, fallback).distinct()
    }

    /**
     * 结果是否可信到可以直接拿去翻译。
     * @param confidence 引擎置信度，0~1；-1 表示引擎没给
     */
    fun isTrustworthy(lang: Lang, text: String, confidence: Float, myLang: Lang): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < MIN_LENGTH) return false
        if (!ScriptDetect.matches(lang, trimmed)) return false
        if (confidence >= 0f && confidence < MIN_CONFIDENCE) return false
        if (lang != myLang) {
            if (confidence >= 0f && confidence < MIN_FOREIGN_CONFIDENCE) return false
            val minLength = if (confidence >= 0f) MIN_FOREIGN_LENGTH else MIN_FOREIGN_LENGTH_UNKNOWN
            if (trimmed.length < minLength) return false
        }
        return true
    }

    /**
     * 采用某个语言的结果之后，「下一句优先听哪种语言」。
     *
     * - 听到的是我的语言 → 立刻回到我的语言，并清零对方连击；
     * - 听到的是对方语言 → 连击 +1，连击达到 [FOREIGN_STREAK_TO_SWITCH] 才真正切换，
     *   这样偶尔一次误判不会把后面的句子全带偏。
     */
    fun nextPreferred(
        myLang: Lang,
        preferred: Lang,
        used: Lang,
        foreignStreak: Int,
    ): Pair<Lang, Int> {
        if (used == myLang) return myLang to 0
        val streak = foreignStreak + 1
        return if (streak >= FOREIGN_STREAK_TO_SWITCH) used to 0 else preferred to streak
    }
}
