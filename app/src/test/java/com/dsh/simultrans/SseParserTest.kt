package com.dsh.simultrans

import com.dsh.simultrans.net.SseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    @Test
    fun `取出增量文本`() {
        val line = """data: {"choices":[{"delta":{"content":"你好"},"index":0}]}"""
        assertEquals("你好", SseParser.extractDelta(line))
    }

    @Test
    fun `忽略空增量与心跳`() {
        assertNull(SseParser.extractDelta(""": keep-alive"""))
        assertNull(SseParser.extractDelta("""data: {"choices":[{"delta":{"role":"assistant"}}]}"""))
        assertNull(SseParser.extractDelta("""data: {"choices":[{"delta":{"content":""}}]}"""))
        assertNull(SseParser.extractDelta("""event: ping"""))
    }

    @Test
    fun `识别 DONE`() {
        assertTrue(SseParser.isDone("data: [DONE]"))
        assertTrue(SseParser.isDone("data:[DONE]"))
        assertFalse(SseParser.isDone("""data: {"choices":[]}"""))
    }

    @Test
    fun `DONE 不产出内容`() {
        assertNull(SseParser.extractDelta("data: [DONE]"))
    }

    @Test
    fun `非流式响应取 message content`() {
        val body = """
            {"id":"x","choices":[{"index":0,"message":{"role":"assistant","content":"早上好"},"finish_reason":"stop"}]}
        """.trimIndent()
        assertEquals("早上好", SseParser.extractFull(body))
    }

    @Test
    fun `异常响应不会崩溃`() {
        assertNull(SseParser.extractFull("not json"))
        assertNull(SseParser.extractFull(""))
        assertNull(SseParser.extractDelta("""data: {"choices":"""))
    }
}
