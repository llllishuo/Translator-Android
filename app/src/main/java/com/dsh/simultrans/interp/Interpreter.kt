package com.dsh.simultrans.interp

import android.os.Handler
import android.os.Looper
import android.speech.SpeechRecognizer
import com.dsh.simultrans.data.AppPrefs
import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.net.LlmException
import com.dsh.simultrans.speech.RecognitionErrors
import com.dsh.simultrans.speech.RecognitionPolicy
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
 * 点一下 ──► 聆听(我的语言) ──结果可信──► 翻译成另一种 ──► 朗读 ──┐
 *              │  ↑                    │                          │
 *              │  └ 结果不可信 → 换对方语言再听一次 → 仍不可信 → 重听 │
 *              └──────────── 循环，直到再点一下 ──────────────────┘
 * ```
 *
 * 关键点（v1.2 修正）：**用错语言的引擎不会报错**，而是吐一段另一种语言的乱码
 * （越南语引擎听中文 → 一串拉丁字母）。所以每一条识别结果都要过
 * [RecognitionPolicy.isTrustworthy]：长度、书写系统、置信度、以及"对方语言要求更长"。
 * 不可信的结果**绝不拿去翻译**，只能换语言重听。
 *
 * 另外三条硬约束：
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

        /** 这一句没拿到可信结果，正在换语言重试（界面提示一下，别让用户以为卡住） */
        fun onUncertain()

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

    /** 下一句优先听的语言（语言惯性，见 [RecognitionPolicy.nextPreferred]） */
    private var preferred = Lang.ZH
    private var foreignStreak = 0
    private var invalidTurns = 0

    /** 当前这一句的尝试顺序 */
    private var turnOrder: List<Lang> = emptyList()
    private var turnIndex = 0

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
        // 上次说成功的语言优先（例如一直是中文，就不必每句都先从越南语空跑一遍）
        preferred = prefs.lastSpokenLang.takeIf { it == a || it == b } ?: a
        foreignStreak = 0
        invalidTurns = 0
        running = true
        setState(State.LISTENING)
        beginTurn(session)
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

    private fun otherOf(lang: Lang): Lang = DirectionPlanner.otherOf(lang, langA, langB)

    // ------------------------------------------------------------------ 聆听

    /** 开始新的一句：先定好这一句的尝试顺序，再听第一种语言。 */
    private fun beginTurn(token: Int) {
        if (token != session || !running) return
        turnOrder = RecognitionPolicy.order(langA, langB, preferred, autoDetect = true)
        turnIndex = 0
        listen(token, turnOrder[0])
    }

    private fun listen(token: Int, lang: Lang) {
        if (token != session || !running) return
        tts.stop()
        setState(State.LISTENING)
        effects.onListeningLanguage(lang)
        speech.start(lang, object : RecognizerController.Listener {
            override fun onReady() = Unit

            override fun onEndOfSpeech() = Unit

            override fun onPartial(text: String) {
                if (token != session) return
                effects.onPartial(text)
                previewIfUseful(text, lang, token)
            }

            override fun onFinal(text: String, confidence: Float) {
                if (token != session) return
                handleResult(token, lang, text, confidence)
            }

            override fun onError(code: Int, message: String) {
                if (token != session) return
                handleSpeechError(token, lang, code, message)
            }
        })
    }

    private fun handleResult(token: Int, lang: Lang, text: String, confidence: Float) {
        previewJob?.cancel()
        previewJob = null
        lastPreview = ""

        if (RecognitionPolicy.isTrustworthy(lang, text, confidence, langA)) {
            accept(token, lang, text)
        } else {
            // 用错语言引擎的典型产物：非空但不可信。绝不能拿去翻译。
            advance(token, hint = null)
        }
    }

    private fun handleSpeechError(token: Int, lang: Lang, code: Int, message: String) {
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
        advance(token, hint = message)
    }

    /** 换下一种语言重听；都试过还不行就整体重来一句。 */
    private fun advance(token: Int, hint: String?) {
        turnIndex++
        effects.onUncertain()
        if (turnIndex < turnOrder.size) {
            val next = turnOrder[turnIndex]
            main.postDelayed({ if (token == session && running) listen(token, next) }, SWITCH_DELAY_MS)
            return
        }
        invalidTurns++
        if (invalidTurns >= MAX_INVALID_TURNS) {
            effects.onError(hint?.takeIf { it.isNotBlank() } ?: "连续几次没听清，已停止")
            halt()
            return
        }
        main.postDelayed({ if (token == session && running) beginTurn(token) }, RESPIN_DELAY_MS)
    }

    private fun accept(token: Int, lang: Lang, text: String) {
        invalidTurns = 0
        val (nextPreferred, nextStreak) = RecognitionPolicy.nextPreferred(
            myLang = langA,
            preferred = preferred,
            used = lang,
            foreignStreak = foreignStreak,
        )
        preferred = nextPreferred
        foreignStreak = nextStreak
        prefs.lastSpokenLang = lang
        turnOrder = emptyList()

        val to = otherOf(lang)
        effects.onSource(text, lang, to)
        setState(State.TRANSLATING)

        translateJob = scope.launch {
            try {
                val result = translator.translate(text, lang, to) { acc ->
                    main.post { if (token == session) effects.onStreaming(acc) }
                }
                if (token != session) return@launch
                effects.onTranslation(result.text, lang, to)
                speakOrContinue(result.text, to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != session) return@launch
                val message = if (e is LlmException) e.message.orEmpty() else e.message.orEmpty()
                effects.onError(message.ifBlank { "翻译失败" })
                // 接口出错就停，避免连续同传把额度打空
                halt()
            }
        }
    }

    /** 边说边译：只预译「看起来确实属于当前识别语种」的中间结果。 */
    private fun previewIfUseful(text: String, engineLang: Lang, token: Int) {
        if (!prefs.livePreview) return
        if (text.length < 2 || text == lastPreview) return
        if (!ScriptDetect.matches(engineLang, text)) return
        if (engineLang != langA && text.length < RecognitionPolicy.MIN_FOREIGN_LENGTH) return
        val now = System.currentTimeMillis()
        if (now - lastPreviewAt < PREVIEW_INTERVAL_MS) return
        lastPreviewAt = now
        lastPreview = text

        val to = otherOf(engineLang)
        previewJob?.cancel()
        previewJob = scope.launch {
            try {
                translator.translate(text, engineLang, to) { acc ->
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
        main.postDelayed({ if (token == session && running) beginTurn(token) }, RESTART_DELAY_MS)
    }

    private companion object {
        const val PREVIEW_INTERVAL_MS = 900L
        const val SWITCH_DELAY_MS = 120L
        const val RESPIN_DELAY_MS = 320L
        const val RESTART_DELAY_MS = 280L
        const val WATCHDOG_MS = 30_000L
        const val MAX_INVALID_TURNS = 3
    }
}
