package com.dsh.simultrans.translate

import com.dsh.simultrans.data.Lang

/**
 * 同传「自动方向」的决策逻辑，抽成纯函数便于单测。
 *
 * 用户只有一个按键、没有方向选择，靠两步实现自动：
 * 1. 先用一个语种去识别；听不到东西（引擎报没听清/没声音）就换另一种语言再听一次。
 * 2. 拿到文本后按书写系统判断它是哪一边的语言，另一边就是译文目标。
 */
object DirectionPlanner {

    /** 由识别文本决定 (源语言, 目标语言)。 */
    fun resolve(text: String, engineLang: Lang, a: Lang, b: Lang): Pair<Lang, Lang> {
        val from = if (text.isBlank()) engineLang else ScriptDetect.pickSource(text, a, b)
        val to = if (from == a) b else a
        return Pair(from, to)
    }

    /** 第一遍（attempt=0）没拿到文本时，是否换另一种语言再听一次。只重试一次。 */
    fun shouldRetryWithOther(attempt: Int, hasText: Boolean): Boolean = attempt == 0 && !hasText

    /** 给定当前识别语种，取语言对里的另一种。 */
    fun otherOf(engineLang: Lang, a: Lang, b: Lang): Lang = if (engineLang == a) b else a
}
