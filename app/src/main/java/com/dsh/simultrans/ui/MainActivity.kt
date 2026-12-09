package com.dsh.simultrans.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.dsh.simultrans.R
import com.dsh.simultrans.data.AppPrefs
import com.dsh.simultrans.data.HistoryStore
import com.dsh.simultrans.data.Lang
import com.dsh.simultrans.databinding.ActivityMainBinding
import com.dsh.simultrans.interp.Direction
import com.dsh.simultrans.interp.Interpreter
import com.dsh.simultrans.speech.RecognizerController
import com.dsh.simultrans.speech.TtsSpeaker
import com.dsh.simultrans.translate.Translator
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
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

    private var translateJob: Job? = null
    private var pendingMicAction: (() -> Unit)? = null
    private var lastSource: Lang = Lang.ZH
    private var lastTarget: Lang = Lang.EN

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingMicAction
            pendingMicAction = null
            if (granted && action != null) action() else if (!granted) toast(getString(R.string.msg_mic_denied))
        }

    private val historyLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val source = data.getStringExtra(HistoryActivity.EXTRA_SOURCE).orEmpty()
            val target = data.getStringExtra(HistoryActivity.EXTRA_TARGET).orEmpty()
            if (source.isNotBlank()) {
                binding.modeGroup.check(R.id.btnModeText)
                binding.inputText.setText(source)
                binding.resultCard.visibility = View.VISIBLE
                binding.resultText.text = target
            }
        }

    private val settingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshFromPrefs()
        }

    private class CardViews(
        val card: MaterialCardView,
        val pair: TextView,
        val status: TextView,
        val source: TextView,
        val target: TextView,
        val mic: MaterialButton,
    )

    private val cardAViews: CardViews by lazy {
        CardViews(binding.cardA, binding.pairA, binding.statusA, binding.srcA, binding.tgtA, binding.micA)
    }
    private val cardBViews: CardViews by lazy {
        CardViews(binding.cardB, binding.pairB, binding.statusB, binding.srcB, binding.tgtB, binding.micB)
    }

    private val effects = object : Interpreter.Effects {
        override fun onState(state: Interpreter.State) {
            renderState(state, interpreter.currentDirection)
        }

        override fun onDirection(dir: Direction?) {
            renderState(interpreter.currentState, dir)
        }

        override fun onPartial(text: String) {
            viewsFor(interpreter.currentDirection)?.source?.text = text
        }

        override fun onFinalSource(text: String) {
            viewsFor(interpreter.currentDirection)?.source?.text = text
        }

        override fun onStreaming(card: Direction, text: String) {
            viewsFor(card)?.target?.text = text
        }

        override fun onTranslation(
            card: Direction,
            actualFrom: Lang,
            actualTo: Lang,
            source: String,
            text: String,
        ) {
            val views = viewsFor(card) ?: return
            views.pair.text = getString(R.string.pair_label, actualFrom.label, actualTo.label)
            views.source.text = source
            views.target.text = text
            history.add(source = source, target = text, from = actualFrom.label, to = actualTo.label)
        }

        override fun onError(message: String) {
            toast(message)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
            onSpeakingChanged = { speaking -> if (!speaking && ::interpreter.isInitialized) interpreter.onSpeakFinished() },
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

        setupToolbar()
        setupLanguages()
        setupMode()
        setupText()
        setupVoice()
        renderState(Interpreter.State.IDLE, null)
    }

    override fun onPause() {
        translateJob?.cancel()
        if (::interpreter.isInitialized) interpreter.stop()
        super.onPause()
    }

    override fun onDestroy() {
        if (::speech.isInitialized) speech.destroy()
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------- 界面骨架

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
                    historyLauncher.launch(Intent(this, HistoryActivity::class.java))
                    true
                }

                R.id.action_settings -> {
                    openSettings()
                    true
                }

                else -> false
            }
        }
    }

    private fun setupLanguages() {
        val adapter = ArrayAdapter(this, R.layout.item_dropdown, Lang.labels())
        binding.srcLang.setAdapter(adapter)
        binding.tgtLang.setAdapter(adapter)
        lastSource = prefs.sourceLang
        lastTarget = prefs.targetLang
        binding.srcLang.setText(prefs.sourceLang.label, false)
        binding.tgtLang.setText(prefs.targetLang.label, false)

        binding.srcLang.setOnItemClickListener { _, _, position, _ ->
            val picked = Lang.entries.getOrNull(position) ?: return@setOnItemClickListener
            if (picked == prefs.targetLang) {
                val other = lastSource
                if (other != picked) {
                    prefs.targetLang = other
                    binding.tgtLang.setText(other.label, false)
                    lastTarget = other
                }
            }
            prefs.sourceLang = picked
            lastSource = picked
            onLangsChanged()
        }

        binding.tgtLang.setOnItemClickListener { _, _, position, _ ->
            val picked = Lang.entries.getOrNull(position) ?: return@setOnItemClickListener
            if (picked == prefs.sourceLang) {
                val other = lastTarget
                if (other != picked) {
                    prefs.sourceLang = other
                    binding.srcLang.setText(other.label, false)
                    lastSource = other
                }
            }
            prefs.targetLang = picked
            lastTarget = picked
            onLangsChanged()
        }

        binding.swapBtn.setOnClickListener { swapLanguages() }
        onLangsChanged()
    }

    private fun setupMode() {
        binding.modeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val textMode = checkedId == R.id.btnModeText
            binding.panelText.visibility = if (textMode) View.VISIBLE else View.GONE
            binding.panelVoice.visibility = if (textMode) View.GONE else View.VISIBLE
            if (textMode) interpreter.stop()
        }
        binding.modeGroup.check(R.id.btnModeText)
    }

    private fun setupText() {
        binding.translateBtn.setOnClickListener { translateText() }

        binding.clearBtn.setOnClickListener {
            binding.inputText.setText("")
            binding.inputLayout.error = null
            binding.resultCard.visibility = View.GONE
            binding.resultText.text = ""
        }

        binding.copyBtn.setOnClickListener {
            val text = binding.resultText.text?.toString().orEmpty()
            if (text.isBlank()) {
                toast(getString(R.string.msg_empty))
                return@setOnClickListener
            }
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("translation", text))
            toast(getString(R.string.msg_copied))
        }

        binding.speakBtn.setOnClickListener {
            val text = binding.resultText.text?.toString().orEmpty()
            if (text.isBlank()) {
                toast(getString(R.string.msg_empty))
                return@setOnClickListener
            }
            tts.speak(text, prefs.targetLang, prefs.ttsRate)
        }
    }

    private fun setupVoice() {
        binding.switchLoop.isChecked = prefs.autoLoop
        binding.switchLive.isChecked = prefs.livePreview
        binding.switchTts.isChecked = prefs.ttsEnabled
        binding.switchHold.isChecked = prefs.holdToTalk

        binding.switchLoop.setOnCheckedChangeListener { _, checked ->
            prefs.autoLoop = checked
            if (!checked && interpreter.isLooping) interpreter.stop()
        }
        binding.switchLive.setOnCheckedChangeListener { _, checked -> prefs.livePreview = checked }
        binding.switchTts.setOnCheckedChangeListener { _, checked ->
            prefs.ttsEnabled = checked
            if (!checked) tts.stop()
        }
        binding.switchHold.setOnCheckedChangeListener { _, checked -> prefs.holdToTalk = checked }

        setupMic(binding.micA, forward = true)
        setupMic(binding.micB, forward = false)
    }

    // 按住说话是纯触摸手势（松手才收尾），没有对应的"点击"语义，
    // 无障碍场景请用非按住模式下的点击按钮。
    @SuppressLint("ClickableViewAccessibility")
    private fun setupMic(button: MaterialButton, forward: Boolean) {
        button.setOnTouchListener { view, event ->
            if (!prefs.holdToTalk) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    startVoice(forward)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    interpreter.finishListening()
                    true
                }

                else -> false
            }
        }

        button.setOnClickListener {
            if (prefs.holdToTalk) return@setOnClickListener
            val dir = directionOf(forward)
            if (interpreter.currentState != Interpreter.State.IDLE && interpreter.currentDirection == dir) {
                interpreter.stop()
            } else {
                startVoice(forward)
            }
        }
    }

    // ------------------------------------------------------------- 文本翻译

    private fun translateText() {
        val source = binding.inputText.text?.toString()?.trim().orEmpty()
        if (source.isEmpty()) {
            toast(getString(R.string.msg_enter_text))
            return
        }
        if (!prefs.isConfigured()) {
            showConfigureDialog()
            return
        }

        translateJob?.cancel()
        tts.stop()
        val from = prefs.sourceLang
        val to = prefs.targetLang
        binding.resultCard.visibility = View.VISIBLE
        binding.resultProgress.visibility = View.VISIBLE
        binding.resultText.text = ""

        translateJob = lifecycleScope.launch {
            try {
                val result = translator.translate(source, from, to) { acc ->
                    binding.root.post { binding.resultText.text = acc }
                }
                binding.resultText.text = result.text
                history.add(
                    source = source,
                    target = result.text,
                    from = result.from.label,
                    to = result.to.label,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                binding.resultText.text = ""
                toast(e.message ?: getString(R.string.msg_translate_failed))
            } finally {
                binding.resultProgress.visibility = View.GONE
            }
        }
    }

    // ------------------------------------------------------------- 同传

    private fun startVoice(forward: Boolean) {
        if (!prefs.isConfigured()) {
            showConfigureDialog()
            return
        }
        ensureMicPermission {
            val dir = directionOf(forward)
            val loop = prefs.autoLoop && !prefs.holdToTalk
            if (loop) interpreter.startLoop(dir.from, dir.to) else interpreter.startOnce(dir.from, dir.to)
        }
    }

    private fun ensureMicPermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
            return
        }
        pendingMicAction = action
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun directionOf(forward: Boolean): Direction = if (forward) {
        Direction(prefs.sourceLang, prefs.targetLang)
    } else {
        Direction(prefs.targetLang, prefs.sourceLang)
    }

    private fun viewsFor(dir: Direction?): CardViews? {
        if (dir == null || !::binding.isInitialized) return null
        return if (dir.from == prefs.sourceLang) cardAViews else cardBViews
    }

    private fun renderState(state: Interpreter.State, dir: Direction?) {
        if (!::binding.isInitialized) return
        val active = if (state == Interpreter.State.IDLE) null else viewsFor(dir)
        val statusText = when (state) {
            Interpreter.State.LISTENING -> getString(R.string.state_listening)
            Interpreter.State.TRANSLATING -> getString(R.string.state_translating)
            Interpreter.State.SPEAKING -> getString(R.string.state_speaking)
            Interpreter.State.IDLE -> ""
        }
        val strokeActive = resources.getDimensionPixelSize(R.dimen.card_stroke_active)
        val strokeIdle = resources.getDimensionPixelSize(R.dimen.card_stroke)

        for (views in listOf(cardAViews, cardBViews)) {
            val isActive = active != null && views === active
            views.status.text = if (isActive) statusText else ""
            if (isActive) {
                views.mic.setText(R.string.btn_stop)
                views.mic.setIconResource(R.drawable.ic_stop)
                views.card.strokeColor = ContextCompat.getColor(this, R.color.md_primary)
                views.card.strokeWidth = strokeActive
            } else {
                views.mic.setText(R.string.btn_speak)
                views.mic.setIconResource(R.drawable.ic_mic)
                views.card.strokeColor = ContextCompat.getColor(this, R.color.md_outline_variant)
                views.card.strokeWidth = strokeIdle
            }
        }
        if (state == Interpreter.State.IDLE) resetPairLabels()
    }

    // ------------------------------------------------------------- 杂项

    private fun onLangsChanged() {
        if (::interpreter.isInitialized) interpreter.stop()
        resetPairLabels()
    }

    private fun resetPairLabels() {
        if (!::binding.isInitialized) return
        binding.pairA.text = getString(R.string.pair_label, prefs.sourceLang.label, prefs.targetLang.label)
        binding.pairB.text = getString(R.string.pair_label, prefs.targetLang.label, prefs.sourceLang.label)
    }

    private fun swapLanguages() {
        val source = prefs.sourceLang
        val target = prefs.targetLang
        prefs.sourceLang = target
        prefs.targetLang = source
        lastSource = target
        lastTarget = source
        binding.srcLang.setText(target.label, false)
        binding.tgtLang.setText(source.label, false)
        onLangsChanged()
    }

    private fun refreshFromPrefs() {
        binding.srcLang.setText(prefs.sourceLang.label, false)
        binding.tgtLang.setText(prefs.targetLang.label, false)
        lastSource = prefs.sourceLang
        lastTarget = prefs.targetLang
        binding.switchLoop.isChecked = prefs.autoLoop
        binding.switchLive.isChecked = prefs.livePreview
        binding.switchTts.isChecked = prefs.ttsEnabled
        binding.switchHold.isChecked = prefs.holdToTalk
        resetPairLabels()
    }

    private fun openSettings() {
        settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
    }

    private fun showConfigureDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.not_configured_title)
            .setMessage(R.string.not_configured_msg)
            .setPositiveButton(R.string.go_settings) { _, _ -> openSettings() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toast(message: String) {
        if (message.isBlank()) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
