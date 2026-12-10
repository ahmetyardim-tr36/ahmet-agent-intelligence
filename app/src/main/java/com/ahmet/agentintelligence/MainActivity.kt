package com.ahmet.agentintelligence

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var commandInput: EditText
    private lateinit var statusText: TextView
    private lateinit var modelBadge: TextView
    private lateinit var controlButton: Button

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var isAgentRunning = false
    private var lastCommand = ""
    private var browserEnabled = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = createSecurePrefs()
        browserEnabled = prefs.getBoolean("browser_enabled", true)

        rootContainer = FrameLayout(this)
        setContentView(rootContainer)

        val savedKey = prefs.getString("gemini_api_key", "") ?: ""
        if (savedKey.isBlank()) {
            showApiKeyScreen()
        } else {
            showBrowserScreen()
        }
    }

    private fun createSecurePrefs(): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(this)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                this,
                "ahmet_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            getSharedPreferences("ahmet_prefs_fallback", MODE_PRIVATE)
        }
    }

    private fun showApiKeyScreen() {
        rootContainer.removeAllViews()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 64, 64, 64)
            setBackgroundColor(Color.parseColor("#111827"))
        }

        val title = TextView(this).apply {
            text = "Agent Intelligence\nAhmet in Browser"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Gemini API anahtarınız yalnızca bu cihazda şifreli olarak saklanır."
            textSize = 14f
            setTextColor(Color.parseColor("#9CA3AF"))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        }

        val keyInput = EditText(this).apply {
            hint = "AIza... Gemini API Anahtarı"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
            setBackgroundColor(Color.parseColor("#1F2937"))
            setPadding(32, 32, 32, 32)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            visibility = View.GONE
        }

        val addKeyBtn = Button(this).apply {
            text = "API Anahtarınızı Ekleyin"
            setBackgroundColor(Color.parseColor("#2563EB"))
            setTextColor(Color.WHITE)
        }

        val saveBtn = Button(this).apply {
            text = "Kaydet ve Devam Et"
            setBackgroundColor(Color.parseColor("#10B981"))
            setTextColor(Color.WHITE)
            visibility = View.GONE
        }

        addKeyBtn.setOnClickListener {
            keyInput.visibility = View.VISIBLE
            saveBtn.visibility = View.VISIBLE
            addKeyBtn.visibility = View.GONE
            keyInput.requestFocus()
        }

        saveBtn.setOnClickListener {
            val key = keyInput.text.toString().trim()
            if (key.isBlank()) {
                Toast.makeText(this, "Lütfen geçerli bir API anahtarı girin", Toast.LENGTH_SHORT).show()
            } else {
                prefs.edit().putString("gemini_api_key", key).apply()
                showBrowserScreen()
            }
        }

        layout.addView(title)
        layout.addView(subtitle)
        layout.addView(addKeyBtn)
        layout.addView(keyInput)
        layout.addView(saveBtn)
        rootContainer.addView(layout)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showBrowserScreen() {
        rootContainer.removeAllViews()
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(24, 24, 24, 16)
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1E293B"))
        }

        val titleView = TextView(this).apply {
            text = "Ahmet in Browser"
            textSize = 16f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        modelBadge = TextView(this).apply {
            text = "Oto Mod"
            textSize = 12f
            setTextColor(Color.parseColor("#34D399"))
            setPadding(16, 8, 16, 8)
        }

        val settingsBtn = Button(this).apply {
            text = "Ayarlar"
            textSize = 12f
            setOnClickListener { showSettingsDialog() }
        }

        topBar.addView(titleView)
        topBar.addView(modelBadge)
        topBar.addView(settingsBtn)

        val cmdBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.parseColor("#1E293B"))
        }

        commandInput = EditText(this).apply {
            hint = "Komut veya URL (örn: Google AI Studio'ya gir)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setBackgroundColor(Color.parseColor("#334155"))
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val goBtn = Button(this).apply {
            text = "Aç"
            setOnClickListener { openInitialSiteFromCommand() }
        }

        cmdBar.addView(commandInput)
        cmdBar.addView(goBtn)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            loadUrl("https://www.google.com")
        }

        statusText = TextView(this).apply {
            text = "Hazır. Bir komut yazıp Aç'a basın, ardından ajanı çalıştırın."
            textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(24, 14, 24, 14)
        }

        controlButton = Button(this).apply {
            text = "Ulan kontrolü alsana"
            setBackgroundColor(Color.parseColor("#2563EB"))
            setTextColor(Color.WHITE)
            setPadding(24, 28, 24, 28)
            setOnClickListener {
                if (isAgentRunning) {
                    stopAgent("Kontrol kullanıcıya devredildi.")
                } else {
                    startAgentLoop()
                }
            }
        }

        mainLayout.addView(topBar)
        mainLayout.addView(cmdBar)
        mainLayout.addView(webView)
        mainLayout.addView(statusText)
        mainLayout.addView(controlButton)
        rootContainer.addView(mainLayout)
    }

    private fun openInitialSiteFromCommand() {
        if (!browserEnabled) {
            statusText.text = "Tarayıcıda gezinme ayarlardan kapalı."
            return
        }
        val cmd = commandInput.text.toString().trim()
        if (cmd.isBlank()) return
        lastCommand = cmd

        if (cmd.startsWith("http://") || cmd.startsWith("https://")) {
            webView.loadUrl(cmd)
            statusText.text = "Site açılıyor: $cmd"
            return
        }

        val apiKey = prefs.getString("gemini_api_key", "") ?: ""
        statusText.text = "Hedef site belirleniyor..."
        scope.launch {
            val sys = "Kullanıcının komutuna göre doğrudan açılacak ilk web sitesi URL'sini JSON olarak döndür: {\"url\": \"https://...\"}"
            val res = withContext(Dispatchers.IO) {
                GeminiRouter.callWithFallback(apiKey, sys, "Komut: $cmd")
            }
            res.onSuccess { (model, json) ->
                modelBadge.text = model
                val targetUrl = json.optString("url", "https://www.google.com")
                webView.loadUrl(targetUrl)
                statusText.text = "Pencerenizde açıldı ($model): $targetUrl"
            }.onFailure { err ->
                statusText.text = "Hata: ${err.message}"
            }
        }
    }

    private fun startAgentLoop() {
        if (!browserEnabled) {
            statusText.text = "Tarayıcıda gezinme ayarlardan kapalı."
            return
        }
        val cmd = commandInput.text.toString().trim().ifBlank { lastCommand }
        if (cmd.isBlank()) {
            statusText.text = "Önce yukarıya bir komut yazın."
            return
        }
        lastCommand = cmd
        isAgentRunning = true
        controlButton.text = "Kontrolü Ben Alayım"
        controlButton.setBackgroundColor(Color.parseColor("#DC2626"))
        runNextStep(cmd, 0)
    }

    private fun stopAgent(msg: String) {
        isAgentRunning = false
        controlButton.text = "Ulan kontrolü alsana"
        controlButton.setBackgroundColor(Color.parseColor("#2563EB"))
        statusText.text = msg
    }

    private fun runNextStep(cmd: String, step: Int) {
        if (!isAgentRunning) return
        if (step >= 15) {
            stopAgent("Maksimum adım sınırına ulaşıldı.")
            return
        }

        val jsExtract = """
            (function() {
                var els = document.querySelectorAll('a, button, input, textarea, select, [role="button"]');
                var list = [];
                var idx = 1;
                els.forEach(function(el) {
                    var rect = el.getBoundingClientRect();
                    if (rect.width > 0 && rect.height > 0) {
                        el.setAttribute('data-ahmet-id', idx);
                        var type = (el.getAttribute('type') || '').toLowerCase();
                        var label = (el.innerText || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.tagName).trim().slice(0, 60);
                        list.push({id: idx, tag: el.tagName, type: type, text: label});
                        idx++;
                    }
                });
                return JSON.stringify({url: window.location.href, title: document.title, elements: list.slice(0, 60)});
            })();
        """.trimIndent()

        webView.evaluateJavascript(jsExtract) { rawResult ->
            if (!isAgentRunning) return@evaluateJavascript
            val cleaned = rawResult?.trim('"')
                ?.replace("\\\"", "\"")
                ?.replace("\\\\", "\\") ?: "{}"

            val apiKey = prefs.getString("gemini_api_key", "") ?: ""
            val sysPrompt = """
                Sen 'Agent Intelligence Ahmet in Browser' adlı tarayıcı ajanısın.
                Görevin kullanıcının komutunu adım adım tamamlamak.
                KURALLAR:
                1. Şifre (type=password), kredi kartı veya SMS/2FA doğrulama alanı görürsen ASLA yazma; action='pause_for_user' döndür.
                2. CAPTCHA testlerini geçebilirsin (ilgili onay kutusuna veya butona tıkla).
                3. Yalnızca şu JSON formatını döndür:
                   {"action": "click"|"type"|"navigate"|"scroll"|"pause_for_user"|"done", "id": 1, "text": "...", "url": "...", "reason": "..."}
            """.trimIndent()

            scope.launch {
                statusText.text = "Adım ${step + 1}: Gemini düşünüyor..."
                val res = withContext(Dispatchers.IO) {
                    GeminiRouter.callWithFallback(apiKey, sysPrompt, "Komut: $cmd\nSayfa Durumu: $cleaned")
                }
                if (!isAgentRunning) return@launch
                res.onSuccess { (model, actionJson) ->
                    modelBadge.text = model
                    val action = actionJson.optString("action", "done")
                    val id = actionJson.optInt("id", -1)
                    val text = actionJson.optString("text", "")
                    val url = actionJson.optString("url", "")
                    val reason = actionJson.optString("reason", "")

                    when (action) {
                        "click" -> {
                            statusText.text = "[$model] Tıklanıyor: #$id"
                            webView.evaluateJavascript("document.querySelector('[data-ahmet-id=\"$id\"]')?.click();", null)
                            scope.launch { delay(2200); runNextStep(cmd, step + 1) }
                        }
                        "type" -> {
                            val escaped = JSONObject.quote(text)
                            statusText.text = "[$model] Yazılıyor: #$id"
                            val jsType = """
                                (function(){
                                    var el = document.querySelector('[data-ahmet-id="$id"]');
                                    if(!el || (el.type && el.type.toLowerCase()==='password')) return 'BLOCKED';
                                    el.focus();
                                    el.value = $escaped;
                                    el.dispatchEvent(new Event('input', {bubbles:true}));
                                    el.dispatchEvent(new Event('change', {bubbles:true}));
                                    return 'OK';
                                })();
                            """.trimIndent()
                            webView.evaluateJavascript(jsType) { typeRes ->
                                if (typeRes?.contains("BLOCKED") == true) {
                                    stopAgent("Hassas şifre alanı algılandı! Lütfen kendiniz girin.")
                                } else {
                                    scope.launch { delay(1800); runNextStep(cmd, step + 1) }
                                }
                            }
                        }
                        "navigate" -> {
                            statusText.text = "[$model] Gidiliyor: $url"
                            webView.loadUrl(url)
                            scope.launch { delay(2500); runNextStep(cmd, step + 1) }
                        }
                        "scroll" -> {
                            webView.evaluateJavascript("window.scrollBy(0, 500);", null)
                            scope.launch { delay(1200); runNextStep(cmd, step + 1) }
                        }
                        "pause_for_user" -> {
                            stopAgent("Sizin müdahaleniz gerekiyor: $reason")
                        }
                        else -> {
                            stopAgent("Tamamlandı: $reason")
                        }
                    }
                }.onFailure { err ->
                    stopAgent("Durduruldu: ${err.message}")
                }
            }
        }
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val switchView = Switch(this).apply {
            text = "Tarayıcıda gezmeyi etkinleştir"
            isChecked = browserEnabled
        }
        layout.addView(switchView)

        AlertDialog.Builder(this)
            .setTitle("Ayarlar")
            .setView(layout)
            .setPositiveButton("Kaydet") { _, _ ->
                browserEnabled = switchView.isChecked
                prefs.edit().putBoolean("browser_enabled", browserEnabled).apply()
            }
            .setNeutralButton("API Anahtarını Değiştir") { _, _ ->
                prefs.edit().remove("gemini_api_key").apply()
                showApiKeyScreen()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
