package com.dsh.simultrans.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.dsh.simultrans.util.DiagLog
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class ApiConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val temperature: Double = 0.3,
    val streaming: Boolean = true,
)

class LlmException(message: String, val status: Int? = null) : Exception(message)

/**
 * 极简 OpenAI 兼容客户端：只用 HttpURLConnection + org.json，不引入额外网络库。
 * 支持流式（SSE）与非流式两种返回。
 */
class LlmClient(private val config: ApiConfig) {

    /**
     * 发起一次对话补全。
     * @param onDelta 每收到一段增量文本回调一次（在 IO 线程），流式关闭时不会回调。
     * @return 完整文本
     */
    suspend fun complete(
        systemPrompt: String,
        userText: String,
        onDelta: (String) -> Unit = {},
    ): String = withContext(Dispatchers.IO) {
        val url = Endpoint.chatUrl(config.baseUrl)
        val payloadBytes = buildPayload(systemPrompt, userText).toString().toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        val startedAt = System.currentTimeMillis()
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 120_000
                doOutput = true
                // 注意：不用 setFixedLengthStreamingMode。请求体只有几 KB，
                // 定长流式写在 JVM 实现里会让 4xx 的错误体读不到（getErrorStream 为 null
                // 且抛 HttpRetryException），而 401/429 的服务端原话正是排查最关键的信息。
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", if (config.streaming) "text/event-stream" else "application/json")
                if (config.apiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                }
                setRequestProperty("User-Agent", "TongShengYi/1.0 (Android)")
            }
            conn.outputStream.use { it.write(payloadBytes) }

            val code = conn.responseCode
            DiagLog.log(
                "API",
                "POST $url model=${config.model} stream=${config.streaming} " +
                    "status=$code 耗时=${System.currentTimeMillis() - startedAt}ms",
            )
            if (code !in 200..299) {
                val body = readErrorBody(conn)
                DiagLog.log("API", "错误响应：${body.take(300)}")
                throw LlmException(describeError(code, body), code)
            }

            if (config.streaming) {
                readStream(conn, onDelta)
            } else {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                SseParser.extractFull(body) ?: throw LlmException("无法解析接口返回内容")
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: java.io.IOException) {
            // 协程被取消时不要吞掉 CancellationException
            coroutineContext.ensureActive()
            throw LlmException("网络请求失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun readStream(conn: HttpURLConnection, onDelta: (String) -> Unit): String {
        val acc = StringBuilder()
        val raw = StringBuilder()
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            while (true) {
                coroutineContext.ensureActive()
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("data:")) {
                    val delta = SseParser.extractDelta(trimmed)
                    if (delta != null) {
                        acc.append(delta)
                        onDelta(delta)
                    }
                    if (SseParser.isDone(trimmed)) break
                } else {
                    // 某些兼容实现忽略了 stream=true，直接返回整段 JSON
                    raw.append(line)
                }
            }
        }
        if (acc.isNotEmpty()) return acc.toString().trim()
        val full = SseParser.extractFull(raw.toString())
        if (!full.isNullOrBlank()) return full.trim()
        throw LlmException("接口没有返回内容（可能被内容安全策略拦截，或该模型不支持流式输出）")
    }

    private fun buildPayload(system: String, user: String): JSONObject {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user))
        return JSONObject().apply {
            put("model", config.model)
            put("messages", messages)
            put("temperature", config.temperature)
            put("stream", config.streaming)
        }
    }

    /** 尽力取出错误响应体：某些实现下 errorStream 为空，退一步再试正常流。 */
    private fun readErrorBody(conn: HttpURLConnection): String {
        val direct = runCatching {
            conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
        if (!direct.isNullOrBlank()) return direct
        return runCatching {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("")
    }

    private fun describeError(code: Int, body: String): String {
        var detail = ""
        runCatching {
            val obj = JSONObject(body)
            val errObj = obj.optJSONObject("error")
            detail = if (errObj != null) {
                errObj.optString("message", "").ifBlank { errObj.toString() }
            } else {
                obj.optString("error", "").ifBlank { obj.optString("message", "") }
            }
        }
        val hint = when (code) {
            400 -> "请求被拒绝（检查模型名与参数）"
            401, 403 -> "密钥无效或没有权限"
            404 -> "接口地址或模型名不存在"
            408 -> "请求超时"
            413 -> "输入内容过长"
            429 -> "请求过于频繁或额度不足"
            in 500..599 -> "服务端错误"
            else -> "请求失败"
        }
        return "$hint（HTTP $code）" + if (detail.isNotBlank()) "：$detail" else ""
    }
}
