package com.dsh.simultrans.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.dsh.simultrans.R
import com.dsh.simultrans.data.AppPrefs
import com.dsh.simultrans.data.HistoryEntry
import com.dsh.simultrans.data.HistoryStore
import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.databinding.ActivityMainBinding
import com.dsh.simultrans.interp.Interpreter
import com.dsh.simultrans.speech.RecognitionErrors
import com.dsh.simultrans.speech.RecognitionPolicy
import com.dsh.simultrans.speech.RecognizerController
import com.dsh.simultrans.speech.TtsSpeaker
import com.dsh.simultrans.translate.AutoTranslateGate
import com.dsh.simultrans.translate.Translator
import com.dsh.simultrans.util.DiagLog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPrefs
    private lateinit var history: HistoryStore
    private lateinit var translator: Translator
    private lateinit var speech: RecognizerController
    private lateinit var tts: TtsSpeaker
    private lateinit var interpreter: Interpreter
    private lateinit var adapter: TurnAdapter

    private val turns = mutableListOf<HistoryEntry>()
    private var liveTurn: HistoryEntry? = null
    private var translateJob: Job? = null
    private var pendingMicAction: (() -> Unit)? = null

    private var dictating = false
    private var dictationOrder: List<Lang> = emptyList()
    private var dictationIndex = 0

    /** 上一次已经翻译过的原文，避免同一段文字重复请求 */
    private var lastTranslatedSource = ""

    /** 上一次译文的语言（朗读时用它，而不是固定用「目标语言」） */
    private var lastResultLang: Lang? = null
    private var lastErrorToastAt = 0L
    private var lastErrorToastMsg = ""

    private val autoTranslateRunnable = Runnable { translateText(autoTriggered = true) }

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingMicAction
            pendingMicAction = null
            if (granted && action != null) {
                action()
            } else if (!granted) {
                toast(getString(R.string.msg_mic_denied))
            }
        }

    private val settingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            syncFromPrefs()
        }

    /** 同传界面的回调：维护「正在识别中的那一轮」气泡。 */
    private val effects = object : Interpreter.Effects {
        override fun onState(state: Interpreter.State) = renderState(state)

        override fun onListeningLanguage(lang: Lang) {
            binding.listenLang.text = getString(R.string.listening_language, lang.label)
        }

        override fun onUncertain() {
            binding.listenLang.text = getString(R.string.retry_hint)
        }

        override fun onPartial(text: String) {
            val live = ensureLive() ?: return
            liveTurn = live.copy(source = text)
            renderTurns(scroll = true, withLive = true)
        }

        override fun onSource(text: String, from: Lang, to: Lang) {
            val live = ensureLive() ?: return
            liveTurn = live.copy(source = text, fromLabel = from.label, toLabel = to.label)
            renderTurns(scroll = true, withLive = true)
        }

        override fun onStreaming(text: String) {
            val live = liveTurn ?: return
            liveTurn = live.copy(target = text)
            renderTurns(scroll = true, withLive = true)
        }

        override fun onTranslation(text: String, from: Lang, to: Lang) {
            val live = liveTurn
            val id = live?.id ?: System.currentTimeMillis()
            val source = live?.source.orEmpty()
            if (source.isBlank()) {
                discardLive()
                return
            }
            history.addEntry(
                HistoryEntry(
                    id = id,
                    time = System.currentTimeMillis(),
                    fromLabel = from.label,
                    toLabel = to.label,
                    source = source,
                    target = text,
                )
            )
            liveTurn = null
            reloadTurns()
        }

        override fun onError(message: String) {
            discardLive()
            toast(message)
        }

        override fun onSessionEnded() {
            discardLive()
            binding.listenLang.text = ""
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        DiagLog.init(this)
        DiagLog.log("UI", "MainActivity onCreate")
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        prefs = AppPrefs(this)
        history = HistoryStore(this)
        translator = Translator(
            configProvider = { prefs.config() },
            customPromptProvider = { prefs.customPrompt },
        )

        speech = RecognizerController(this)
        tts = TtsSpeaker(
            context = this,
            onSpeakingChanged = { speaking ->
                if (!speaking && ::interpreter.isInitialized) interpreter.onSpeakFinished()
            },
            onLanguageMissing = { lang -> toast(getString(R.string.msg_tts_missing, lang.label)) },
        )

        interpreter = Interpreter(
            scope = lifecycleScope,
            speech = speech,
            tts = tts,
            translator = translator,
            prefs = prefs,
            effects = effects,
        )
        tts.init()

        adapter = TurnAdapter()
        binding.turnList.layoutManager = LinearLayoutManager(this)
        binding.turnList.adapter = adapter

        setupToolbar()
        setupMode()
        setupLanguages()
        setupTextPanel()
        setupVoicePanel()
        syncFromPrefs()
        reloadTurns()
        renderState(Interpreter.State.IDLE)

        // 调试/自动化钩子：am start --es prefill "文本" 可直接预填输入框并触发翻译
        intent?.getStringExtra(EXTRA_PREFILL)?.takeIf { it.isNotBlank() }?.let { prefill ->
            DiagLog.log("UI", "预填输入 len=${prefill.length}")
            binding.inputText.setText(prefill)
            binding.inputText.setSelection(prefill.length)
            scheduleAutoTranslate()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::history.isInitialized) reloadTurns()
    }

    override fun onPause() {
        translateJob?.cancel()
        if (::interpreter.isInitialized) interpreter.stop()
        if (dictating) {
            speech.cancel()
            finishDictationUi()
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (::speech.isInitialized) speech.destroy()
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------- 骨架

    private fun applyInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun setupToolbar() {
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_history -> {
                    startActivity(Intent(this, HistoryActivity::class.java))
                    true
                }

                R.id.action_settings -> {
                    settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
                    true
                }

                else -> false
            }
        }
    }

    private fun setupMode() {
        binding.modeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val textMode = checkedId == R.id.btnModeText
            binding.panelText.visibility = if (textMode) View.VISIBLE else View.GONE
            binding.panelVoice.visibility = if (textMode) View.GONE else View.VISIBLE
            if (textMode) {
                interpreter.stop()
            } else {
                hideKeyboard()
            }
        }
        binding.modeGroup.check(R.id.btnModeText)
    }

    private fun setupLanguages() {
        binding.srcLang.setAdapter(ArrayAdapter(this, R.layout.item_dropdown, Lang.labels()))
        binding.tgtLang.setAdapter(ArrayAdapter(this, R.layout.item_dropdown, Lang.labels()))

        binding.srcLang.setOnItemClickListener { _, _, position, _ ->
            val picked = Lang.entries.getOrNull(position) ?: return@setOnItemClickListener
            if (picked == prefs.targetLang) {
                prefs.targetLang = prefs.sourceLang
                binding.tgtLang.setText(prefs.targetLang.label, false)
            }
            prefs.sourceLang = picked
            onLanguagesChanged()
        }

        binding.tgtLang.setOnItemClickListener { _, _, position, _ ->
            val picked = Lang.entries.getOrNull(position) ?: return@setOnItemClickListener
            if (picked == prefs.sourceLang) {
                prefs.sourceLang = prefs.targetLang
                binding.srcLang.setText(prefs.sourceLang.label, false)
            }
            prefs.targetLang = picked
            onLanguagesChanged()
        }

        binding.swapBtn.setOnClickListener { swapLanguages() }
    }

    private fun setupTextPanel() {
        binding.translateBtn.setOnClickListener { translateText() }
        binding.clearBtn.setOnClickListener {
            translateJob?.cancel()
            lastTranslatedSource = ""
            lastResultLang = null
            binding.inputText.setText("")
            binding.resultCard.visibility = View.GONE
            binding.resultText.text = ""
            binding.resultDirection.setText(R.string.label_result)
        }
        binding.copyBtn.setOnClickListener {
            val text = binding.resultText.text?.toString().orEmpty()
            if (text.isBlank()) {
                toast(getString(R.string.msg_empty))
            } else {
                copyToClipboard(text)
            }
        }
        binding.speakBtn.setOnClickListener {
            val text = binding.resultText.text?.toString().orEmpty()
            if (text.isBlank()) {
                toast(getString(R.string.msg_empty))
            } else {
                tts.speak(text, lastResultLang ?: prefs.targetLang, prefs.ttsRate)
            }
        }
        binding.micTextBtn.setOnClickListener { toggleDictation() }

        // 边打边译（DeepL 手感）：打字停顿一下就自动翻译，不必点按钮
        binding.switchAuto.isChecked = prefs.autoTranslate
        binding.switchAuto.setOnCheckedChangeListener { _, checked ->
            prefs.autoTranslate = checked
            if (checked) {
                scheduleAutoTranslate()
            } else {
                binding.root.removeCallbacks(autoTranslateRunnable)
            }
        }
        binding.inputText.doAfterTextChanged { editable ->
            if (!prefs.autoTranslate) return@doAfterTextChanged
            if (editable?.toString().isNullOrBlank()) {
                binding.root.removeCallbacks(autoTranslateRunnable)
                return@doAfterTextChanged
            }
            scheduleAutoTranslate()
        }
    }

    private fun scheduleAutoTranslate() {
        binding.root.removeCallbacks(autoTranslateRunnable)
        binding.root.postDelayed(autoTranslateRunnable, AUTO_TRANSLATE_DELAY_MS)
    }

    private fun setupVoicePanel() {
        binding.switchTts.isChecked = prefs.ttsEnabled
        binding.switchLive.isChecked = prefs.livePreview
        binding.switchTts.setOnCheckedChangeListener { _, checked ->
            prefs.ttsEnabled = checked
            if (!checked) tts.stop()
        }
        binding.switchLive.setOnCheckedChangeListener { _, checked -> prefs.livePreview = checked }

        // 唯一按键：开始 / 停止
        binding.micMain.setOnClickListener {
            if (interpreter.isRunning) {
                DiagLog.log("UI", "点击停止同传")
                interpreter.stop()
                return@setOnClickListener
            }
            if (!prefs.isConfigured()) {
                showConfigureDialog()
                return@setOnClickListener
            }
            if (!speech.isAvailable()) {
                DiagLog.log("UI", "本机没有识别服务，拒绝开始")
                toast(getString(R.string.msg_no_asr))
                return@setOnClickListener
            }
            DiagLog.log("UI", "点击开始同传")
            ensureMicPermission { interpreter.toggle(prefs.sourceLang, prefs.targetLang) }
        }
    }

    // ------------------------------------------------------------- 文本翻译

    /**
     * @param autoTriggered true 表示由「边打边译」触发：要过防抖/去重闸门，错误提示也去重
     */
    private fun translateText(autoTriggered: Boolean = false) {
        val source = binding.inputText.text?.toString()?.trim().orEmpty()
        if (source.isEmpty()) {
            if (!autoTriggered) toast(getString(R.string.msg_enter_text))
            return
        }
        if (autoTriggered && !AutoTranslateGate.shouldTranslate(
                enabled = prefs.autoTranslate,
                text = source,
                lastTranslated = lastTranslatedSource,
                hasPending = translateJob?.isActive == true,
            )
        ) {
            return
        }
        if (!prefs.isConfigured()) {
            if (!autoTriggered) showConfigureDialog()
            return
        }

        if (!autoTriggered) hideKeyboard()
        translateJob?.cancel()
        tts.stop()
        binding.resultCard.visibility = View.VISIBLE
        binding.resultProgress.visibility = View.VISIBLE
        binding.resultText.text = ""

        val a = prefs.sourceLang
        val b = prefs.targetLang
        // 语言对互译：不按左右定方向，输入更像哪边就翻成另一边
        binding.resultDirection.setText(R.string.direction_auto)

        translateJob = lifecycleScope.launch {
            try {
                val result = translator.translateWithinPair(source, a, b) { acc ->
                    binding.root.post { binding.resultText.text = acc }
                }
                binding.resultText.text = result.text
                lastTranslatedSource = source
                lastResultLang = result.to
                binding.resultDirection.text =
                    getString(R.string.pair_arrow_dir, result.fromLabel, result.to.label)
                history.addEntry(
                    HistoryEntry(
                        id = System.currentTimeMillis(),
                        time = System.currentTimeMillis(),
                        fromLabel = result.fromLabel,
                        toLabel = result.to.label,
                        source = source,
                        target = result.text,
                    )
                )
                reloadTurns()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                binding.resultText.text = ""
                val message = e.message ?: getString(R.string.msg_translate_failed)
                if (autoTriggered) toastThrottled(message) else toast(message)
            } finally {
                binding.resultProgress.visibility = View.GONE
            }
        }
    }

    // ------------------------------------------------------------- 语音输入（文本页）

    private fun toggleDictation() {
        if (dictating) {
            speech.cancel()
            finishDictationUi()
            return
        }
        if (!prefs.isConfigured()) {
            showConfigureDialog()
            return
        }
        ensureMicPermission {
            dictating = true
            // 与同传共用同一套策略：自动识别时先听我的语言，不可信再换对方语言
            dictationOrder = RecognitionPolicy.order(
                myLang = prefs.sourceLang,
                otherLang = prefs.targetLang,
                preferred = prefs.lastSpokenLang.takeIf { it == prefs.sourceLang || it == prefs.targetLang }
                    ?: prefs.sourceLang,
                autoDetect = true,
            )
            dictationIndex = 0
            binding.micTextBtn.setIconResource(R.drawable.ic_stop)
            binding.micTextBtn.contentDescription = getString(R.string.btn_stop)
            binding.inputLayout.hint = getString(R.string.state_listening)
            listenDictation(dictationOrder[dictationIndex])
        }
    }

    private fun listenDictation(lang: Lang) {
        speech.start(lang, object : RecognizerController.Listener {
            override fun onReady() = Unit

            override fun onEndOfSpeech() = Unit

            override fun onPartial(text: String) {
                binding.inputText.setText(text)
                binding.inputText.setSelection(text.length)
            }

            override fun onFinal(text: String, confidence: Float) {
                if (RecognitionPolicy.isTrustworthy(lang, text, confidence, prefs.sourceLang)) {
                    finishDictationUi()
                    binding.inputText.setText(text)
                    binding.inputText.setSelection(text.length)
                    translateText()
                } else {
                    advanceDictation(lang, null)
                }
            }

            override fun onError(code: Int, message: String) {
                if (!RecognitionErrors.isRecoverable(code)) {
                    finishDictationUi()
                    toast(message)
                    return
                }
                advanceDictation(lang, message)
            }
        })
    }

    private fun advanceDictation(lang: Lang, hint: String?) {
        dictationIndex++
        if (dictationIndex < dictationOrder.size) {
            listenDictation(dictationOrder[dictationIndex])
            return
        }
        finishDictationUi()
        toast(hint?.takeIf { it.isNotBlank() } ?: getString(R.string.dictation_failed))
    }

    private fun finishDictationUi() {
        dictating = false
        binding.micTextBtn.setIconResource(R.drawable.ic_mic)
        binding.micTextBtn.contentDescription = getString(R.string.btn_voice)
        binding.inputLayout.hint = getString(R.string.label_input)
    }

    // ------------------------------------------------------------- 对话列表

    private fun reloadTurns() {
        turns.clear()
        turns.addAll(history.load().sortedBy { it.time })
        renderTurns(scroll = true, withLive = liveTurn != null)
    }

    private fun renderTurns(scroll: Boolean, withLive: Boolean) {
        if (!::binding.isInitialized) return
        val items = ArrayList<HistoryEntry>(turns.size + 1)
        items.addAll(turns)
        if (withLive) liveTurn?.let { items.add(it) }
        adapter.submitList(items) {
            if (scroll && items.isNotEmpty()) binding.turnList.scrollToPosition(items.size - 1)
        }
        binding.emptyHint.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun ensureLive(): HistoryEntry? {
        liveTurn?.let { return it }
        val now = System.currentTimeMillis()
        val live = HistoryEntry(
            id = now,
            time = now,
            fromLabel = "",
            toLabel = "",
            source = "",
            target = "",
            live = true,
        )
        liveTurn = live
        return live
    }

    private fun discardLive() {
        liveTurn = null
        renderTurns(scroll = false, withLive = false)
    }

    // ------------------------------------------------------------- 状态

    private fun renderState(state: Interpreter.State) {
        if (!::binding.isInitialized) return
        val running = state != Interpreter.State.IDLE
        binding.micMain.setIconResource(if (running) R.drawable.ic_stop else R.drawable.ic_mic)
        binding.micMain.contentDescription =
            getString(if (running) R.string.btn_stop else R.string.btn_start)
        binding.voiceStatus.setText(
            when (state) {
                Interpreter.State.IDLE -> R.string.state_idle_hint
                Interpreter.State.LISTENING -> R.string.state_listening
                Interpreter.State.TRANSLATING -> R.string.state_translating
                Interpreter.State.SPEAKING -> R.string.state_speaking
            }
        )
        if (!running) binding.listenLang.text = ""
    }

    private fun onLanguagesChanged() {
        if (::interpreter.isInitialized && interpreter.isRunning) interpreter.stop()
    }

    private fun swapLanguages() {
        val source = prefs.sourceLang
        prefs.sourceLang = prefs.targetLang
        prefs.targetLang = source
        binding.srcLang.setText(prefs.sourceLang.label, false)
        binding.tgtLang.setText(prefs.targetLang.label, false)
        onLanguagesChanged()
    }

    private fun syncFromPrefs() {
        binding.srcLang.setText(prefs.sourceLang.label, false)
        binding.tgtLang.setText(prefs.targetLang.label, false)
        binding.switchTts.isChecked = prefs.ttsEnabled
        binding.switchLive.isChecked = prefs.livePreview
        binding.switchAuto.isChecked = prefs.autoTranslate
    }

    // ------------------------------------------------------------- 杂项

    private fun ensureMicPermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
            return
        }
        DiagLog.log("UI", "请求麦克风权限")
        pendingMicAction = action
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun copyToClipboard(text: String) {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("translation", text))
        toast(getString(R.string.msg_copied))
    }

    private fun hideKeyboard() {
        val ime = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        ime.hideSoftInputFromWindow(binding.root.windowToken, 0)
    }

    private fun showConfigureDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.not_configured_title)
            .setMessage(R.string.not_configured_msg)
            .setPositiveButton(R.string.go_settings) { _, _ ->
                settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toast(message: String) {
        if (message.isBlank()) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** 自动翻译失败时不要把同一个错误每隔半秒弹一遍 */
    private fun toastThrottled(message: String) {
        if (message.isBlank()) return
        val now = System.currentTimeMillis()
        if (message == lastErrorToastMsg && now - lastErrorToastAt < 6000) return
        lastErrorToastMsg = message
        lastErrorToastAt = now
        toast(message)
    }

    private companion object {
        const val AUTO_TRANSLATE_DELAY_MS = 700L

        /** 调试钩子：`adb shell am start ... --es prefill "文本"` */
        const val EXTRA_PREFILL = "prefill"
    }
}
