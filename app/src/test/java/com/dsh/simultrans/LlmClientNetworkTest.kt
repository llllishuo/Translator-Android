package com.dsh.simultrans

import com.dsh.simultrans.net.ApiConfig
import com.dsh.simultrans.net.LlmClient
import com.dsh.simultrans.net.LlmException
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections

/**
 * 网络层端到端验证：本地起一个极简 HTTP 服务冒充 OpenAI 兼容接口，
 * 走真实 HttpURLConnection，检查请求体、流式拼接、非流式解析与错误文案。
 */
class LlmClientNetworkTest {

    private class MockResponse(
        val status: Int,
        val reason: String,
        val headers: List<Pair<String, String>>,
        val body: String,
    )

    private class MockServer(private val handler: (String, Map<String, String>, String) -> MockResponse) :
        AutoCloseable {

        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val seen = Collections.synchronizedList(mutableListOf<String>())

        val baseUrl: String = "http://127.0.0.1:${socket.localPort}/v1"
        val lastRequest: String get() = seen.lastOrNull().orEmpty()

        private val worker = Thread({ serve() }, "mock-openai").apply {
            isDaemon = true
            start()
        }

        private fun serve() {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: return
                runCatching { client.use(::handle) }
            }
        }

        private fun handle(connection: java.net.Socket) {
            val input = connection.getInputStream()
            val head = readHead(input).toString(Charsets.ISO_8859_1)
            val lines = head.split("\r\n").filter { it.isNotEmpty() }
            val requestLine = lines.firstOrNull().orEmpty()
            val headers = lines.drop(1).mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) null else line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
            }.toMap()

            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyBytes = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(bodyBytes, read, length - read)
                if (n < 0) break
                read += n
            }
            val body = bodyBytes.copyOf(read).toString(Charsets.UTF_8)
            seen.add(body)

            val response = handler(requestLine, headers, body)
            val out = connection.getOutputStream()
            val builder = StringBuilder()
            builder.append("HTTP/1.1 ${response.status} ${response.reason}\r\n")
            response.headers.forEach { (name, value) -> builder.append("$name: $value\r\n") }
            val bytes = response.body.toByteArray(Charsets.UTF_8)
            builder.append("Content-Length: ${bytes.size}\r\n")
            builder.append("Connection: close\r\n\r\n")
            out.write(builder.toString().toByteArray(Charsets.ISO_8859_1))
            out.write(bytes)
            out.flush()
        }

        override fun close() {
            runCatching { socket.close() }
            worker.interrupt()
        }
    }

    private fun config(baseUrl: String, streaming: Boolean) = ApiConfig(
        baseUrl = baseUrl,
        apiKey = "test-key",
        model = "mock-model",
        temperature = 0.2,
        streaming = streaming,
    )

    private fun sseResponse(vararg chunks: String): MockResponse {
        val payload = buildString {
            chunks.forEach { raw -> append("data: $raw\n\n") }
            append("data: [DONE]\n\n")
        }
        return MockResponse(
            status = 200,
            reason = "OK",
            headers = listOf("Content-Type" to "text/event-stream"),
            body = payload,
        )
    }

    private fun jsonResponse(body: String, status: Int = 200): MockResponse = MockResponse(
        status = status,
        reason = if (status == 200) "OK" else "Unauthorized",
        headers = listOf("Content-Type" to "application/json"),
        body = body,
    )

    @Test
    fun `流式响应按顺序拼接并逐段回调`() = runTest {
        MockServer { _, _, _ ->
            sseResponse(
                """{"choices":[{"delta":{"role":"assistant"}}]}""",
                """{"choices":[{"delta":{"content":"早上"}}]}""",
                """{"choices":[{"delta":{"content":"好，"}}]}""",
                """{"choices":[{"delta":{"content":"世界"}}]}""",
            )
        }.use { server ->
            val deltas = mutableListOf<String>()
            val text = LlmClient(config(server.baseUrl, streaming = true)).complete(
                systemPrompt = "you are a translator",
                userText = "Good morning, world",
                onDelta = { deltas += it },
            )

            assertEquals("早上好，世界", text)
            assertEquals(listOf("早上", "好，", "世界"), deltas)

            val request = JSONObject(server.lastRequest)
            assertEquals("mock-model", request.getString("model"))
            assertTrue(request.getBoolean("stream"))
            val messages = request.getJSONArray("messages")
            assertEquals(2, messages.length())
            assertEquals("system", messages.getJSONObject(0).getString("role"))
            assertEquals("you are a translator", messages.getJSONObject(0).getString("content"))
            assertEquals("user", messages.getJSONObject(1).getString("role"))
            assertEquals("Good morning, world", messages.getJSONObject(1).getString("content"))
        }
    }

    @Test
    fun `非流式响应解析 message content`() = runTest {
        val body = """{"choices":[{"index":0,"message":{"role":"assistant","content":"早上好"}}]}"""
        MockServer { _, _, _ -> jsonResponse(body) }.use { server ->
            val text = LlmClient(config(server.baseUrl, streaming = false)).complete("s", "u")
            assertEquals("早上好", text)
            assertEquals(false, JSONObject(server.lastRequest).getBoolean("stream"))
        }
    }

    @Test
    fun `服务器无视 stream 参数时仍能读出整段结果`() = runTest {
        val body = """{"choices":[{"message":{"role":"assistant","content":"整段返回"}}]}"""
        MockServer { _, _, _ -> jsonResponse(body) }.use { server ->
            val text = LlmClient(config(server.baseUrl, streaming = true)).complete("s", "u")
            assertEquals("整段返回", text)
        }
    }

    @Test
    fun `携带 Bearer 密钥`() = runTest {
        var auth = ""
        val body = """{"choices":[{"message":{"content":"ok"}}]}"""
        MockServer { _, headers, _ ->
            auth = headers["authorization"].orEmpty()
            jsonResponse(body)
        }.use { server ->
            LlmClient(config(server.baseUrl, streaming = false)).complete("s", "u")
            assertEquals("Bearer test-key", auth)
        }
    }

    @Test
    fun `401 给出可读的中文提示`() = runTest {
        val body = """{"error":{"message":"Incorrect API key provided","type":"invalid_request_error"}}"""
        MockServer { _, _, _ -> jsonResponse(body, status = 401) }.use { server ->
            val error = runCatching {
                LlmClient(config(server.baseUrl, streaming = false)).complete("s", "u")
            }.exceptionOrNull()

            assertTrue("应抛出 LlmException，实际：$error", error is LlmException)
            assertEquals(401, (error as LlmException).status)
            val message = error.message.orEmpty()
            assertTrue(message, message.contains("密钥无效"))
            assertTrue(message, message.contains("Incorrect API key provided"))
        }
    }

    @Test
    fun `空响应给出明确错误而不是空字符串`() = runTest {
        MockServer { _, _, _ -> sseResponse() }.use { server ->
            val error = runCatching {
                LlmClient(config(server.baseUrl, streaming = true)).complete("s", "u")
            }.exceptionOrNull()
            assertTrue(error is LlmException)
            assertTrue(error!!.message.orEmpty().contains("没有返回内容"))
        }
    }
}

/** 读到空行为止（HTTP 头结束于 \r\n\r\n）。 */
private fun readHead(input: InputStream): ByteArray {
    val buffer = ByteArrayOutputStream()
    var last4 = 0
    while (true) {
        val b = input.read()
        if (b < 0) break
        buffer.write(b)
        last4 = (last4 shl 8) or b
        if (last4 == 0x0D0A0D0A) break
    }
    return buffer.toByteArray()
}
