package com.dsh.simultrans

import com.dsh.simultrans.util.DiagLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 诊断日志：不初始化 Android 上下文时也应能在 JVM 上安全记录（写文件部分跳过）。 */
class DiagLogTest {

    @Before
    fun setUp() {
        DiagLog.clear()
    }

    @Test
    fun `写入后能取到`() {
        DiagLog.log("ASR", "onPartial len=12")
        val snapshot = DiagLog.snapshot()
        assertTrue(snapshot, snapshot.contains("[ASR] onPartial len=12"))
    }

    @Test
    fun `清空后为空`() {
        DiagLog.log("API", "status=200")
        DiagLog.clear()
        assertEquals("", DiagLog.snapshot())
    }

    @Test
    fun `环形缓冲不会无限增长`() {
        repeat(2000) { index -> DiagLog.log("UI", "第 $index 条") }
        val lines = DiagLog.snapshot().lines().filter { it.isNotBlank() }
        assertTrue("行数=${lines.size}", lines.size <= 800)
        assertTrue("行数=${lines.size}", lines.size > 0)
        // 保留的是最近的
        assertTrue(lines.last(), lines.last().contains("第 1999 条"))
    }
}
