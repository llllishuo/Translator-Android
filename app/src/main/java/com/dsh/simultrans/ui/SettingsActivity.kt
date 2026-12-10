package com.dsh.simultrans.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.dsh.simultrans.R
import com.dsh.simultrans.data.AppPrefs
import com.dsh.simultrans.data.Provider
import com.dsh.simultrans.databinding.ActivitySettingsBinding
import com.dsh.simultrans.databinding.ItemVoiceBinding
import com.dsh.simultrans.net.ApiConfig
import com.dsh.simultrans.net.LlmClient
import com.dsh.simultrans.speech.TtsSpeaker
import com.dsh.simultrans.util.DiagLog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs
    private lateinit var voiceTts: TtsSpeaker
    private var provider: Provider = Provider.DEEPSEEK

    private val logExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri == null) return@registerForActivityResult
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(DiagLog.snapshot().toByteArray(Charsets.UTF_8))
                }
                toast(getString(R.string.msg_log_exported))
            } catch (e: Exception) {
                toast(getString(R.string.msg_export_failed, e.message ?: ""))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        DiagLog.init(this)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        prefs = AppPrefs(this)
        setupToolbar()
        setupVoices()
        setupProviderPicker()
        loadValues()
        setupSliders()
        setupButtons()
    }

    override fun onDestroy() {
        if (::voiceTts.isInitialized) voiceTts.shutdown()
        super.onDestroy()
    }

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
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun setupProviderPicker() {
        val adapter = ArrayAdapter(this, R.layout.item_dropdown, Provider.labels())
        binding.provider.setAdapter(adapter)
        binding.provider.setOnItemClickListener { _, _, position, _ ->
            val picked = Provider.entries.getOrNull(position) ?: return@setOnItemClickListener
            provider = picked
            if (picked != Provider.CUSTOM) {
                binding.baseUrl.setText(picked.baseUrl)
                binding.model.setText(picked.model)
            }
            binding.apiKeyLayout.helperText = if (picked.needsKey) null else getString(R.string.settings_key_optional)
        }
    }

    private fun loadValues() {
        provider = prefs.provider
        binding.provider.setText(provider.label, false)
        binding.baseUrl.setText(prefs.baseUrl)
        binding.apiKey.setText(prefs.apiKey)
        binding.model.setText(prefs.model)
        binding.temperature.value = prefs.temperature.coerceIn(0f, 1f)
        binding.temperatureValue.text = formatOneDecimal(binding.temperature.value)
        binding.switchStreaming.isChecked = prefs.streaming
        binding.ttsRate.value = prefs.ttsRate.coerceIn(0.5f, 2f)
        binding.ttsRateValue.text = formatRate(binding.ttsRate.value)
        binding.customPrompt.setText(prefs.customPrompt)
        binding.apiKeyLayout.helperText = if (provider.needsKey) null else getString(R.string.settings_key_optional)
    }

    private fun setupSliders() {
        binding.temperature.addOnChangeListener { _, value, _ ->
            binding.temperatureValue.text = formatOneDecimal(value)
        }
        binding.ttsRate.addOnChangeListener { _, value, _ ->
            binding.ttsRateValue.text = formatRate(value)
        }
    }

    private fun formatOneDecimal(value: Float): String =
        String.format(Locale.getDefault(), "%.1f", value)

    private fun formatRate(value: Float): String =
        String.format(Locale.getDefault(), "%.1fx", value)

    private fun setupButtons() {
        binding.saveBtn.setOnClickListener { save() }
        binding.testBtn.setOnClickListener { testConnection() }
        binding.logViewBtn.setOnClickListener { showLog() }
        binding.logExportBtn.setOnClickListener { exportLog() }
        binding.logShareBtn.setOnClickListener { shareLog() }
        binding.logClearBtn.setOnClickListener { confirmClearLog() }

        binding.voiceInstallBtn.setOnClickListener { openTtsInstaller() }
        binding.voiceSettingsBtn.setOnClickListener { openTtsSettings() }
        binding.voiceRefreshBtn.setOnClickListener {
            voiceTts.refreshVoices()
            renderVoiceList()
        }
    }

    // ---------------------------------------------------------------- 语音包

    private fun setupVoices() {
        voiceTts = TtsSpeaker(
            context = this,
            onSpeakingChanged = {},
            onLanguageMissing = { lang -> toast(getString(R.string.msg_tts_missing, lang.label)) },
            onReady = { renderVoiceList() },
        )
        voiceTts.init()
        renderVoiceList()
    }

    private fun renderVoiceList() {
        if (!::binding.isInitialized) return
        val container = binding.voiceList
        container.removeAllViews()
        if (!voiceTts.isReady) {
            // 引擎就绪与否都会回调到这里；不就绪说明本机没有可用的语音合成引擎
            binding.voiceSummary.setText(R.string.voice_no_tts_engine)
            return
        }
        val statuses = voiceTts.statuses()
        val installed = statuses.count { it.installed }
        binding.voiceSummary.text = getString(R.string.voice_summary, installed, statuses.size)

        statuses.forEach { status ->
            val row = ItemVoiceBinding.inflate(layoutInflater, container, false)
            row.voiceName.text = status.lang.label
            val voice = status.voice
            row.voiceState.text = when {
                voice == null -> getString(R.string.voice_missing)
                voice.needsNetwork -> getString(R.string.voice_online, voice.tag)
                else -> getString(R.string.voice_offline, voice.tag)
            }
            row.voiceTry.setOnClickListener {
                // 试听前刷新一次：刚装完语音包不用重进设置页
                voiceTts.refreshVoices()
                val started = voiceTts.speak(status.lang.sample, status.lang, prefs.ttsRate)
                if (!started) toast(getString(R.string.msg_tts_missing, status.lang.label))
            }
            container.addView(row.root)
        }
        DiagLog.log("UI", "语音包状态：$installed/${statuses.size} 已安装")
    }

    private fun openTtsInstaller() {
        val install = Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
        val opened = runCatching { startActivity(install); true }.getOrDefault(false)
        if (!opened) openTtsSettings()
    }

    private fun openTtsSettings() {
        // 没有公开常量，用系统设置的 action 字符串；不同 ROM 上再逐级回退
        val candidates = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(android.provider.Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            if (runCatching { startActivity(intent); true }.getOrDefault(false)) return
        }
        toast(getString(R.string.voice_no_engine))
    }

    // ---------------------------------------------------------------- 诊断日志

    private fun recentLogLines(count: Int = 200): String {
        val all = DiagLog.snapshot().lines()
        return if (all.size <= count) all.joinToString("\n") else all.takeLast(count).joinToString("\n")
    }

    private fun showLog() {
        val content = recentLogLines()
        if (content.isBlank()) {
            toast(getString(R.string.msg_log_empty))
            return
        }
        val view = android.widget.TextView(this)
        view.setText(content)
        view.setTextIsSelectable(true)
        view.textSize = 11f
        view.setPadding(48, 32, 48, 32)
        view.typeface = android.graphics.Typeface.MONOSPACE
        val scroll = android.widget.ScrollView(this).apply { addView(view) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.title_log_view)
            .setView(scroll)
            .setPositiveButton(R.string.confirm, null)
            .show()
    }

    private fun exportLog() {
        if (DiagLog.snapshot().isBlank()) {
            toast(getString(R.string.msg_log_empty))
            return
        }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
            .format(java.util.Date())
        logExportLauncher.launch("同声译日志-$stamp.txt")
    }

    private fun shareLog() {
        val text = DiagLog.snapshot()
        if (text.isBlank()) {
            toast(getString(R.string.msg_log_empty))
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.settings_log_title))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, getString(R.string.btn_log_share)))
    }

    private fun confirmClearLog() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.msg_log_clear_confirm)
            .setPositiveButton(R.string.confirm) { _, _ ->
                DiagLog.clear()
                toast(getString(R.string.msg_log_empty))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun currentConfig(): ApiConfig? {
        val baseUrl = binding.baseUrl.text?.toString()?.trim().orEmpty()
        val model = binding.model.text?.toString()?.trim().orEmpty()
        if (baseUrl.isEmpty() || model.isEmpty()) {
            toast(getString(R.string.msg_need_url_model))
            return null
        }
        return ApiConfig(
            baseUrl = baseUrl,
            apiKey = binding.apiKey.text?.toString()?.trim().orEmpty(),
            model = model,
            temperature = binding.temperature.value.toDouble(),
            streaming = binding.switchStreaming.isChecked,
        )
    }

    private fun save() {
        val baseUrl = binding.baseUrl.text?.toString()?.trim().orEmpty()
        val model = binding.model.text?.toString()?.trim().orEmpty()
        if (baseUrl.isEmpty() || model.isEmpty()) {
            toast(getString(R.string.msg_need_url_model))
            return
        }
        prefs.provider = provider
        prefs.baseUrl = baseUrl
        prefs.apiKey = binding.apiKey.text?.toString()?.trim().orEmpty()
        prefs.model = model
        prefs.temperature = binding.temperature.value
        prefs.streaming = binding.switchStreaming.isChecked
        prefs.ttsRate = binding.ttsRate.value
        prefs.customPrompt = binding.customPrompt.text?.toString()?.trim().orEmpty()
        toast(getString(R.string.msg_saved))
        finish()
    }

    private fun testConnection() {
        val config = currentConfig() ?: return
        binding.testBtn.isEnabled = false
        binding.testResult.visibility = View.VISIBLE
        binding.testResult.text = getString(R.string.test_running)
        lifecycleScope.launch {
            try {
                val client = LlmClient(config.copy(streaming = false, temperature = 0.0))
                val started = System.currentTimeMillis()
                val text = client.complete(
                    systemPrompt = "你是一名翻译，只输出译文，不要任何解释。",
                    userText = "Good morning. 请翻译成中文。",
                )
                val cost = System.currentTimeMillis() - started
                binding.testResult.text = getString(R.string.test_ok, cost, text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                binding.testResult.text = getString(R.string.test_failed, e.message ?: "")
            } finally {
                binding.testBtn.isEnabled = true
            }
        }
    }

    private fun toast(message: String) {
        if (message.isBlank()) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
