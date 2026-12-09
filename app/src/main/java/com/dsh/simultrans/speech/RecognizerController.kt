package com.dsh.simultrans.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.util.DiagLog

/**
 * 系统 SpeechRecognizer 的薄封装：把回调统一成「就绪 / 部分结果 / 最终结果 / 出错」，
 * 并保证多轮使用时不残留上一个 recognizer 实例。
 *
 * 所有方法都可以从主线程调用；内部统一 post 到主线程执行（SpeechRecognizer 要求主线程）。
 */
class RecognizerController(private val context: Context) {

    interface Listener {
        fun onReady()

        /** 边说边出的中间结果 */
        fun onPartial(text: String)

        /** 这一句的最终识别结果；[confidence] 为引擎给的置信度，0~1，-1 表示引擎没给 */
        fun onFinal(text: String, confidence: Float)

        fun onEndOfSpeech()

        fun onError(code: Int, message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var partialCount = 0

    val isListening: Boolean get() = listening

    fun isAvailable(): Boolean = runCatching {
        SpeechRecognizer.isRecognitionAvailable(context)
    }.getOrDefault(false)

    fun start(lang: Lang, listener: Listener) {
        main.post {
            if (!isAvailable()) {
                DiagLog.log("ASR", "无可用识别服务")
                listener.onError(
                    SpeechRecognizer.ERROR_CLIENT,
                    "本机没有可用的语音识别服务，请在系统里启用语音输入（如 Google 语音服务 / 各家语音助手）"
                )
                return@post
            }
            release()
            partialCount = 0
            val r = SpeechRecognizer.createSpeechRecognizer(context)
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                    DiagLog.log("ASR", "onReady lang=${lang.code}")
                    listener.onReady()
                }

                override fun onBeginningOfSpeech() {
                    DiagLog.log("ASR", "onBeginningOfSpeech")
                }

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    DiagLog.log("ASR", "onEndOfSpeech")
                    listener.onEndOfSpeech()
                }

                override fun onError(error: Int) {
                    listening = false
                    DiagLog.log("ASR", "onError code=$error partials=$partialCount")
                    main.post { release() }
                    listener.onError(error, RecognitionErrors.message(error))
                }

                override fun onResults(results: Bundle?) {
                    listening = false
                    val text = firstResult(results)
                    val confidence = firstConfidence(results)
                    DiagLog.log(
                        "ASR",
                        "onResults len=${text.length} conf=$confidence partials=$partialCount",
                    )
                    main.post { release() }
                    if (text.isNotEmpty()) {
                        listener.onFinal(text, confidence)
                    } else {
                        listener.onError(
                            SpeechRecognizer.ERROR_NO_MATCH,
                            RecognitionErrors.message(SpeechRecognizer.ERROR_NO_MATCH)
                        )
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = firstResult(partialResults)
                    if (text.isEmpty()) return
                    partialCount++
                    if (partialCount == 1 || partialCount % 10 == 0) {
                        DiagLog.log("ASR", "onPartial #$partialCount len=${text.length}")
                    }
                    listener.onPartial(text)
                }

                override fun onEvent(eventType: Int, params: Bundle?) {
                    DiagLog.log("ASR", "onEvent type=$eventType")
                }
            })
            recognizer = r
            listening = true
            DiagLog.log("ASR", "startListening lang=${lang.code}")
            runCatching { r.startListening(intentFor(lang)) }
                .onFailure {
                    listening = false
                    DiagLog.log("ASR", "startListening 抛异常：${it.javaClass.simpleName} ${it.message}")
                    listener.onError(SpeechRecognizer.ERROR_CLIENT, "无法启动语音识别：${it.message}")
                }
        }
    }

    /** 让引擎把当前这句话收尾（按住说话松手、或超时兜底时用）。 */
    fun stop() {
        main.post {
            listening = false
            DiagLog.log("ASR", "stopListening")
            runCatching { recognizer?.stopListening() }
        }
    }

    /** 立刻放弃当前这句话，不产生结果回调。 */
    fun cancel() {
        main.post {
            listening = false
            DiagLog.log("ASR", "cancel")
            runCatching { recognizer?.cancel() }
            release()
        }
    }

    fun destroy() {
        main.post { release() }
    }

    private fun release() {
        listening = false
        val r = recognizer ?: return
        recognizer = null
        runCatching { r.cancel() }
        runCatching { r.destroy() }
    }

    private fun firstResult(bundle: Bundle?): String = bundle
        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.firstOrNull()
        ?.trim()
        .orEmpty()

    /** 引擎不一定提供置信度；没有时返回 -1（调用方应视为「未知」而不是「很差」）。 */
    private fun firstConfidence(bundle: Bundle?): Float {
        val scores = runCatching {
            bundle?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
        }.getOrNull() ?: return -1f
        return if (scores.isNotEmpty()) scores[0] else -1f
    }

    private fun intentFor(lang: Lang): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.bcp47)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang.bcp47)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        // 缩短引擎判断「说完了」的静音时长，同传切句更利落（部分引擎会忽略这些隐藏参数）
        putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", 900L)
        putExtra("android.speech.extra.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", 700L)
        putExtra("android.speech.extra.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS", 400L)
    }
}
