package com.dsh.simultrans.translate

import com.dsh.simultrans.data.Lang

/**
 * 语种判断：只看书写系统，纯本地、零网络开销。
 *
 * 同传靠它决定「这句说的是哪一边的语言」，从而自动选翻译方向。
 * 拉丁字母系（英/法/德/西/葡/意/越）之间无法靠字形区分，此时按传入的优先语言处理。
 */
object ScriptDetect {

    /** text 更像 a 还是更像 b；判断不出时返回 a。 */
    fun pickSource(text: String, a: Lang, b: Lang): Lang {
        if (a == b) return a
        val kana = count(text) { isKana(it) }
        val han = count(text) { isHan(it) }
        val latin = count(text) { isLatinLetter(it) }

        // 出现假名 → 一定是日语（中文里不会出现假名）
        if (kana > 0 && (a == Lang.JA || b == Lang.JA)) return Lang.JA

        val scoreA = scriptScore(a, text)
        val scoreB = scriptScore(b, text)
        return when {
            scoreA > scoreB -> a
            scoreB > scoreA -> b
            latin > 0 && a.latin -> a
            latin > 0 && b.latin -> b
            han > 0 && (a == Lang.ZH || b == Lang.ZH) -> if (a == Lang.ZH) a else b
            else -> a
        }
    }

    /** 这段文本是否像 [lang]：非拉丁语系看有没有对应字符，拉丁语系看有没有拉丁字母。 */
    fun matches(lang: Lang, text: String): Boolean {
        if (text.isBlank()) return false
        return if (lang.latin) text.any { isLatinLetter(it) } else scriptScore(lang, text) > 0
    }

    /** 猜源语言；只对非拉丁文字可靠，拉丁文字返回 null（由调用方显示「自动」）。 */
    fun guess(text: String): Lang? {
        if (text.isBlank()) return null
        var best: Lang? = null
        var bestScore = 0
        Lang.entries.filterNot { it.latin }.forEach { lang ->
            val score = scriptScore(lang, text)
            if (score > bestScore) {
                bestScore = score
                best = lang
            }
        }
        return if (bestScore > 0) best else null
    }

    private fun scriptScore(lang: Lang, text: String): Int {
        var score = 0
        for (c in text) {
            val hit = when (lang) {
                Lang.ZH -> isHan(c)
                Lang.JA -> isKana(c) || isHan(c)
                Lang.KO -> isHangul(c)
                Lang.RU -> isCyrillic(c)
                Lang.AR -> isArabic(c)
                Lang.TH -> c.code in 0x0E00..0x0E7F
                Lang.HI -> c.code in 0x0900..0x097F
                else -> false
            }
            if (hit) score++
        }
        return score
    }

    private inline fun count(text: String, predicate: (Char) -> Boolean): Int {
        var n = 0
        for (c in text) if (predicate(c)) n++
        return n
    }

    private fun isHan(c: Char): Boolean = c.code in 0x4E00..0x9FFF || c.code in 0x3400..0x4DBF

    private fun isKana(c: Char): Boolean = c.code in 0x3040..0x30FF

    private fun isHangul(c: Char): Boolean = c.code in 0xAC00..0xD7AF || c.code in 0x1100..0x11FF

    private fun isCyrillic(c: Char): Boolean = c.code in 0x0400..0x04FF

    private fun isArabic(c: Char): Boolean = c.code in 0x0600..0x06FF || c.code in 0x0750..0x077F

    private fun isLatinLetter(c: Char): Boolean =
        (c in 'a'..'z') || (c in 'A'..'Z') || c.code in 0x00C0..0x024F
}
