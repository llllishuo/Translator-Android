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
 * 系统 TTS 封装。
 *
 * v1.6 起会**枚举引擎里所有音色**，按语种精确挑选（`zh`/`zho`、`vi`/`vie` 这类写法都认），
 * 优先离线音色、其次音质高的；真的没有该语种的语音包时，才回退 `setLanguage` 并提示安装。
 * 朗读结束会回调 [onSpeakingChanged]（false），同传据此在「说完」后重新开始聆听。
 */
class TtsSpeaker(
    context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onLanguageMissing: (Lang) -> Unit = {},
    private val onReady: () -> Unit = {},
) {

    private val appContext: Context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false

    /** 初始化明确失败（本机没有语音合成引擎 / 加载失败） */
    private var initFailed = false
    private var pending: (() -> Unit)? = null
    private val reported = mutableSetOf<String>()

    @Volatile
    private var voices: List<VoiceInfo> = emptyList()

    val isReady: Boolean get() = ready
    val voiceCount: Int get() = voices.size

    fun init() {
        if (tts != null) return
        tts = TextToSpeech(appContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            initFailed = !ready
            DiagLog.log("TTS", "初始化 status=$status ready=$ready")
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

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        main.post { onSpeakingChanged(false) }
                    }
                })
                refreshVoices()
            }
            pending?.invoke()
            pending = null
            // 无论成功失败都通知界面，否则设置页会一直停在「正在读取语音包」
            main.post { onReady() }
        }
    }

    /** 重新读取引擎音色列表（装完语音包后调用）。 */
    fun refreshVoices() {
        val engine = tts ?: return
        voices = runCatching {
            engine.voices.orEmpty().map { voice ->
                VoiceInfo(
                    name = voice.name,
                    tag = voice.locale.toLanguageTag(),
                    quality = voice.quality,
                    needsNetwork = voice.isNetworkConnectionRequired,
                )
            }
        }.getOrDefault(emptyList())
        val covered = voices.map { VoiceSelector.primaryOf(it.tag) }.distinct().size
        DiagLog.log("TTS", "可用音色 ${voices.size} 个，覆盖 $covered 个语言标签")
    }

    /** 所有支持语种的语音包状态（设置页展示用）。 */
    fun statuses(): List<VoiceStatus> = Lang.entries.map { lang ->
        VoiceStatus(
            lang = lang,
            voice = VoiceSelector.pick(voices, lang),
            count = voices.count { VoiceSelector.matches(it.tag, lang) },
        )
    }

    fun installedCount(): Int = Lang.entries.count { VoiceSelector.pick(voices, it) != null }

    /** @return 是否已开始朗读（缺语音包或引擎未就绪返回 false） */
    fun speak(text: String, lang: Lang, rate: Float): Boolean {
        val engine = tts ?: run {
            DiagLog.log("TTS", "speak 失败：引擎为空")
            return false
        }
        if (!ready) {
            // 初始化明确失败时立刻返回 false：绝不能排队等，否则同传会白等看门狗
            if (initFailed) {
                DiagLog.log("TTS", "本机没有可用的语音合成引擎，跳过朗读")
                if (reported.add("no-engine")) onLanguageMissing(lang)
                return false
            }
            DiagLog.log("TTS", "引擎未就绪，排队等待")
            pending = { speak(text, lang, rate) }
            return true
        }
        if (text.isBlank()) return false

        val chosen = VoiceSelector.pick(voices, lang)
        val usable = applyVoice(engine, chosen) || fallbackLanguage(engine, lang)
        if (!usable) return false

        engine.setSpeechRate(rate.coerceIn(0.5f, 2.5f))
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u${System.currentTimeMillis()}")
        DiagLog.log(
            "TTS",
            "speak lang=${lang.code} len=${text.length} voice=${chosen?.tag ?: "回退"} result=$result",
        )
        return result == TextToSpeech.SUCCESS
    }

    private fun applyVoice(engine: TextToSpeech, chosen: VoiceInfo?): Boolean {
        if (chosen == null) return false
        val voice = engine.voices.orEmpty().firstOrNull { it.name == chosen.name } ?: return false
        return runCatching {
            engine.voice = voice
            DiagLog.log(
                "TTS",
                "选用音色 tag=${chosen.tag} 离线=${!chosen.needsNetwork} quality=${chosen.quality}",
            )
            true
        }.getOrElse {
            DiagLog.log("TTS", "设置音色失败：${it.javaClass.simpleName}")
            false
        }
    }

    private fun fallbackLanguage(engine: TextToSpeech, lang: Lang): Boolean {
        val locale = runCatching { Locale.forLanguageTag(lang.bcp47) }.getOrDefault(Locale.US)
        val available = engine.isLanguageAvailable(locale)
        DiagLog.log("TTS", "无匹配音色，回退 setLanguage ${lang.bcp47} available=$available")
        if (available < 0) {
            if (reported.add(lang.code)) onLanguageMissing(lang)
            return false
        }
        engine.language = locale
        return true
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
        initFailed = false
        pending = null
        voices = emptyList()
    }
}
