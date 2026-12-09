package com.dsh.simultrans

import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.net.ApiConfig
import com.dsh.simultrans.translate.ScriptDetect
import com.dsh.simultrans.translate.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslatorTest {

    private fun translator(prompt: String = ""): Translator = Translator(
        configProvider = { ApiConfig("https://example.com/v1", "", "m", streaming = false) },
        customPromptProvider = { prompt },
    )

    @Test
    fun `去掉译文前缀与包裹引号`() {
        val t = translator()
        assertEquals("早上好", t.clean("译文：早上好"))
        assertEquals("早上好", t.clean("**译文**：早上好"))
        assertEquals("早上好", t.clean("“早上好”"))
        assertEquals("早上好", t.clean("「早上好」"))
        assertEquals("早上好", t.clean("  Translation: 早上好  "))
    }

    @Test
    fun `去掉代码块外壳`() {
        val t = translator()
        assertEquals("早上好", t.clean("```\n早上好\n```"))
        assertEquals("早上好", t.clean("```text\n早上好\n```"))
        // 正文里本来就有反引号时不误伤
        assertEquals("用 `npm i` 安装", t.clean("用 `npm i` 安装"))
    }

    @Test
    fun `普通文本原样保留`() {
        val t = translator()
        assertEquals("Good morning.", t.clean("  Good morning.  "))
    }

    @Test
    fun `提示词包含源语言与目标语言`() {
        val prompt = translator().systemPrompt(Lang.ZH, Lang.EN)
        assertTrue(prompt.contains(Lang.ZH.label))
        assertTrue(prompt.contains(Lang.EN.label))
        assertTrue(prompt.contains("只输出译文"))
    }

    @Test
    fun `自定义提示词支持占位符`() {
        val prompt = translator("把{from}翻译成{to}，只输出译文").systemPrompt(Lang.ZH, Lang.JA)
        assertEquals("把中文翻译成日语，只输出译文", prompt)
    }

    @Test
    fun `自动检测模式的提示词要求先判断语种`() {
        val prompt = translator().systemPromptAuto(Lang.JA)
        assertTrue(prompt.contains("自动判断"))
        assertTrue(prompt.contains(Lang.JA.label))
    }

    @Test
    fun `自动检测模式下自定义提示词的源语言占位符有兜底`() {
        val prompt = translator("把{from}翻译成{to}").systemPromptAuto(Lang.EN)
        assertEquals("把原文语言翻译成英语", prompt)
    }

    @Test
    fun `方向判断-中文说给中英卡`() {
        assertEquals(Lang.ZH, ScriptDetect.pickSource("今天天气不错", Lang.ZH, Lang.EN))
    }

    @Test
    fun `方向判断-英文说给中英卡`() {
        assertEquals(Lang.EN, ScriptDetect.pickSource("The weather is nice today", Lang.ZH, Lang.EN))
    }

    @Test
    fun `方向判断-日文不会误判成中文`() {
        assertEquals(Lang.JA, ScriptDetect.pickSource("こんにちは、元気ですか", Lang.ZH, Lang.JA))
    }

    @Test
    fun `方向判断-韩文与俄文`() {
        assertEquals(Lang.KO, ScriptDetect.pickSource("안녕하세요", Lang.KO, Lang.EN))
        assertEquals(Lang.RU, ScriptDetect.pickSource("Доброе утро", Lang.EN, Lang.RU))
    }

    @Test
    fun `方向判断-只有数字时回退到首选语言`() {
        assertEquals(Lang.ZH, ScriptDetect.pickSource("1234", Lang.ZH, Lang.EN))
    }
}
