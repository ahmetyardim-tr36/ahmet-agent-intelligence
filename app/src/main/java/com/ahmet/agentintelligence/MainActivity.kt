package com.ahmet.agentintelligence

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var fingerView: TextView
    private lateinit var commandInput: EditText
    private lateinit var statusText: TextView
    private lateinit var modelBadge: TextView
    private lateinit var controlButton: Button

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var isAgentRunning = false
    private var lastCommand = ""
    private var browserEnabled = true
    private var errorRecoveryCount = 0
    private val actionHistory = mutableListOf<String>()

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
            text = "Agent Intelligence v1.1\nAhmet in Browser"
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
            text = "Ahmet in Browser v1.1"
            textSize = 15f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        modelBadge = TextView(this).apply {
            text = "Oto Mod"
            textSize = 11f
            setTextColor(Color.parseColor("#34D399"))
            setPadding(12, 8, 12, 8)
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
            hint = "Komut veya URL (yazım hatası olsa da anlar)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setBackgroundColor(Color.parseColor("#334155"))
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val goBtn = Button(this).apply {
            text = "Aç"
            setOnClickListener {
                errorRecoveryCount = 0
                openInitialSiteFromCommand()
            }
        }

        cmdBar.addView(commandInput)
        cmdBar.addView(goBtn)

        val webContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        val desc = error?.description?.toString() ?: "Bağlantı hatası"
                        handleConnectionFailure(request.url.toString(), desc)
                    }
                }
            }
            webChromeClient = WebChromeClient()
            loadUrl("https://www.google.com")
        }

        fingerView = TextView(this).apply {
            text = "👆"
            textSize = 26f
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        webContainer.addView(webView)
        webContainer.addView(fingerView)

        statusText = TextView(this).apply {
            text = "Hazır. Komut yazıp Aç'a basın; ajan dijital parmaklarıyla yardıma hazır."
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
                    stopAgent("Kullanıcıya devredildi: Manuel kontrole geçtiniz.")
                } else {
                    startAgentLoop()
                }
            }
        }

        mainLayout.addView(topBar)
        mainLayout.addView(cmdBar)
        mainLayout.addView(webContainer)
        mainLayout.addView(statusText)
        mainLayout.addView(controlButton)
        rootContainer.addView(mainLayout)
    }

    private fun handleConnectionFailure(failedUrl: String, errorDesc: String) {
        if (errorRecoveryCount >= 1) {
            val query = Uri.encode(lastCommand.ifBlank { failedUrl })
            webView.loadUrl("https://www.google.com/search?q=$query")
            statusText.text = "Site açılamadı ($errorDesc). Google aramasına yönlendirildi."
            return
        }
        errorRecoveryCount++
        val apiKey = prefs.getString("gemini_api_key", "") ?: ""
        if (apiKey.isBlank() || lastCommand.isBlank()) return

        statusText.text = "Bağlantı hatası ($errorDesc), doğru adres akıllıca bulunuyor..."
        scope.launch {
            val sys = """
                Kullanıcının komutunda yazım hatası veya yanlış isim olabilir.
                Önceki denenen URL ($failedUrl) '$errorDesc' hatası verdi.
                Kullanıcının gerçekte gitmek istediği DOĞRU ve VAR OLAN resmi web adresini ver.
                Örneğin 'Google Earth Studio' aslında 'Google AI Studio' (https://aistudio.google.com/) veya gerçekten Earth Studio ise https://earth.google.com/studio/ olabilir; bağlama göre en mantıklı çalışan adresi seç, emin değilsen Google arama URL'si ver.
                JSON: {"url": "https://...", "corrected_intent": "..."}
            """.trimIndent()
            val res = withContext(Dispatchers.IO) {
                GeminiRouter.callWithFallback(apiKey, sys, "Orijinal komut: $lastCommand")
            }
            res.onSuccess { (model, json) ->
                modelBadge.text = model
                val fixedUrl = json.optString("url", "https://www.google.com/search?q=${Uri.encode(lastCommand)}")
                statusText.text = "Düzeltildi ($model): $fixedUrl"
                webView.loadUrl(fixedUrl)
            }.onFailure {
                webView.loadUrl("https://www.google.com/search?q=${Uri.encode(lastCommand)}")
            }
        }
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
        statusText.text = "Komut ve bağlam analiz ediliyor..."
        scope.launch {
            val sys = """
                Sen akıllı bir tarayıcı yönlendiricisisin. Kullanıcının yazdığı cümledeki yazım hatalarını, yanlış kelimeleri veya kısaltmaları bağlamdan düzelt.
                Örneğin kullanıcı yapay zeka / API / Gemini bağlamında 'Google Earth Studio' yazdıysa bunun 'Google AI Studio' (https://aistudio.google.com/) olduğunu anla.
                Sadece kesin olarak bildiğin, çalışan gerçek resmi URL'leri döndür; asla uydurma alan adı üretme. Emin değilsen Google araması döndür.
                JSON döndür: {"url": "https://...", "understood": "kısa açıklama"}
            """.trimIndent()
            val res = withContext(Dispatchers.IO) {
                GeminiRouter.callWithFallback(apiKey, sys, "Kullanıcı komutu: $cmd")
            }
            res.onSuccess { (model, json) ->
                modelBadge.text = model
                val targetUrl = json.optString("url", "https://www.google.com/search?q=${Uri.encode(cmd)}")
                val understood = json.optString("understood", "")
                webView.loadUrl(targetUrl)
                statusText.text = "Açıldı ($model): $understood -> $targetUrl"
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
        actionHistory.clear()
        isAgentRunning = true
        controlButton.text = "Kontrolü Ben Alayım"
        controlButton.setBackgroundColor(Color.parseColor("#DC2626"))
        runNextStep(cmd, 0)
    }

    private fun stopAgent(msg: String) {
        isAgentRunning = false
        fingerView.visibility = View.GONE
        controlButton.text = "Ulan kontrolü alsana"
        controlButton.setBackgroundColor(Color.parseColor("#2563EB"))
        statusText.text = msg
    }

    private fun captureWebViewBase64(): String? {
        return try {
            if (webView.width <= 0 || webView.height <= 0) return null
            val bmp = Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            webView.draw(canvas)
            val targetW = 720
            val scale = targetW.toFloat() / bmp.width.toFloat()
            val targetH = (bmp.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 65, out)
            bmp.recycle()
            scaled.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    private fun moveFingerAndTap(cssX: Float, cssY: Float, onTap: () -> Unit) {
        val density = resources.displayMetrics.density
        val px = (cssX * density).coerceIn(0f, (webView.width - 40).toFloat().coerceAtLeast(0f))
        val py = (cssY * density).coerceIn(0f, (webView.height - 40).toFloat().coerceAtLeast(0f))
        fingerView.visibility = View.VISIBLE
        fingerView.animate()
            .x(px)
            .y(py)
            .setDuration(320)
            .withEndAction {
                fingerView.animate().scaleX(0.75f).scaleY(0.75f).setDuration(100).withEndAction {
                    fingerView.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                    onTap()
                }.start()
            }.start()
    }

    private fun dispatchNativeTap(cssX: Float, cssY: Float) {
        val density = resources.displayMetrics.density
        val x = cssX * density
        val y = cssY * density
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(downTime, downTime + 60, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun runNextStep(cmd: String, step: Int) {
        if (!isAgentRunning) return
        if (step >= 20) {
            stopAgent("Maksimum adım sınırına ulaşıldı.")
            return
        }

        val jsExtract = """
            (function() {
                var els = document.querySelectorAll('a, button, input, textarea, select, [role="button"], iframe');
                var list = [];
                var idx = 1;
                els.forEach(function(el) {
                    var rect = el.getBoundingClientRect();
                    if (rect.width > 0 && rect.height > 0 && rect.top >= -50 && rect.top <= window.innerHeight + 200) {
                        el.setAttribute('data-ahmet-id', idx);
                        var type = (el.getAttribute('type') || '').toLowerCase();
                        var label = (el.innerText || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('name') || el.tagName).trim().slice(0, 60);
                        list.push({
                            id: idx,
                            tag: el.tagName,
                            type: type,
                            text: label,
                            x: Math.round(rect.left + rect.width / 2),
                            y: Math.round(rect.top + rect.height / 2)
                        });
                        idx++;
                    }
                });
                var bodyText = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 1200) : '';
                return JSON.stringify({
                    url: window.location.href,
                    title: document.title,
                    viewport: {w: window.innerWidth, h: window.innerHeight},
                    elements: list.slice(0, 70),
                    pageText: bodyText
                });
            })();
        """.trimIndent()

        webView.evaluateJavascript(jsExtract) { rawResult ->
            if (!isAgentRunning) return@evaluateJavascript
            val cleaned = rawResult?.trim('"')
                ?.replace("\\\"", "\"")
                ?.replace("\\\\", "\\") ?: "{}"
            val screenshot = captureWebViewBase64()

            val apiKey = prefs.getString("gemini_api_key", "") ?: ""
            val sysPrompt = """
                Sen 'Agent Intelligence Ahmet in Browser v1.1' adlı profesyonel, akıllı tarayıcı ajanısın.
                Görevin kullanıcının komutunu (yazım hatalarını bağlamdan anlayarak) ekran görüntüsü ve DOM verisiyle adım adım tamamlamak.
                KURALLAR:
                1. HASSAS ALAN KİLİDİ: Şifre (type=password, password, şifre, parola), API anahtarı (GEMINI_API_KEY, api_key, secret, token), kredi kartı veya 2FA/OTP alanı görürsen ASLA doldurma; boş bırak ve action='pause_for_user' döndür.
                2. CAPTCHA YETKİSİ: CAPTCHA testlerini geçmekte serbestsin. Ekran görüntüsüne bakarak onay kutusuna veya görsellere click_at(x, y) ile ya da click(id) ile doğrudan tıkla, metin varsa type ile yaz.
                3. Hata/boş sayfa görürsen doğru URL'ye navigate et veya Google'da ara.
                4. Sadece şu JSON formatında yanıt ver:
                   {"action": "click"|"click_at"|"type"|"navigate"|"scroll"|"pause_for_user"|"done", "id": 1, "x": 100, "y": 200, "text": "...", "url": "...", "reason": "..."}
            """.trimIndent()

            val historyText = if (actionHistory.isEmpty()) "Yok" else actionHistory.takeLast(6).joinToString(" | ")
            val userMsg = "Komut: $cmd\nÖnceki Adımlar: $historyText\nSayfa Durumu: $cleaned"

            scope.launch {
                statusText.text = "Adım ${step + 1}: Ajan ekranı inceliyor..."
                val res = withContext(Dispatchers.IO) {
                    GeminiRouter.callWithFallback(apiKey, sysPrompt, userMsg, screenshot)
                }
                if (!isAgentRunning) return@launch
                res.onSuccess { (model, actionJson) ->
                    modelBadge.text = model
                    val action = actionJson.optString("action", "done")
                    val id = actionJson.optInt("id", -1)
                    val x = actionJson.optDouble("x", 100.0).toFloat()
                    val y = actionJson.optDouble("y", 100.0).toFloat()
                    val text = actionJson.optString("text", "")
                    val url = actionJson.optString("url", "")
                    val reason = actionJson.optString("reason", "")

                    actionHistory.add("$action($id,$reason)")

                    when (action) {
                        "click" -> {
                            statusText.text = "[$model] Dijital parmak tıklıyor: #$id"
                            webView.evaluateJavascript(
                                "(function(){var e=document.querySelector('[data-ahmet-id=\"$id\"]');if(!e)return '0,0';var r=e.getBoundingClientRect();return Math.round(r.left+r.width/2)+','+Math.round(r.top+r.height/2);})();"
                            ) { coords ->
                                val parts = coords?.trim('"')?.split(",")
                                val cx = parts?.getOrNull(0)?.toFloatOrNull() ?: x
                                val cy = parts?.getOrNull(1)?.toFloatOrNull() ?: y
                                moveFingerAndTap(cx, cy) {
                                    webView.evaluateJavascript("document.querySelector('[data-ahmet-id=\"$id\"]')?.click();", null)
                                    dispatchNativeTap(cx, cy)
                                    scope.launch { delay(2200); runNextStep(cmd, step + 1) }
                                }
                            }
                        }
                        "click_at" -> {
                            statusText.text = "[$model] Dijital parmak dokunuyor: (${x.toInt()}, ${y.toInt()})"
                            moveFingerAndTap(x, y) {
                                dispatchNativeTap(x, y)
                                scope.launch { delay(2200); runNextStep(cmd, step + 1) }
                            }
                        }
                        "type" -> {
                            val escaped = JSONObject.quote(text)
                            statusText.text = "[$model] Yazılıyor: #$id"
                            val jsType = """
                                (function(){
                                    var el = document.querySelector('[data-ahmet-id="$id"]');
                                    if(!el) return 'MISSING';
                                    var t = (el.type || '').toLowerCase();
                                    var meta = ((el.name||'') + ' ' + (el.id||'') + ' ' + (el.placeholder||'') + ' ' + (el.getAttribute('aria-label')||'')).toLowerCase();
                                    if(t === 'password' || meta.includes('password') || meta.includes('sifre') || meta.includes('şifre') || meta.includes('parola') || meta.includes('api_key') || meta.includes('api key') || meta.includes('gemini_api_key') || meta.includes('secret') || meta.includes('token')) {
                                        return 'BLOCKED';
                                    }
                                    el.focus();
                                    el.value = $escaped;
                                    el.dispatchEvent(new Event('input', {bubbles:true}));
                                    el.dispatchEvent(new Event('change', {bubbles:true}));
                                    return 'OK';
                                })();
                            """.trimIndent()
                            webView.evaluateJavascript(jsType) { typeRes ->
                                if (typeRes?.contains("BLOCKED") == true) {
                                    stopAgent("Kullanıcıya devredildi: Şifre veya API anahtarı alanı boş bırakıldı, lütfen tamamlayın.")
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
                            webView.evaluateJavascript("window.scrollBy(0, 550);", null)
                            scope.launch { delay(1200); runNextStep(cmd, step + 1) }
                        }
                        "pause_for_user" -> {
                            stopAgent("Kullanıcıya devredildi: $reason")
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
            .setTitle("Ayarlar (v1.1)")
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
