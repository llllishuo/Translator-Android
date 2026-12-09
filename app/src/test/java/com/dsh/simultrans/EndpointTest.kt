package com.dsh.simultrans

import com.dsh.simultrans.data.Provider
import com.dsh.simultrans.net.Endpoint
import org.junit.Assert.assertEquals
import org.junit.Test

class EndpointTest {

    @Test
    fun `裸域名补 v1 与 chat completions`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            Endpoint.chatUrl("https://api.deepseek.com")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            Endpoint.chatUrl("https://api.openai.com/")
        )
    }

    @Test
    fun `已带 v1 只补路径`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            Endpoint.chatUrl("https://api.deepseek.com/v1")
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            Endpoint.chatUrl("http://127.0.0.1:11434/v1")
        )
    }

    @Test
    fun `特殊路径不重复插入 v1`() {
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            Endpoint.chatUrl("https://open.bigmodel.cn/api/paas/v4")
        )
        assertEquals(
            "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
            Endpoint.chatUrl("https://dashscope.aliyuncs.com/compatible-mode/v1")
        )
    }

    @Test
    fun `完整端点原样返回`() {
        assertEquals(
            "https://example.com/v1/chat/completions",
            Endpoint.chatUrl("https://example.com/v1/chat/completions")
        )
    }

    @Test
    fun `没写协议时自动补 https`() {
        assertEquals(
            "https://api.moonshot.cn/v1/chat/completions",
            Endpoint.chatUrl("api.moonshot.cn/v1")
        )
    }

    @Test
    fun `所有内置提供方的地址都能拼成合法端点`() {
        Provider.entries.filter { it != Provider.CUSTOM }.forEach { provider ->
            val url = Endpoint.chatUrl(provider.baseUrl)
            assertEquals("${provider.label} 端点", true, url.endsWith("/chat/completions"))
        }
    }
}
