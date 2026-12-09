package com.dsh.simultrans.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.util.DiagLog
import java.util.Locale

/**
 * 系统 TTS 封装。朗读结束会回调 [onSpeakingChanged]（false），
 * 同传据此在「说完」后重新开始聆听，避免扬声器的声音被麦克风再次识别。
 */
class TtsSpeaker(
    context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onLanguageMissing: (Lang) -> Unit = {},
) {

    private val appContext: Context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null
    private val reported = mutableSetOf<String>()

    fun init() {
        if (tts != null) return
        tts = TextToSpeech(appContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            DiagLog.log("TTS", "初始化 status=$status")
            if (ready) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        main.post { onSpeakingChanged(true) }
                    }

                    override fun onDone(utteranceId: String?) {
                        main.post { onSpeakingChanged(false) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        main.post { onSpeakingChanged(false) }
                    }
                })
            }
            pending?.invoke()
            pending = null
        }
    }

    /** @return 是否已开始朗读（语言缺失或引擎未就绪返回 false） */
    fun speak(text: String, lang: Lang, rate: Float): Boolean {
        val engine = tts ?: run {
            DiagLog.log("TTS", "speak 失败：引擎为空")
            return false
        }
        if (!ready) {
            DiagLog.log("TTS", "引擎未就绪，排队等待")
            pending = { speak(text, lang, rate) }
            return true
        }
        val locale = runCatching { Locale.forLanguageTag(lang.bcp47) }.getOrDefault(Locale.US)
        val available = engine.isLanguageAvailable(locale)
        if (available < 0) {
            DiagLog.log("TTS", "语言不可用 lang=${lang.code} available=$available")
            if (reported.add(lang.code)) onLanguageMissing(lang)
            return false
        }
        engine.language = locale
        engine.setSpeechRate(rate.coerceIn(0.5f, 2.5f))
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u${System.currentTimeMillis()}")
        DiagLog.log("TTS", "speak lang=${lang.code} len=${text.length} result=$result")
        return result == TextToSpeech.SUCCESS
    }

    fun stop() {
        runCatching { tts?.stop() }
        main.post { onSpeakingChanged(false) }
    }

    fun shutdown() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
        pending = null
    }
}
