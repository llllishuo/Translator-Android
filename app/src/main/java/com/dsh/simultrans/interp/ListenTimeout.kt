package com.dsh.simultrans.interp

/**
 * 聆听阶段的三重超时策略（纯函数，便于单测）。
 *
 * 存在的理由：系统识别引擎在以下情况**不会报错，也不会回调**——
 * 服务被系统杀掉、引擎忙、只吐中间结果不给最终结果。
 * 没有这层护栏，界面就会永远停在「正在识别」。
 */
object ListenTimeout {

    /** 一句识别处于哪个阶段。 */
    enum class Stage {
        /** 刚开始，还没收到任何回调 */
        WAITING_FIRST,

        /** 已经在出中间结果，等最终结果 */
        LISTENING,

        /** 已经要求引擎收尾，等它吐结果 */
        FINALIZING,
    }

    /** 超时后该做什么。 */
    enum class Action {
        /** 直接取消这次识别，换语言/重来 */
        CANCEL_AND_RETRY,

        /** 先请引擎收尾（stopListening），再给一小段宽限 */
        ASK_FINALIZE,
    }

    /** 第一重：引擎这么久一次回调都没有 */
    const val FIRST_CALLBACK_MS = 5_000L

    /** 第二重：已经在出结果，这么久没有新输入 */
    const val LISTENING_IDLE_MS = 9_000L

    /** 第三重：要求收尾后再等这么久 */
    const val FINALIZE_GRACE_MS = 1_800L

    fun timeoutFor(stage: Stage): Long = when (stage) {
        Stage.WAITING_FIRST -> FIRST_CALLBACK_MS
        Stage.LISTENING -> LISTENING_IDLE_MS
        Stage.FINALIZING -> FINALIZE_GRACE_MS
    }

    /**
     * 该阶段超时的处理方式：
     * - 还没开始就被卡住 → 没什么可等的，取消重来；
     * - 已经听到声音 → 先礼貌收尾，可能只是引擎在等静音判定；
     * - 收尾后仍无结果 → 这句废了，取消重来。
     */
    fun onTimeout(stage: Stage): Action = when (stage) {
        Stage.WAITING_FIRST -> Action.CANCEL_AND_RETRY
        Stage.LISTENING -> Action.ASK_FINALIZE
        Stage.FINALIZING -> Action.CANCEL_AND_RETRY
    }

    /** 收到「有反应」的回调（就绪/中间结果）后应进入的阶段。 */
    fun afterCallback(current: Stage): Stage = when (current) {
        Stage.WAITING_FIRST, Stage.LISTENING -> Stage.LISTENING
        Stage.FINALIZING -> Stage.FINALIZING
    }
}
