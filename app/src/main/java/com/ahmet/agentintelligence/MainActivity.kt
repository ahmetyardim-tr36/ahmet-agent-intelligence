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
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var rootContainer: FrameLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var chatScrollView: ScrollView
    private lateinit var chatListLayout: LinearLayout
    private lateinit var webView: WebView
    private lateinit var fingerView: TextView
    private lateinit var commandInput: EditText
    private lateinit var statusText: TextView
    private lateinit var modelBadge: TextView
    private lateinit var controlButton: Button
    private lateinit var tabChatBtn: Button
    private lateinit var tabBrowserBtn: Button

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var isAgentRunning = false
    private var lastCommand = ""
    private var browserEnabled = true
    private var errorRecoveryCount = 0
    private val actionHistory = mutableListOf<String>()
    private val chatHistory = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = createSecurePrefs()
        browserEnabled = prefs.getBoolean("browser_enabled", true)
        val legacy = prefs.getString("gemini_api_key", "") ?: ""
        if (legacy.isNotBlank() && getApiKeys().isEmpty()) saveApiKeys(listOf(legacy))
        rootContainer = FrameLayout(this)
        setContentView(rootContainer)
        if (getApiKeys().isEmpty()) showApiKeySetupScreen() else showMainScreen()
    }

    private fun createSecurePrefs(): SharedPreferences = try {
        val mk = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(this, "ahmet_secure_prefs", mk,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    } catch (e: Exception) { getSharedPreferences("ahmet_prefs_fallback", MODE_PRIVATE) }

    private fun getApiKeys(): List<String> = try {
        val arr = JSONArray(prefs.getString("gemini_api_keys_json", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
    } catch (e: Exception) { emptyList() }

    private fun saveApiKeys(keys: List<String>) {
        val arr = JSONArray()
        keys.map { it.trim() }.filter { it.isNotBlank() }.distinct().forEach { arr.put(it) }
        prefs.edit().putString("gemini_api_keys_json", arr.toString()).apply()
    }

    private fun showApiKeySetupScreen() {
        rootContainer.removeAllViews()
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#111827")) }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(56, 80, 56, 80)
        }
        val title = TextView(this).apply {
            text = "Agent Intelligence v1.2\nAhmet in Browser"; textSize = 23f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Ana Gemini API anahtarınızı (zorunlu) ve dilediğiniz kadar yedek anahtar ekleyin. Sadece cihazda saklanır."
            textSize = 13f; setTextColor(Color.parseColor("#9CA3AF")); gravity = Gravity.CENTER; setPadding(0, 20, 0, 36)
        }
        val keysBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val inputs = mutableListOf<EditText>()
        fun addField(h: String) {
            val et = EditText(this).apply {
                hint = h; setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#6B7280"))
                setBackgroundColor(Color.parseColor("#1F2937")); setPadding(28, 28, 28, 28)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 18 }
            }
            inputs.add(et); keysBox.addView(et)
        }
        addField("1. Ana Gemini API Anahtarı (Zorunlu)")
        addField("2. Yedek Gemini API Anahtarı (İsteğe Bağlı)")
        val addBtn = Button(this).apply {
            text = "+ Başka Yedek Anahtar Ekle"; setBackgroundColor(Color.parseColor("#374151")); setTextColor(Color.WHITE)
            setOnClickListener { addField("${inputs.size + 1}. Yedek Gemini API Anahtarı") }
        }
        val saveBtn = Button(this).apply {
            text = "Kaydet ve Devam Et"; setBackgroundColor(Color.parseColor("#10B981")); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 20 }
            setOnClickListener {
                val collected = inputs.map { it.text.toString().trim() }.filter { it.isNotBlank() }
                if (collected.isEmpty()) Toast.makeText(this@MainActivity, "En az 1 anahtar girin", Toast.LENGTH_SHORT).show()
                else { saveApiKeys(collected); showMainScreen() }
            }
        }
        layout.addView(title); layout.addView(subtitle); layout.addView(keysBox); layout.addView(addBtn); layout.addView(saveBtn)
        scroll.addView(layout); rootContainer.addView(scroll)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showMainScreen() {
        rootContainer.removeAllViews()
        val mainLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#0F172A")) }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(24, 20, 24, 12); gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        val titleView = TextView(this).apply {
            text = "Ahmet v1.2"; textSize = 16f; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        modelBadge = TextView(this).apply {
            text = "${getApiKeys().size} Anahtar · Oto"; textSize = 11f; setTextColor(Color.parseColor("#34D399")); setPadding(12, 8, 12, 8)
        }
        val settingsBtn = Button(this).apply { text = "Ayarlar"; textSize = 12f; setOnClickListener { showSettingsDialog() } }
        topBar.addView(titleView); topBar.addView(modelBadge); topBar.addView(settingsBtn)

        val tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.parseColor("#1E293B")); setPadding(16, 0, 16, 10) }
        tabChatBtn = Button(this).apply { text = "💬 Sohbet"; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f); setOnClickListener { switchTab(true) } }
        tabBrowserBtn = Button(this).apply { text = "🌐 Tarayıcı"; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f); setOnClickListener { switchTab(false) } }
        tabBar.addView(tabChatBtn); tabBar.addView(tabBrowserBtn)

        val cmdBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16, 10, 16, 10); setBackgroundColor(Color.parseColor("#1E293B")) }
        commandInput = EditText(this).apply {
            hint = "Sohbet et veya site/komut yaz..."; setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#94A3B8"))
            setBackgroundColor(Color.parseColor("#334155")); setPadding(24, 18, 24, 18)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val goBtn = Button(this).apply { text = "Gönder"; setOnClickListener { errorRecoveryCount = 0; handleUserInput() } }
        cmdBar.addView(commandInput); cmdBar.addView(goBtn)

        val contentArea = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f) }
        chatScrollView = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.parseColor("#0F172A"))
        }
        chatListLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        chatScrollView.addView(chatListLayout)

        webContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT); visibility = View.GONE
        }
        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(v: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                    if (req?.isForMainFrame == true) handleConnectionFailure(req.url.toString(), err?.description?.toString() ?: "Hata")
                }
            }
            webChromeClient = WebChromeClient()
            loadUrl("https://www.google.com")
        }
        fingerView = TextView(this).apply { text = "👆"; textSize = 26f; visibility = View.GONE }
        webContainer.addView(webView); webContainer.addView(fingerView)
        contentArea.addView(chatScrollView); contentArea.addView(webContainer)

        statusText = TextView(this).apply {
            text = "Hazır. Sohbet edebilir veya tarayıcıda site açtırabilirsiniz."; textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0")); setBackgroundColor(Color.parseColor("#1E293B")); setPadding(24, 12, 24, 12)
        }
        controlButton = Button(this).apply {
            text = "Ulan kontrolü alsana"; setBackgroundColor(Color.parseColor("#2563EB")); setTextColor(Color.WHITE); setPadding(24, 24, 24, 24)
            setOnClickListener { if (isAgentRunning) stopAgent("Kullanıcıya devredildi.") else { switchTab(false); startAgentLoop() } }
        }
        mainLayout.addView(topBar); mainLayout.addView(tabBar); mainLayout.addView(cmdBar)
        mainLayout.addView(contentArea); mainLayout.addView(statusText); mainLayout.addView(controlButton)
        rootContainer.addView(mainLayout)
        switchTab(true)
        appendChatBubble("Ahmet Asistan", "Merhaba! Benimle sohbet edebilir, fikir isteyebilir veya bir site açmamı söyleyebilirsin.", false)
    }

    private fun switchTab(showChat: Boolean) {
        chatScrollView.visibility = if (showChat) View.VISIBLE else View.GONE
        webContainer.visibility = if (showChat) View.GONE else View.VISIBLE
        tabChatBtn.setBackgroundColor(Color.parseColor(if (showChat) "#2563EB" else "#334155"))
        tabBrowserBtn.setBackgroundColor(Color.parseColor(if (!showChat) "#2563EB" else "#334155"))
        tabChatBtn.setTextColor(Color.WHITE); tabBrowserBtn.setTextColor(Color.WHITE)
    }

    private fun appendChatBubble(sender: String, msg: String, isUser: Boolean) {
        val bubble = TextView(this).apply {
            text = "$sender:\n$msg"; textSize = 14f; setTextColor(Color.WHITE); setPadding(28, 20, 28, 20)
            setBackgroundColor(Color.parseColor(if (isUser) "#2563EB" else "#1E293B"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 }
        }
        chatListLayout.addView(bubble)
        chatScrollView.post { chatScrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun handleUserInput() {
        val input = commandInput.text.toString().trim()
        if (input.isBlank()) return
        commandInput.setText(""); lastCommand = input
        appendChatBubble("Sen", input, true); chatHistory.add("Sen: $input")
        if (input.startsWith("http://") || input.startsWith("https://")) {
            if (!browserEnabled) { appendChatBubble("Ahmet", "Tarayıcı ayarlardan kapalı.", false); return }
            switchTab(false); webView.loadUrl(input); statusText.text = "Açılıyor: $input"; return
        }
        val keys = getApiKeys()
        statusText.text = "Gemini düşünüyor (${keys.size} anahtar)..."
        scope.launch {
            val sys = """
                Sen 'Ahmet Agent Intelligence' adlı zeki, samimi bir sohbet asistanı ve tarayıcı ajanısın.
                - Sohbet, soru, fikir ('nasılsın', 'uygulama fikri ver' vb.) -> mode='chat', doğal Türkçe yanıt yaz.
                - Site açma / web işlemi ('Google AI Studioya gir', yazım hatası olsa da bağlamdan düzelt) -> mode='browser', gerçek URL ver ve kısa yanıt yaz.
                JSON: {"mode": "chat"|"browser", "reply": "...", "url": "https://..."}
            """.trimIndent()
            val res = withContext(Dispatchers.IO) {
                GeminiRouter.callWithFallback(keys, sys, "Geçmiş:\n${chatHistory.takeLast(8).joinToString("\n")}\nMesaj: $input")
            }
            res.onSuccess { r ->
                modelBadge.text = "Key#${r.keyIndex} · ${r.model}"
                val mode = r.json.optString("mode", "chat")
                val reply = r.json.optString("reply", "Hazırım.")
                val url = r.json.optString("url", "")
                chatHistory.add("Ahmet: $reply")
                appendChatBubble("Ahmet (${r.model})", reply, false)
                if (mode == "browser" && url.isNotBlank() && browserEnabled) {
                    switchTab(false); webView.loadUrl(url); statusText.text = "Açıldı: $url"
                } else {
                    switchTab(true); statusText.text = "Yanıtlandı (Key#${r.keyIndex} · ${r.model})"
                }
            }.onFailure { err ->
                appendChatBubble("Hata", err.message ?: "Bilinmeyen hata", false)
                statusText.text = "Tüm anahtar ve modeller başarısız."
            }
        }
    }

    private fun handleConnectionFailure(failedUrl: String, errorDesc: String) {
        if (errorRecoveryCount >= 1) {
            webView.loadUrl("https://www.google.com/search?q=${Uri.encode(lastCommand.ifBlank { failedUrl })}")
            statusText.text = "Site açılamadı ($errorDesc). Google aramasına yönlendirildi."; return
        }
        errorRecoveryCount++
        val keys = getApiKeys()
        if (keys.isEmpty() || lastCommand.isBlank()) return
        statusText.text = "Bağlantı hatası, doğru adres bulunuyor..."
        scope.launch {
            val sys = "Önceki URL ($failedUrl) '$errorDesc' verdi. Komuttaki yazım hatasını düzeltip çalışan resmi URL veya Google arama URL'si ver. JSON: {\"url\":\"https://...\"}"
            val res = withContext(Dispatchers.IO) { GeminiRouter.callWithFallback(keys, sys, "Komut: $lastCommand") }
            res.onSuccess { r -> webView.loadUrl(r.json.optString("url", "https://www.google.com/search?q=${Uri.encode(lastCommand)}")) }
                .onFailure { webView.loadUrl("https://www.google.com/search?q=${Uri.encode(lastCommand)}") }
        }
    }

    private fun startAgentLoop() {
        if (!browserEnabled) { statusText.text = "Tarayıcı ayarlardan kapalı."; return }
        val cmd = commandInput.text.toString().trim().ifBlank { lastCommand }
        if (cmd.isBlank()) { statusText.text = "Önce bir komut yazın."; return }
        lastCommand = cmd; actionHistory.clear(); isAgentRunning = true
        controlButton.text = "Kontrolü Ben Alayım"; controlButton.setBackgroundColor(Color.parseColor("#DC2626"))
        runNextStep(cmd, 0)
    }

    private fun stopAgent(msg: String) {
        isAgentRunning = false; fingerView.visibility = View.GONE
        controlButton.text = "Ulan kontrolü alsana"; controlButton.setBackgroundColor(Color.parseColor("#2563EB"))
        statusText.text = msg
    }

    private fun captureWebViewBase64(): String? = try {
        if (webView.width <= 0 || webView.height <= 0) null else {
            val bmp = Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
            webView.draw(Canvas(bmp))
            val s = Bitmap.createScaledBitmap(bmp, 720, (bmp.height * 720f / bmp.width).toInt().coerceAtLeast(1), true)
            val out = ByteArrayOutputStream(); s.compress(Bitmap.CompressFormat.JPEG, 65, out)
            bmp.recycle(); s.recycle(); Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (e: Exception) { null }

    private fun moveFingerAndTap(cssX: Float, cssY: Float, onTap: () -> Unit) {
        val d = resources.displayMetrics.density
        val px = (cssX * d).coerceIn(0f, (webView.width - 40).toFloat().coerceAtLeast(0f))
        val py = (cssY * d).coerceIn(0f, (webView.height - 40).toFloat().coerceAtLeast(0f))
        fingerView.visibility = View.VISIBLE
        fingerView.animate().x(px).y(py).setDuration(300).withEndAction {
            fingerView.animate().scaleX(0.75f).scaleY(0.75f).setDuration(100).withEndAction {
                fingerView.animate().scaleX(1f).scaleY(1f).setDuration(100).start(); onTap()
            }.start()
        }.start()
    }

    private fun dispatchNativeTap(cssX: Float, cssY: Float) {
        val d = resources.displayMetrics.density; val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cssX * d, cssY * d, 0)
        val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, cssX * d, cssY * d, 0)
        webView.dispatchTouchEvent(down); webView.dispatchTouchEvent(up); down.recycle(); up.recycle()
    }

    private fun runNextStep(cmd: String, step: Int) {
        if (!isAgentRunning) return
        if (step >= 20) { stopAgent("Maksimum adım sınırına ulaşıldı."); return }
        val jsExtract = "(function(){var els=document.querySelectorAll('a,button,input,textarea,select,[role=\"button\"],iframe');var list=[];var idx=1;els.forEach(function(el){var r=el.getBoundingClientRect();if(r.width>0&&r.height>0&&r.top>=-50&&r.top<=window.innerHeight+200){el.setAttribute('data-ahmet-id',idx);list.push({id:idx,tag:el.tagName,type:(el.getAttribute('type')||'').toLowerCase(),text:(el.innerText||el.getAttribute('aria-label')||el.getAttribute('placeholder')||el.getAttribute('name')||el.tagName).trim().slice(0,60),x:Math.round(r.left+r.width/2),y:Math.round(r.top+r.height/2)});idx++;}});return JSON.stringify({url:location.href,title:document.title,elements:list.slice(0,70),pageText:(document.body?document.body.innerText:'').slice(0,1000)});})();"
        webView.evaluateJavascript(jsExtract) { raw ->
            if (!isAgentRunning) return@evaluateJavascript
            val cleaned = raw?.trim('"')?.replace("\\\"", "\"")?.replace("\\\\", "\\") ?: "{}"
            val shot = captureWebViewBase64(); val keys = getApiKeys()
            val sys = """
                Sen 'Ahmet in Browser v1.2' tarayıcı ajanısın.
                1. Şifre (password/şifre/parola) ve API anahtarı (GEMINI_API_KEY/api_key/secret/token) alanlarını ASLA doldurma; action='pause_for_user' döndür.
                2. CAPTCHA testlerini geçebilirsin (click_at veya click ile).
                JSON: {"action":"click"|"click_at"|"type"|"navigate"|"scroll"|"pause_for_user"|"done","id":1,"x":100,"y":200,"text":"...","url":"...","reason":"..."}
            """.trimIndent()
            scope.launch {
                statusText.text = "Adım ${step + 1}: İnceleniyor..."
                val res = withContext(Dispatchers.IO) {
                    GeminiRouter.callWithFallback(keys, sys, "Komut: $cmd\nÖnceki: ${actionHistory.takeLast(6)}\nSayfa: $cleaned", shot)
                }
                if (!isAgentRunning) return@launch
                res.onSuccess { r ->
                    modelBadge.text = "Key#${r.keyIndex} · ${r.model}"
                    val j = r.json; val act = j.optString("action", "done"); val id = j.optInt("id", -1)
                    val x = j.optDouble("x", 100.0).toFloat(); val y = j.optDouble("y", 100.0).toFloat()
                    val txt = j.optString("text", ""); val url = j.optString("url", ""); val reason = j.optString("reason", "")
                    actionHistory.add("$act($id,$reason)")
                    when (act) {
                        "click" -> webView.evaluateJavascript("(function(){var e=document.querySelector('[data-ahmet-id=\"$id\"]');if(!e)return '0,0';var r=e.getBoundingClientRect();return Math.round(r.left+r.width/2)+','+Math.round(r.top+r.height/2);})();") { c ->
                            val p = c?.trim('"')?.split(","); val cx = p?.getOrNull(0)?.toFloatOrNull() ?: x; val cy = p?.getOrNull(1)?.toFloatOrNull() ?: y
                            moveFingerAndTap(cx, cy) {
                                webView.evaluateJavascript("document.querySelector('[data-ahmet-id=\"$id\"]')?.click();", null)
                                dispatchNativeTap(cx, cy); scope.launch { delay(2200); runNextStep(cmd, step + 1) }
                            }
                        }
                        "click_at" -> moveFingerAndTap(x, y) { dispatchNativeTap(x, y); scope.launch { delay(2200); runNextStep(cmd, step + 1) } }
                        "type" -> {
                            val esc = JSONObject.quote(txt)
                            val jsT = "(function(){var el=document.querySelector('[data-ahmet-id=\"$id\"]');if(!el)return 'MISS';var t=(el.type||'').toLowerCase();var m=((el.name||'')+' '+(el.id||'')+' '+(el.placeholder||'')+' '+(el.getAttribute('aria-label')||'')).toLowerCase();if(t==='password'||m.includes('password')||m.includes('sifre')||m.includes('şifre')||m.includes('parola')||m.includes('api_key')||m.includes('api key')||m.includes('gemini_api_key')||m.includes('secret')||m.includes('token'))return 'BLOCKED';el.focus();el.value=$esc;el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));return 'OK';})();"
                            webView.evaluateJavascript(jsT) { tr ->
                                if (tr?.contains("BLOCKED") == true) stopAgent("Kullanıcıya devredildi: Şifre/API anahtarı alanı boş bırakıldı.")
                                else scope.launch { delay(1800); runNextStep(cmd, step + 1) }
                            }
                        }
                        "navigate" -> { webView.loadUrl(url); scope.launch { delay(2500); runNextStep(cmd, step + 1) } }
                        "scroll" -> { webView.evaluateJavascript("window.scrollBy(0,550);", null); scope.launch { delay(1200); runNextStep(cmd, step + 1) } }
                        "pause_for_user" -> stopAgent("Kullanıcıya devredildi: $reason")
                        else -> stopAgent("Tamamlandı: $reason")
                    }
                }.onFailure { stopAgent("Durduruldu: ${it.message}") }
            }
        }
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 32, 48, 16) }
        val sw = Switch(this).apply { text = "Tarayıcıda gezmeyi etkinleştir"; isChecked = browserEnabled }
        val info = TextView(this).apply { text = "Kayıtlı Anahtar: ${getApiKeys().size}"; setPadding(0, 20, 0, 8) }
        layout.addView(sw); layout.addView(info)
        AlertDialog.Builder(this).setTitle("Ayarlar (v1.2)").setView(layout)
            .setPositiveButton("Kaydet") { _, _ -> browserEnabled = sw.isChecked; prefs.edit().putBoolean("browser_enabled", browserEnabled).apply() }
            .setNeutralButton("Anahtarları Yönet (${getApiKeys().size})") { _, _ -> showManageKeysDialog() }
            .setNegativeButton("İptal", null).show()
    }

    private fun showManageKeysDialog() {
        val cur = getApiKeys(); val scroll = ScrollView(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 24, 40, 24) }
        val inputs = mutableListOf<EditText>()
        fun addRow(v: String, i: Int) {
            val et = EditText(this).apply { setText(v); hint = "${i + 1}. Gemini API Anahtarı"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            inputs.add(et); box.addView(et)
        }
        cur.forEachIndexed { i, k -> addRow(k, i) }
        box.addView(Button(this).apply { text = "+ Yeni Yedek Anahtar Ekle"; setOnClickListener { addRow("", inputs.size) } })
        scroll.addView(box)
        AlertDialog.Builder(this).setTitle("API Anahtarlarını Yönet").setView(scroll)
            .setPositiveButton("Kaydet") { _, _ ->
                val upd = inputs.map { it.text.toString().trim() }.filter { it.isNotBlank() }
                if (upd.isNotEmpty()) { saveApiKeys(upd); modelBadge.text = "${upd.size} Anahtar · Oto" }
            }.setNegativeButton("İptal", null).show()
    }

    override fun onDestroy() { super.onDestroy(); scope.cancel() }
}
