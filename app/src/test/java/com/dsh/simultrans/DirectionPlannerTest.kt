package com.dsh.simultrans

import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.translate.DirectionPlanner
import com.dsh.simultrans.translate.ScriptDetect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同传「自动语种 / 自动方向」的决策逻辑。 */
class DirectionPlannerTest {

    @Test
    fun `中文说话 → 原文中文 目标英语`() {
        val (from, to) = DirectionPlanner.resolve("今天下午三点开会", Lang.ZH, Lang.ZH, Lang.EN)
        assertEquals(Lang.ZH, from)
        assertEquals(Lang.EN, to)
    }

    @Test
    fun `英文说话 → 原文英语 目标中文`() {
        val (from, to) = DirectionPlanner.resolve("Let's meet at three", Lang.ZH, Lang.ZH, Lang.EN)
        assertEquals(Lang.EN, from)
        assertEquals(Lang.ZH, to)
    }

    @Test
    fun `日英混对里出现假名判成日语`() {
        val (from, to) = DirectionPlanner.resolve("こんにちは", Lang.EN, Lang.EN, Lang.JA)
        assertEquals(Lang.JA, from)
        assertEquals(Lang.EN, to)
    }

    @Test
    fun `空文本回退到当前识别语种`() {
        val (from, to) = DirectionPlanner.resolve("", Lang.EN, Lang.ZH, Lang.EN)
        assertEquals(Lang.EN, from)
        assertEquals(Lang.ZH, to)
    }

    @Test
    fun `语言对里出现第三门语言时按书写系统落到对应一侧`() {
        // 语言对是中文 ⇄ 越南语，输入英文：属于拉丁字母，落到越南语一侧 → 译成中文
        val (from, to) = DirectionPlanner.resolve("hello world", Lang.ZH, Lang.ZH, Lang.VI)
        assertEquals(Lang.VI, from)
        assertEquals(Lang.ZH, to)
    }

    @Test
    fun `中文打成越南语在前也照样判成中文`() {
        // 用户把语言对设成 越南语 ⇄ 中文（左右顺序相反），输入中文仍应判成中文
        val (from, to) = DirectionPlanner.resolve("好的", Lang.VI, Lang.VI, Lang.ZH)
        assertEquals(Lang.ZH, from)
        assertEquals(Lang.VI, to)
    }
    @Test
    fun `只有数字时回退到语言对的第一个`() {
        val (from, to) = DirectionPlanner.resolve("1234", Lang.EN, Lang.ZH, Lang.EN)
        assertEquals(Lang.ZH, from)
        assertEquals(Lang.EN, to)
    }

    @Test
    fun `第一遍没拿到文本才换语言重试 且只重试一次`() {
        assertTrue(DirectionPlanner.shouldRetryWithOther(attempt = 0, hasText = false))
        assertFalse(DirectionPlanner.shouldRetryWithOther(attempt = 1, hasText = false))
        assertFalse(DirectionPlanner.shouldRetryWithOther(attempt = 0, hasText = true))
    }

    @Test
    fun `换语言重试时取语言对里的另一种`() {
        assertEquals(Lang.EN, DirectionPlanner.otherOf(Lang.ZH, Lang.ZH, Lang.EN))
        assertEquals(Lang.ZH, DirectionPlanner.otherOf(Lang.EN, Lang.ZH, Lang.EN))
    }

    @Test
    fun `matches 用来避免拿另一种语言的中间结果去预译`() {
        assertTrue(ScriptDetect.matches(Lang.ZH, "今天开会"))
        assertFalse(ScriptDetect.matches(Lang.ZH, "meeting today"))
        assertTrue(ScriptDetect.matches(Lang.EN, "meeting today"))
        assertFalse(ScriptDetect.matches(Lang.JA, "meeting today"))
        assertTrue(ScriptDetect.matches(Lang.KO, "안녕하세요"))
    }

    @Test
    fun `guess 只对非拉丁文字可靠`() {
        assertEquals(Lang.ZH, ScriptDetect.guess("今天下午三点"))
        assertEquals(Lang.KO, ScriptDetect.guess("안녕하세요"))
        assertEquals(Lang.RU, ScriptDetect.guess("Доброе утро"))
        assertNull(ScriptDetect.guess("hello world"))
    }
}
