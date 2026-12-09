package com.dsh.simultrans.interp

import android.os.Handler
import android.os.Looper
import android.speech.SpeechRecognizer
import com.dsh.simultrans.data.AppPrefs
import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.net.LlmException
import com.dsh.simultrans.speech.RecognitionErrors
import com.dsh.simultrans.speech.RecognizerController
import com.dsh.simultrans.speech.TtsSpeaker
import com.dsh.simultrans.translate.DirectionPlanner
import com.dsh.simultrans.translate.ScriptDetect
import com.dsh.simultrans.translate.Translator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 同声传译：**一个按键**，自动识别语种、自动选方向、自动朗读。
 *
 * ```
 * 点一下 ──► 聆听(A) ──听到内容──► 判断语种 ──► 翻译成另一边 ──► 朗读 ──┐
 *              │  ↑                                                    │
 *              │  └── 没听清/听不到 → 换另一种语言再听一次（只重试一次）─┘
 *              └──────────── 一直循环，直到再点一下停止 ────────────────┘
 * ```
 *
 * 三条硬约束：
 * 1. 朗读时绝不聆听——否则麦克风听到扬声器，形成自己翻译自己的死循环。
 * 2. 每轮递增 [session]，迟到的回调据此作废，不会串到下一句。
 * 3. 朗读有看门狗兜底，TTS 引擎不回调 onDone 也不会卡在 SPEAKING。
 */
class Interpreter(
    private val scope: CoroutineScope,
    private val speech: RecognizerController,
    private val tts: TtsSpeaker,
    private val translator: Translator,
    private val prefs: AppPrefs,
    private val effects: Effects,
) {

    interface Effects {
        fun onState(state: State)

        /** 这一轮用哪种语言在听（界面提示「正在听：中文」） */
        fun onListeningLanguage(lang: Lang)

        /** 正在识别的中间结果 */
        fun onPartial(text: String)

        /** 这句的原文定稿，附带自动判断出的方向 */
        fun onSource(text: String, from: Lang, to: Lang)

        /** 译文的流式增量（累计文本） */
        fun onStreaming(text: String)

        /** 译文定稿 */
        fun onTranslation(text: String, from: Lang, to: Lang)

        fun onError(message: String)
    }

    enum class State { IDLE, LISTENING, TRANSLATING, SPEAKING }

    private val main = Handler(Looper.getMainLooper())

    private var state = State.IDLE
    private var running = false
    private var session = 0
    private var langA = Lang.ZH
    private var langB = Lang.EN
    private var preferred = Lang.ZH
    private var silentTurns = 0

    private var translateJob: Job? = null
    private var previewJob: Job? = null
    private var watchdog: Runnable? = null
    private var lastPreview = ""
    private var lastPreviewAt = 0L

    val currentState: State get() = state
    val isRunning: Boolean get() = running

    /** 唯一入口：一个按键 = 开始 / 停止。 */
    fun toggle(a: Lang, b: Lang) {
        if (running) stop() else start(a, b)
    }

    fun start(a: Lang, b: Lang) {
        if (running) halt()
        session++
        langA = a
        langB = b
        preferred = a
        silentTurns = 0
        running = true
        setState(State.LISTENING)
        listen(session, a, attempt = 0)
    }

    fun stop() = halt()

    /** TTS 朗读结束（MainActivity 从 TtsSpeaker 回调转发进来）。 */
    fun onSpeakFinished() {
        if (state == State.SPEAKING) afterTurn()
    }

    private fun halt() {
        session++
        running = false
        translateJob?.cancel()
        translateJob = null
        previewJob?.cancel()
        previewJob = null
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
        speech.cancel()
        tts.stop()
        if (state != State.IDLE) {
            state = State.IDLE
            effects.onState(State.IDLE)
        }
    }

    private fun setState(next: State) {
        if (state == next) return
        state = next
        effects.onState(next)
    }

    // ------------------------------------------------------------------ 聆听

    private fun listen(token: Int, engineLang: Lang, attempt: Int) {
        if (token != session || !running) return
        tts.stop()
        setState(State.LISTENING)
        effects.onListeningLanguage(engineLang)
        speech.start(engineLang, object : RecognizerController.Listener {
            override fun onReady() = Unit

            override fun onEndOfSpeech() = Unit

            override fun onPartial(text: String) {
                if (token != session) return
                effects.onPartial(text)
                previewIfUseful(text, engineLang, token)
            }

            override fun onFinal(text: String) {
                if (token != session) return
                handleTurnText(token, text, engineLang, attempt)
            }

            override fun onError(code: Int, message: String) {
                if (token != session) return
                handleTurnError(token, code, message, engineLang, attempt)
            }
        })
    }

    private fun handleTurnText(token: Int, text: String, engineLang: Lang, attempt: Int) {
        previewJob?.cancel()
        previewJob = null
        lastPreview = ""

        if (text.isBlank()) {
            handleSilence(token, engineLang, attempt, null)
            return
        }

        silentTurns = 0
        val (from, to) = DirectionPlanner.resolve(text, engineLang, langA, langB)
        preferred = from
        effects.onSource(text, from, to)
        setState(State.TRANSLATING)

        translateJob = scope.launch {
            try {
                val result = translator.translate(text, from, to) { acc ->
                    main.post { if (token == session) effects.onStreaming(acc) }
                }
                if (token != session) return@launch
                effects.onTranslation(result.text, from, to)
                speakOrContinue(result.text, to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != session) return@launch
                val message = if (e is LlmException) {
                    e.message.orEmpty()
                } else {
                    e.message.orEmpty()
                }
                effects.onError(message.ifBlank { "翻译失败" })
                // 接口出错就停，避免连续同传把额度打空
                halt()
            }
        }
    }

    private fun handleTurnError(
        token: Int,
        code: Int,
        message: String,
        engineLang: Lang,
        attempt: Int,
    ) {
        if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            effects.onError(message)
            halt()
            return
        }
        if (!RecognitionErrors.isRecoverable(code)) {
            effects.onError(message)
            halt()
            return
        }
        handleSilence(token, engineLang, attempt, message)
    }

    /**
     * 没听清：先用另一种语言再听一次（这是「自动语种」的核心——
     * 引擎只能听一种语言，换个语种重听就等于自动切换）。
     */
    private fun handleSilence(token: Int, engineLang: Lang, attempt: Int, hint: String?) {
        if (DirectionPlanner.shouldRetryWithOther(attempt, hasText = false)) {
            val other = DirectionPlanner.otherOf(engineLang, langA, langB)
            main.postDelayed({ if (token == session && running) listen(token, other, 1) }, RETRY_DELAY_MS)
            return
        }
        silentTurns++
        if (silentTurns >= MAX_SILENT_TURNS) {
            effects.onError(hint?.takeIf { it.isNotBlank() } ?: "连续几次没听清，已停止")
            halt()
            return
        }
        val next = preferred
        main.postDelayed({ if (token == session && running) listen(token, next, 0) }, RESPIN_DELAY_MS)
    }

    /** 边说边译：只预译「看起来确实属于当前识别语种」的中间结果，避免拿乱码去翻。 */
    private fun previewIfUseful(text: String, engineLang: Lang, token: Int) {
        if (!prefs.livePreview) return
        if (text.length < 2 || text == lastPreview) return
        if (!ScriptDetect.matches(engineLang, text)) return
        val now = System.currentTimeMillis()
        if (now - lastPreviewAt < PREVIEW_INTERVAL_MS) return
        lastPreviewAt = now
        lastPreview = text

        val (from, to) = DirectionPlanner.resolve(text, engineLang, langA, langB)
        previewJob?.cancel()
        previewJob = scope.launch {
            try {
                translator.translate(text, from, to) { acc ->
                    main.post { if (token == session && state == State.LISTENING) effects.onStreaming(acc) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 预译失败不打扰用户，等最终结果
            }
        }
    }

    // ------------------------------------------------------------------ 朗读

    private fun speakOrContinue(text: String, lang: Lang) {
        if (!prefs.ttsEnabled || text.isBlank()) {
            afterTurn()
            return
        }
        setState(State.SPEAKING)
        if (!tts.speak(text, lang, prefs.ttsRate)) {
            afterTurn()
            return
        }
        armWatchdog()
    }

    private fun armWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        val token = session
        val runnable = Runnable {
            if (token == session && state == State.SPEAKING) afterTurn()
        }
        watchdog = runnable
        main.postDelayed(runnable, WATCHDOG_MS)
    }

    private fun afterTurn() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
        if (!running) return
        val token = session
        setState(State.LISTENING)
        main.postDelayed({ if (token == session && running) listen(token, preferred, 0) }, RESTART_DELAY_MS)
    }

    private companion object {
        const val PREVIEW_INTERVAL_MS = 900L
        const val RETRY_DELAY_MS = 150L
        const val RESPIN_DELAY_MS = 350L
        const val RESTART_DELAY_MS = 280L
        const val WATCHDOG_MS = 30_000L
        const val MAX_SILENT_TURNS = 3
    }
}
