package com.dsh.simultrans.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 诊断日志：记录语音识别、状态机、网络请求的关键事件，出问题时可导出。
 *
 * - 内存里保留最近 [MAX_LINES] 行，导出/查看用这个，不依赖外部存储权限；
 * - 同时追加到 `filesDir/logs/diag-YYYYMMDD.log`，超过 [MAX_FILE_BYTES] 自动截尾；
 * - 写文件放在单线程后台，主线程调用不会卡 UI。
 */
object DiagLog {

    private const val MAX_LINES = 800
    private const val MAX_FILE_BYTES = 512 * 1024

    private val lock = Any()
    private val lines = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "diag-log").apply { isDaemon = true }
    }

    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        if (logFile != null) return
        synchronized(lock) {
            if (logFile != null) return
            val dir = File(context.applicationContext.filesDir, "logs")
            runCatching { dir.mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            logFile = File(dir, "diag-$stamp.log")
        }
        log("APP", "日志启动：${context.packageName}")
    }

    fun log(tag: String, message: String) {
        val line = "${timeFormat.format(Date())} [$tag] $message"
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
        val target = logFile ?: return
        executor.execute {
            runCatching {
                if (target.length() > MAX_FILE_BYTES) {
                    val tail = target.readLines().takeLast(MAX_LINES / 2)
                    target.writeText(tail.joinToString("\n") + "\n")
                }
                target.appendText(line + "\n")
            }
        }
    }

    /** 导出用：内存里最近的日志全文。 */
    fun snapshot(): String = synchronized(lock) { lines.joinToString("\n") }

    fun clear() {
        synchronized(lock) { lines.clear() }
        runCatching { logFile?.writeText("") }
    }

    fun filePath(): String? = logFile?.absolutePath
}
