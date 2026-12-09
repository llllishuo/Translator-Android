package com.dsh.simultrans

import com.dsh.simultrans.translate.AutoTranslateGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「边打边译」的触发条件。 */
class AutoTranslateGateTest {

    @Test
    fun `开了开关且文字够长才翻译`() {
        assertTrue(AutoTranslateGate.shouldTranslate(true, "今天开会", ""))
        assertTrue(AutoTranslateGate.shouldTranslate(true, "hi", ""))
    }

    @Test
    fun `关掉开关就不自动翻译`() {
        assertFalse(AutoTranslateGate.shouldTranslate(false, "今天开会", ""))
    }

    @Test
    fun `一个字太短不翻译`() {
        assertFalse(AutoTranslateGate.shouldTranslate(true, "会", ""))
        assertFalse(AutoTranslateGate.shouldTranslate(true, "  a ", ""))
    }

    @Test
    fun `同一段文字不重复请求`() {
        assertFalse(AutoTranslateGate.shouldTranslate(true, "今天开会", "今天开会"))
        assertFalse(AutoTranslateGate.shouldTranslate(true, "  今天开会 ", "今天开会"))
    }

    @Test
    fun `已有在途请求时不叠加`() {
        assertFalse(AutoTranslateGate.shouldTranslate(true, "今天开会", "", hasPending = true))
    }

    @Test
    fun `空文本不翻译`() {
        assertFalse(AutoTranslateGate.shouldTranslate(true, "", ""))
        assertFalse(AutoTranslateGate.shouldTranslate(true, "   ", ""))
    }
}
