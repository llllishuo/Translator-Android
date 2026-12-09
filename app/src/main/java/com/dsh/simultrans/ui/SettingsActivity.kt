package com.dsh.simultrans.ui

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.dsh.simultrans.R
import com.dsh.simultrans.data.AppPrefs
import com.dsh.simultrans.data.Provider
import com.dsh.simultrans.databinding.ActivitySettingsBinding
import com.dsh.simultrans.net.ApiConfig
import com.dsh.simultrans.net.LlmClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs
    private var provider: Provider = Provider.DEEPSEEK

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        prefs = AppPrefs(this)
        setupToolbar()
        setupProviderPicker()
        loadValues()
        setupSliders()
        setupButtons()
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
