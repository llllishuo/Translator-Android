package com.dsh.simultrans.translate

/**
 * 「边打边译」的触发条件（纯函数，便于单测）。
 *
 * DeepL 的手感是：打字停顿一下就自动翻译，不用点按钮。
 * 这里只决定"这一刻该不该发请求"，防抖由界面层的 Handler 负责。
 */
object AutoTranslateGate {

    /** 少于这个长度不翻译：一个字大概率还没打完，白花一次调用 */
    const val MIN_LENGTH = 2

    /**
     * @param enabled     用户是否开着「边打边译」
     * @param text        当前输入框里的文本
     * @param lastTranslated 上一次已经翻译过的原文（相同就不重复请求）
     * @param hasPending  是否已有正在进行的翻译（有就让它在途，不叠加）
     */
    fun shouldTranslate(
        enabled: Boolean,
        text: String,
        lastTranslated: String,
        hasPending: Boolean = false,
    ): Boolean {
        if (!enabled) return false
        if (hasPending) return false
        val trimmed = text.trim()
        if (trimmed.length < MIN_LENGTH) return false
        if (trimmed == lastTranslated.trim()) return false
        return true
    }
}
