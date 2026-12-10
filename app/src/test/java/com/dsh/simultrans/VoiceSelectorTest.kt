package com.dsh.simultrans

import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.speech.VoiceInfo
import com.dsh.simultrans.speech.VoiceSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 跨语种音色挑选：不同引擎的语言写法不一致，还要在离线/音质之间取舍。 */
class VoiceSelectorTest {

    private fun voice(
        name: String,
        tag: String,
        quality: Int = 300,
        needsNetwork: Boolean = false,
    ) = VoiceInfo(name = name, tag = tag, quality = quality, needsNetwork = needsNetwork)

    @Test
    fun `两字母与三字母写法都认`() {
        assertTrue(VoiceSelector.matches("vi-VN", Lang.VI))
        assertTrue(VoiceSelector.matches("vie-VN", Lang.VI))
        assertTrue(VoiceSelector.matches("zho-CN", Lang.ZH))
        assertTrue(VoiceSelector.matches("chi-TW", Lang.ZH))
        assertTrue(VoiceSelector.matches("cmn-Hans-CN", Lang.ZH))
        assertFalse(VoiceSelector.matches("en-US", Lang.ZH))
    }

    @Test
    fun `大小写与下划线写法兼容`() {
        assertTrue(VoiceSelector.matches("VI_vn", Lang.VI))
        assertTrue(VoiceSelector.matches("VOICE-JA-JP", Lang.JA).not())
    }

    @Test
    fun `完全一致的地区版本优先`() {
        val picked = VoiceSelector.pick(
            listOf(voice("a", "vi-XX"), voice("b", "vi-VN")),
            Lang.VI,
        )
        assertEquals("vi-VN", picked?.tag)
    }

    @Test
    fun `离线音色优先于在线音色`() {
        val picked = VoiceSelector.pick(
            listOf(
                voice("net", "vi-VN", quality = 500, needsNetwork = true),
                voice("local", "vi-VN", quality = 200, needsNetwork = false),
            ),
            Lang.VI,
        )
        assertEquals("local", picked?.name)
    }

    @Test
    fun `同为离线时音质高的优先`() {
        val picked = VoiceSelector.pick(
            listOf(voice("low", "vi-VN", quality = 200), voice("high", "vi-VN", quality = 400)),
            Lang.VI,
        )
        assertEquals("high", picked?.name)
    }

    @Test
    fun `没有该语种音色时返回空`() {
        assertNull(VoiceSelector.pick(listOf(voice("x", "en-US")), Lang.TH))
        assertNull(VoiceSelector.pick(emptyList(), Lang.ZH))
    }

    @Test
    fun `每个内置语种都能匹配到自己的 BCP-47 标签`() {
        Lang.entries.forEach { lang ->
            assertTrue("${lang.code} 未匹配 ${lang.bcp47}", VoiceSelector.matches(lang.bcp47, lang))
        }
    }

    @Test
    fun `主标签提取`() {
        assertEquals("vi", VoiceSelector.primaryOf("vi-VN"))
        assertEquals("vi", VoiceSelector.primaryOf("VI_vn"))
        assertEquals("zho", VoiceSelector.primaryOf("zho-CN"))
        assertEquals("", VoiceSelector.primaryOf(""))
    }
}
