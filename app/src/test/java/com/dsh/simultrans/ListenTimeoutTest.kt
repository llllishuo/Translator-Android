package com.dsh.simultrans

import com.dsh.simultrans.interp.ListenTimeout
import com.dsh.simultrans.interp.ListenTimeout.Action
import com.dsh.simultrans.interp.ListenTimeout.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 聆听三重超时：保证"卡在正在识别"一定会被打断。 */
class ListenTimeoutTest {

    @Test
    fun `三个阶段各有时长且递增合理`() {
        assertEquals(5_000L, ListenTimeout.timeoutFor(Stage.WAITING_FIRST))
        assertEquals(9_000L, ListenTimeout.timeoutFor(Stage.LISTENING))
        assertEquals(1_800L, ListenTimeout.timeoutFor(Stage.FINALIZING))
        assertTrue(ListenTimeout.FINALIZE_GRACE_MS < ListenTimeout.FIRST_CALLBACK_MS)
    }

    @Test
    fun `引擎完全没回调时直接取消重来`() {
        assertEquals(Action.CANCEL_AND_RETRY, ListenTimeout.onTimeout(Stage.WAITING_FIRST))
    }

    @Test
    fun `已经听到声音时先请引擎收尾而不是直接放弃`() {
        assertEquals(Action.ASK_FINALIZE, ListenTimeout.onTimeout(Stage.LISTENING))
    }

    @Test
    fun `收尾后仍无结果就取消重来`() {
        assertEquals(Action.CANCEL_AND_RETRY, ListenTimeout.onTimeout(Stage.FINALIZING))
    }

    @Test
    fun `收到回调后进入聆听阶段`() {
        assertEquals(Stage.LISTENING, ListenTimeout.afterCallback(Stage.WAITING_FIRST))
        assertEquals(Stage.LISTENING, ListenTimeout.afterCallback(Stage.LISTENING))
        // 收尾等待期间又来了中间结果，不应回到普通聆听
        assertEquals(Stage.FINALIZING, ListenTimeout.afterCallback(Stage.FINALIZING))
    }
}
