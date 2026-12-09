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
import com.dsh.simultrans.translate.Translator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 一次同传的方向：from 说完翻译成 to。 */
data class Direction(val from: Lang, val to: Lang)

/**
 * 同声传译的状态机。
 *
 * ```
 *            start              最终识别结果            译文到手
 *   IDLE ───────────► LISTENING ────────────► TRANSLATING ──────────► SPEAKING
 *     ▲                  │                        │                    │
 *     │  不可恢复的错误   │                        │  失败 / 关闭朗读     │ 朗读完成 / 看门狗超时
 *     └──────────────────┴────────────────────────┴──── 循环中 → LISTENING ┘
 * ```
 *
 * 三个关键约束：
 * 1. 朗读时绝不聆听——否则麦克风会听到手机扬声器，形成自我翻译的死循环。
 * 2. 每次进入新状态都递增 [session]，迟到的回调据此作废，不会串到下一轮。
 * 3. 朗读有看门狗兜底：即使 TTS 引擎不回调 onDone，状态也不会卡在 SPEAKING。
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

        /** 当前正在聆听的方向（界面据此高亮卡片） */
        fun onDirection(dir: Direction?)

        fun onPartial(text: String)

        fun onFinalSource(text: String)

        fun onStreaming(card: Direction, text: String)

        fun onTranslation(card: Direction, actualFrom: Lang, actualTo: Lang, source: String, text: String)

        fun onError(message: String)
    }

    enum class State { IDLE, LISTENING, TRANSLATING, SPEAKING }

    private val main = Handler(Looper.getMainLooper())

    private var state = State.IDLE
    private var direction: Direction? = null
    private var looping = false
    private var session = 0
    private var translateJob: Job? = null
    private var previewJob: Job? = null
    private var watchdog: Runnable? = null
    private var lastPreviewText = ""
    private var lastPreviewAt = 0L
    private var lastFinalText = ""
    private var consecutiveErrors = 0

    val currentState: State get() = state
    val currentDirection: Direction? get() = direction
    val isLooping: Boolean get() = looping

    fun startOnce(from: Lang, to: Lang) = start(Direction(from, to), loop = false)

    fun startLoop(from: Lang, to: Lang) = start(Direction(from, to), loop = true)

    private fun start(dir: Direction, loop: Boolean) {
        halt(notifyState = false)
        session++
        direction = dir
        looping = loop
        consecutiveErrors = 0
        lastFinalText = ""
        lastPreviewText = ""
        effects.onDirection(dir)
        setState(State.LISTENING)
        listen(session)
    }

    /** 用户主动停止（或界面切走）：取消一切、回到 IDLE。 */
    fun stop() = halt(notifyState = true)

    /** 按住说话松手：让引擎把当前这句话收尾。 */
    fun finishListening() {
        if (state == State.LISTENING) speech.stop()
    }

    /** TTS 朗读结束（由 MainActivity 从 TtsSpeaker 回调里转发）。 */
    fun onSpeakFinished() {
        if (state == State.SPEAKING) afterTurn()
    }

    private fun halt(notifyState: Boolean) {
        session++
        looping = false
        translateJob?.cancel()
        translateJob = null
        previewJob?.cancel()
        previewJob = null
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
        speech.cancel()
        tts.stop()
        direction = null
        if (state != State.IDLE) {
            state = State.IDLE
            effects.onDirection(null)
            if (notifyState) effects.onState(State.IDLE)
        } else if (notifyState) {
            effects.onState(State.IDLE)
        }
    }

    private fun setState(next: State) {
        if (state == next) return
        state = next
        effects.onState(next)
    }

    // ---------------------------------------------------------------- 聆听

    private fun listen(token: Int) {
        val dir = direction ?: return
        if (token != session || !isActive) return
        tts.stop()
        setState(State.LISTENING)
        effects.onDirection(dir)
        speech.start(dir.from, object : RecognizerController.Listener {
            override fun onReady() = Unit

            override fun onPartial(text: String) {
                if (token != session) return
                handlePartial(text)
            }

            override fun onFinal(text: String) {
                if (token != session) return
                handleFinal(text)
            }

            override fun onEndOfSpeech() = Unit

            override fun onError(code: Int, message: String) {
                if (token != session) return
                handleSpeechError(code, message)
            }
        })
    }

    private val isActive: Boolean get() = looping || state != State.IDLE

    private fun handlePartial(text: String) {
        effects.onPartial(text)
        if (!prefs.livePreview) return
        if (text.length < 2 || text == lastPreviewText) return
        val now = System.currentTimeMillis()
        if (now - lastPreviewAt < PREVIEW_INTERVAL_MS) return
        lastPreviewAt = now
        lastPreviewText = text

        val card = direction ?: return
        val token = session
        previewJob?.cancel()
        previewJob = scope.launch {
            try {
                translator.translate(text, card.from, card.to) { acc ->
                    main.post { if (token == session && state == State.LISTENING) effects.onStreaming(card, acc) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 预译失败不打扰用户，等最终结果
            }
        }
    }

    private fun handleFinal(text: String) {
        previewJob?.cancel()
        previewJob = null
        lastPreviewText = ""

        if (text.isBlank() || text == lastFinalText) {
            restartOrFinish()
            return
        }
        lastFinalText = text
        consecutiveErrors = 0

        val card = direction ?: return
        effects.onFinalSource(text)
        setState(State.TRANSLATING)

        val token = session
        translateJob = scope.launch {
            try {
                val result = translator.translateAuto(text, card.from, card.to) { acc ->
                    main.post { if (token == session) effects.onStreaming(card, acc) }
                }
                if (token != session) return@launch
                effects.onTranslation(card, result.from, result.to, text, result.text)
                speakOrFinish(result.text, result.to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != session) return@launch
                val msg = if (e is LlmException) e.message.orEmpty() else (e.message ?: "翻译失败")
                effects.onError(msg.ifBlank { "翻译失败" })
                // 接口出错就停，避免连续同传把额度打空
                halt(notifyState = true)
            }
        }
    }

    private fun handleSpeechError(code: Int, message: String) {
        if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            effects.onError(message)
            halt(notifyState = true)
            return
        }
        if (!looping) {
            // 单次模式：没听清就直接提示并结束，用户再点一次即可
            effects.onError(message)
            halt(notifyState = true)
            return
        }
        consecutiveErrors++
        if (consecutiveErrors > MAX_CONSECUTIVE_ERRORS || !RecognitionErrors.isRecoverable(code)) {
            effects.onError(message)
            halt(notifyState = true)
            return
        }
        val token = session
        main.postDelayed({ if (token == session && looping) listen(token) }, 400)
    }

    // ---------------------------------------------------------------- 朗读

    private fun speakOrFinish(text: String, lang: Lang) {
        if (!prefs.ttsEnabled || text.isBlank()) {
            afterTurn()
            return
        }
        setState(State.SPEAKING)
        val started = tts.speak(text, lang, prefs.ttsRate)
        if (!started) {
            // 语言包缺失或引擎未就绪：不阻塞流程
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

    // ---------------------------------------------------------------- 收尾

    private fun afterTurn() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
        if (!looping) {
            finishTurn()
            return
        }
        val token = session
        setState(State.LISTENING)
        main.postDelayed({ if (token == session && looping) listen(token) }, RESTART_DELAY_MS)
    }

    private fun restartOrFinish() {
        if (!looping) {
            finishTurn()
            return
        }
        val token = session
        main.postDelayed({ if (token == session && looping) listen(token) }, RESTART_DELAY_MS)
    }

    private fun finishTurn() {
        session++
        looping = false
        direction = null
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
        state = State.IDLE
        effects.onDirection(null)
        effects.onState(State.IDLE)
    }

    private companion object {
        const val PREVIEW_INTERVAL_MS = 900L
        const val RESTART_DELAY_MS = 320L
        const val WATCHDOG_MS = 30_000L
        const val MAX_CONSECUTIVE_ERRORS = 3
    }
}
