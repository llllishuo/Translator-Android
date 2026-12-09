package com.dsh.simultrans

import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.speech.RecognitionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语音识别的「语种可信度」与「语言惯性」策略。
 * 场景基准：我的语言 = 中文，对方语言 = 越南语（用户报的那个 bug）。
 */
class RecognitionPolicyTest {

    @Test
    fun `关闭自动识别只用自己的语言听`() {
        assertEquals(
            listOf(Lang.ZH),
            RecognitionPolicy.order(Lang.ZH, Lang.VI, Lang.ZH, autoDetect = false),
        )
    }

    @Test
    fun `开启自动识别时优先听我的语言`() {
        assertEquals(
            listOf(Lang.ZH, Lang.VI),
            RecognitionPolicy.order(Lang.ZH, Lang.VI, Lang.ZH, autoDetect = true),
        )
    }

    @Test
    fun `对方语言连击后优先听对方语言`() {
        assertEquals(
            listOf(Lang.VI, Lang.ZH),
            RecognitionPolicy.order(Lang.ZH, Lang.VI, Lang.VI, autoDetect = true),
        )
    }

    @Test
    fun `越南语引擎听中文得到的拉丁碎片不可信`() {
        // 用户报的现象：中文被越南语引擎识别成一串拉丁字母。
        // 引擎没给置信度时，「对方语言」要求至少 10 个字符才认。
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.VI, "hoi", -1f, Lang.ZH))
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.VI, "hoi nghi", -1f, Lang.ZH))
        // 给了置信度但不够高，同样不认
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.VI, "hoi nghi", 0.4f, Lang.ZH))
    }

    @Test
    fun `对方语言要求更高的置信度与长度`() {
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.VI, "xin", 0.9f, Lang.ZH))
        assertTrue(RecognitionPolicy.isTrustworthy(Lang.VI, "xin chào bạn", 0.9f, Lang.ZH))
        assertTrue(RecognitionPolicy.isTrustworthy(Lang.VI, "xin chào bạn ơi", -1f, Lang.ZH))
        // 同样的置信度，我的语言可以宽松一些
        assertTrue(RecognitionPolicy.isTrustworthy(Lang.ZH, "开会", 0.4f, Lang.ZH))
    }

    @Test
    fun `书写系统不匹配不可信`() {
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.ZH, "meeting", 0.9f, Lang.ZH))
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.VI, "今天开会", 0.9f, Lang.ZH))
    }

    @Test
    fun `低置信度不可信 未知置信度放行`() {
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.ZH, "今天开会", 0.1f, Lang.ZH))
        assertTrue(RecognitionPolicy.isTrustworthy(Lang.ZH, "今天开会", -1f, Lang.ZH))
        assertTrue(RecognitionPolicy.isTrustworthy(Lang.ZH, "今天开会", 0.8f, Lang.ZH))
    }

    @Test
    fun `太短的结果不可信`() {
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.ZH, "会", 0.9f, Lang.ZH))
        assertTrue(RecognitionPolicy.isTrustworthy(Lang.ZH, "开会", 0.9f, Lang.ZH))
    }

    @Test
    fun `对方语言要求更长 避免把碎片当成对方在说话`() {
        assertFalse(RecognitionPolicy.isTrustworthy(Lang.VI, "xin", 0.9f, Lang.ZH))
        assertTrue(RecognitionPolicy.isTrustworthy(Lang.VI, "xin chào bạn", 0.9f, Lang.ZH))
    }

    @Test
    fun `误判一次不会把首选语言带偏`() {
        val (preferred, streak) = RecognitionPolicy.nextPreferred(Lang.ZH, Lang.ZH, Lang.VI, 0)
        assertEquals(Lang.ZH, preferred)
        assertEquals(1, streak)
    }

    @Test
    fun `对方连续两次成功才真正切换首选`() {
        val (preferred, streak) = RecognitionPolicy.nextPreferred(Lang.ZH, Lang.ZH, Lang.VI, 1)
        assertEquals(Lang.VI, preferred)
        assertEquals(0, streak)
    }

    @Test
    fun `听到自己的语言立刻回到首选并清零`() {
        val (preferred, streak) = RecognitionPolicy.nextPreferred(Lang.ZH, Lang.VI, Lang.ZH, 1)
        assertEquals(Lang.ZH, preferred)
        assertEquals(0, streak)
    }
}
