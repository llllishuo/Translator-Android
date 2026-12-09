package com.dsh.simultrans.data

import android.content.Context
import com.dsh.simultrans.net.ApiConfig

/**
 * 全部本地设置（SharedPreferences）。
 * API Key 只保存在本机应用私有目录，且 allowBackup=false，不会进入云端备份。
 */
class AppPrefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun put(block: android.content.SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).apply()
    }

    var provider: Provider
        get() = Provider.fromName(sp.getString(KEY_PROVIDER, Provider.DEEPSEEK.name))
        set(value) = put { putString(KEY_PROVIDER, value.name) }

    var baseUrl: String
        get() = sp.getString(KEY_BASE_URL, Provider.DEEPSEEK.baseUrl).orEmpty()
        set(value) = put { putString(KEY_BASE_URL, value) }

    var apiKey: String
        get() = sp.getString(KEY_API_KEY, "").orEmpty()
        set(value) = put { putString(KEY_API_KEY, value) }

    var model: String
        get() = sp.getString(KEY_MODEL, Provider.DEEPSEEK.model).orEmpty()
        set(value) = put { putString(KEY_MODEL, value) }

    var temperature: Float
        get() = sp.getFloat(KEY_TEMPERATURE, 0.3f)
        set(value) = put { putFloat(KEY_TEMPERATURE, value) }

    var streaming: Boolean
        get() = sp.getBoolean(KEY_STREAMING, true)
        set(value) = put { putBoolean(KEY_STREAMING, value) }

    var customPrompt: String
        get() = sp.getString(KEY_PROMPT, "").orEmpty()
        set(value) = put { putString(KEY_PROMPT, value) }

    var sourceLang: Lang
        get() = Lang.fromCode(sp.getString(KEY_SRC_LANG, Lang.ZH.code))
        set(value) = put { putString(KEY_SRC_LANG, value.code) }

    var targetLang: Lang
        get() = Lang.fromCode(sp.getString(KEY_TGT_LANG, Lang.EN.code))
        set(value) = put { putString(KEY_TGT_LANG, value.code) }

    /** 文本翻译：边打边译（打字停顿一下自动翻译，不必点按钮） */
    var autoTranslate: Boolean
        get() = sp.getBoolean(KEY_AUTO_TRANSLATE, true)
        set(value) = put { putBoolean(KEY_AUTO_TRANSLATE, value) }

    /** 最近一次成功识别的语言：同传下一句优先用它去听，避免每次都从"另一种语言"空跑一遍 */
    var lastSpokenLang: Lang
        get() = Lang.fromCode(sp.getString(KEY_LAST_SPOKEN, Lang.ZH.code))
        set(value) = put { putString(KEY_LAST_SPOKEN, value.code) }

    /** 同传：边说边译（部分识别结果先译一遍） */
    var livePreview: Boolean
        get() = sp.getBoolean(KEY_LIVE_PREVIEW, true)
        set(value) = put { putBoolean(KEY_LIVE_PREVIEW, value) }

    /** 同传：自动朗读译文 */
    var ttsEnabled: Boolean
        get() = sp.getBoolean(KEY_TTS, true)
        set(value) = put { putBoolean(KEY_TTS, value) }

    var ttsRate: Float
        get() = sp.getFloat(KEY_TTS_RATE, 1.0f)
        set(value) = put { putFloat(KEY_TTS_RATE, value) }

    fun config(): ApiConfig = ApiConfig(
        baseUrl = baseUrl.trim(),
        apiKey = apiKey.trim(),
        model = model.trim(),
        temperature = temperature.toDouble(),
        streaming = streaming,
    )

    fun isConfigured(): Boolean {
        val p = provider
        val keyOk = apiKey.isNotBlank() || !p.needsKey
        return baseUrl.isNotBlank() && model.isNotBlank() && keyOk
    }

    fun applyProvider(p: Provider) {
        provider = p
        if (p != Provider.CUSTOM) {
            baseUrl = p.baseUrl
            model = p.model
        }
    }

    private companion object {
        const val KEY_PROVIDER = "provider"
        const val KEY_BASE_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_TEMPERATURE = "temperature"
        const val KEY_STREAMING = "streaming"
        const val KEY_PROMPT = "custom_prompt"
        const val KEY_SRC_LANG = "src_lang"
        const val KEY_TGT_LANG = "tgt_lang"
        const val KEY_AUTO_TRANSLATE = "auto_translate"
        const val KEY_LAST_SPOKEN = "last_spoken_lang"
        const val KEY_LIVE_PREVIEW = "live_preview"
        const val KEY_TTS = "tts_enabled"
        const val KEY_TTS_RATE = "tts_rate"
    }
}
