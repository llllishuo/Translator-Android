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
import com.dsh.simultrans.util.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 同声传译：**一个按键**，自动识别语种、自动选方向、自动朗读。
 *
 * 关键点：
 * 1. 用错语言的引擎不会报错，而是吐一段另一种语言的乱码，所以每条结果都要过
 *    [RecognitionPolicy.isTrustworthy]；不可信绝不翻译，只能换语言重听。
 * 2. **聆听阶段有三重超时**（v1.5 加）：引擎一直不回调、只有中间结果不给最终结果、
 *    收尾也没结果——任何一种都会被打断并重来，不会永远卡在「正在识别」。
 * 3. 朗读时绝不聆听（防自激）；朗读有看门狗兜底。
 * 4. 每轮递增 [session]，迟到的回调据此作废。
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

        /** 这一句没拿到可信结果，正在换语言重试 */
        fun onUncertain()

        fun onPartial(text: String)

        fun onSource(text: String, from: Lang, to: Lang)

        fun onStreaming(text: String)

        fun onTranslation(text: String, from: Lang, to: Lang)

        fun onError(message: String)

        /** 会话结束（正常停止 / 出错停止）：界面应清掉「正在识别」的气泡 */
        fun onSessionEnded()
    }

    enum class State { IDLE, LISTENING, TRANSLATING, SPEAKING }

    private val main = Handler(Looper.getMainLooper())

    private var state = State.IDLE
    private var running = false
    private var session = 0

    private var langA = Lang.ZH
    private var langB = Lang.EN

    private var preferred = Lang.ZH
    private var foreignStreak = 0
    private var invalidTurns = 0

    private var turnOrder: List<Lang> = emptyList()
    private var turnIndex = 0
    private var listenStage = ListenTimeout.Stage.WAITING_FIRST

    private var translateJob: Job? = null
    private var previewJob: Job? = null
    private var watchdog: Runnable? = null
    private var turnTimer: Runnable? = null
    private var lastPreview = ""
    private var lastPreviewAt = 0L

    val currentState: State get() = state
    val isRunning: Boolean get() = running

    fun toggle(a: Lang, b: Lang) {
        if (running) stop() else start(a, b)
    }

    fun start(a: Lang, b: Lang) {
        if (running) halt("restart")
        session++
        langA = a
        langB = b
        preferred = prefs.lastSpokenLang.takeIf { it == a || it == b } ?: a
        foreignStreak = 0
        invalidTurns = 0
        running = true
        DiagLog.log(
            "IM",
            "start session=$session 语言对=${a.code}/${b.code} 优先听=${preferred.code} " +
                "可用=${speech.isAvailable()} 朗读=${prefs.ttsEnabled} 预译=${prefs.livePreview}",
        )
        // 本机根本没有识别服务：直接说清楚，别走"换语言重试"那套
        if (!speech.isAvailable()) {
            DiagLog.log("IM", "没有可用的语音识别服务，直接停止")
            effects.onError("本机没有可用的语音识别服务")
            halt("asr-unavailable")
            return
        }
        setState(State.LISTENING)
        beginTurn(session)
    }

    fun stop() = halt("user")

    fun onSpeakFinished() {
        if (state == State.SPEAKING) {
            DiagLog.log("IM", "朗读结束")
            afterTurn()
        }
    }

    private fun halt(reason: String) {
        if (!running && state == State.IDLE) return
        DiagLog.log("IM", "halt reason=$reason state=$state")
        session++
        running = false
        translateJob?.cancel()
        translateJob = null
        previewJob?.cancel()
        previewJob = null
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
        clearTurnTimer()
        speech.cancel()
        tts.stop()
        if (state != State.IDLE) {
            state = State.IDLE
            effects.onState(State.IDLE)
        }
        effects.onSessionEnded()
    }

    private fun setState(next: State) {
        if (state == next) return
        DiagLog.log("IM", "state $state -> $next")
        state = next
        effects.onState(next)
    }

    private fun otherOf(lang: Lang): Lang = DirectionPlanner.otherOf(lang, langA, langB)

    // ------------------------------------------------------------------ 聆听

    private fun beginTurn(token: Int) {
        if (token != session || !running) return
        turnOrder = RecognitionPolicy.order(langA, langB, preferred, autoDetect = true)
        turnIndex = 0
        DiagLog.log("IM", "turn order=${turnOrder.joinToString { it.code }} index=0")
        listen(token, turnOrder[0])
    }

    private fun listen(token: Int, lang: Lang) {
        if (token != session || !running) return
        tts.stop()
        setState(State.LISTENING)
        effects.onListeningLanguage(lang)
        DiagLog.log("IM", "listen lang=${lang.code} attempt=$turnIndex/${turnOrder.size}")
        listenStage = ListenTimeout.Stage.WAITING_FIRST
        armForStage(token)
        speech.start(lang, object : RecognizerController.Listener {
            override fun onReady() {
                if (token != session) return
                listenStage = ListenTimeout.afterCallback(listenStage)
                armForStage(token)
            }

            override fun onEndOfSpeech() = Unit

            override fun onPartial(text: String) {
                if (token != session) return
                effects.onPartial(text)
                previewIfUseful(text, lang, token)
                listenStage = ListenTimeout.afterCallback(listenStage)
                armForStage(token)
            }

            override fun onFinal(text: String, confidence: Float) {
                if (token != session) return
                clearTurnTimer()
                handleResult(token, lang, text, confidence)
            }

            override fun onError(code: Int, message: String) {
                if (token != session) return
                clearTurnTimer()
                handleSpeechError(token, lang, code, message)
            }
        })
    }

    /** 按当前阶段挂超时；超时动作由 [ListenTimeout.onTimeout] 决定。 */
    private fun armForStage(token: Int) {
        val stage = listenStage
        val timeout = ListenTimeout.timeoutFor(stage)
        val label = when (stage) {
            ListenTimeout.Stage.WAITING_FIRST -> "引擎 ${timeout}ms 没有任何回调"
            ListenTimeout.Stage.LISTENING -> "有声音但 ${timeout}ms 没有新输入"
            ListenTimeout.Stage.FINALIZING -> "收尾后 ${timeout}ms 仍无结果"
        }
        armTurnTimer(token, timeout, label) {
            when (ListenTimeout.onTimeout(stage)) {
                ListenTimeout.Action.ASK_FINALIZE -> requestFinalize(token)
                ListenTimeout.Action.CANCEL_AND_RETRY -> {
                    speech.cancel()
                    advance(token, if (stage == ListenTimeout.Stage.FINALIZING) "识别没有给出结果" else "识别引擎没有响应")
                }
            }
        }
    }

    /** 第二重超时命中：先礼貌地让引擎收尾，再等一个短宽限期。 */
    private fun requestFinalize(token: Int) {
        DiagLog.log("IM", "请求引擎收尾")
        speech.stop()
        listenStage = ListenTimeout.Stage.FINALIZING
        armForStage(token)
    }

    private fun handleResult(token: Int, lang: Lang, text: String, confidence: Float) {
        previewJob?.cancel()
        previewJob = null
        lastPreview = ""

        val trusted = RecognitionPolicy.isTrustworthy(lang, text, confidence, langA)
        DiagLog.log(
            "IM",
            "结果 lang=${lang.code} len=${text.length} conf=$confidence trusted=$trusted",
        )
        if (trusted) {
            accept(token, lang, text)
        } else {
            advance(token, null)
        }
    }

    private fun handleSpeechError(token: Int, lang: Lang, code: Int, message: String) {
        if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            DiagLog.log("IM", "没有麦克风权限，停止")
            effects.onError(message)
            halt("no-permission")
            return
        }
        if (!RecognitionErrors.isRecoverable(code)) {
            DiagLog.log("IM", "不可恢复的识别错误 code=$code，停止")
            effects.onError(message)
            halt("asr-fatal")
            return
        }
        advance(token, message)
    }

    private fun advance(token: Int, hint: String?) {
        clearTurnTimer()
        turnIndex++
        effects.onUncertain()
        if (turnIndex < turnOrder.size) {
            val next = turnOrder[turnIndex]
            DiagLog.log("IM", "换语言重听 lang=${next.code} hint=$hint")
            main.postDelayed({ if (token == session && running) listen(token, next) }, SWITCH_DELAY_MS)
            return
        }
        invalidTurns++
        DiagLog.log("IM", "这一句没拿到可信结果 invalidTurns=$invalidTurns/$MAX_INVALID_TURNS hint=$hint")
        if (invalidTurns >= MAX_INVALID_TURNS) {
            effects.onError(hint?.takeIf { it.isNotBlank() } ?: "连续几次没听清，已停止")
            halt("too-many-invalid")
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
        DiagLog.log("IM", "采用 lang=${lang.code} -> ${to.code} 下一句优先=${preferred.code}")
        effects.onSource(text, lang, to)
        setState(State.TRANSLATING)

        translateJob = scope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                val result = translator.translate(text, lang, to) { acc ->
                    main.post { if (token == session) effects.onStreaming(acc) }
                }
                if (token != session) return@launch
                DiagLog.log(
                    "IM",
                    "翻译完成 用时=${System.currentTimeMillis() - startedAt}ms 长度=${result.text.length}",
                )
                effects.onTranslation(result.text, lang, to)
                speakOrContinue(result.text, to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != session) return@launch
                val message = if (e is LlmException) e.message.orEmpty() else e.message.orEmpty()
                DiagLog.log("IM", "翻译失败：$message")
                effects.onError(message.ifBlank { "翻译失败" })
                halt("translate-failed")
            }
        }
    }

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
        DiagLog.log("IM", "预译 lang=${engineLang.code} len=${text.length}")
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
        DiagLog.log("IM", "朗读 lang=${lang.code} len=${text.length}")
        if (!tts.speak(text, lang, prefs.ttsRate)) {
            DiagLog.log("IM", "朗读未能开始（语言包缺失或引擎未就绪）")
            afterTurn()
            return
        }
        armWatchdog()
    }

    private fun armWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        val token = session
        val runnable = Runnable {
            if (token == session && state == State.SPEAKING) {
                DiagLog.log("IM", "朗读看门狗超时，继续下一句")
                afterTurn()
            }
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

    // ------------------------------------------------------------------ 计时器

    private fun armTurnTimer(token: Int, delayMs: Long, label: String, action: () -> Unit) {
        clearTurnTimer()
        val runnable = Runnable {
            if (token != session || !running) return@Runnable
            DiagLog.log("IM", "聆听超时：$label")
            action()
        }
        turnTimer = runnable
        main.postDelayed(runnable, delayMs)
    }

    private fun clearTurnTimer() {
        turnTimer?.let { main.removeCallbacks(it) }
        turnTimer = null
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
