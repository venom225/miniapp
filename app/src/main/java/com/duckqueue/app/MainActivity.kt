package com.duckqueue.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/**
 * Hosts the Mini App in a WebView. The page is the server's own page (always up to date); the only change is that
 * Telegram's WebApp script is replaced by a small shim that supplies the signed sign-in token (see assets/tg-shim.js),
 * so the web code runs unchanged.
 */
class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private var overlay: View? = null
    private var statusView: TextView? = null
    private var polling = false
    private var screen = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        root = FrameLayout(this)
        root.setBackgroundColor(Ui.BG)
        setContentView(root)
        Notifier.ensureChannels(this)
        handleIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = web
                if (w == null || w.visibility != View.VISIBLE) {
                    moveTaskToBack(true)
                    return
                }
                w.evaluateJavascript("(function(){return !!(window.__tgBack && window.__tgBack());})()") { r ->
                    if (r != "true") {
                        if (w.canGoBack()) w.goBack() else moveTaskToBack(true)
                    }
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == "com.duckqueue.app.OPEN_SETTINGS") {
            i.action = Intent.ACTION_MAIN
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        web?.onResume()
        route()
    }

    override fun onPause() {
        web?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        polling = false
        handler.removeCallbacksAndMessages(null)
        web?.destroy()
        web = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ which screen
    private fun route() {
        val server = Prefs.server(this)
        val token = Prefs.token(this)
        val want = when {
            server.isEmpty() -> "setup"
            token.isEmpty() -> "login"
            else -> "web:$server:${token.hashCode()}"
        }
        if (want == screen) {
            if (want == "login" && Prefs.pending(this).isNotEmpty()) beginPolling()
            return
        }
        screen = want
        when {
            want == "setup" -> showSetup()
            want == "login" -> {
                showLogin()
                if (Prefs.pending(this).isNotEmpty()) beginPolling()
            }
            else -> showWeb(server)
        }
    }

    private fun showOverlay(v: View) {
        overlay?.let { root.removeView(it) }
        overlay = v
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web?.visibility = View.GONE
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    // ------------------------------------------------------------------ 1) server address
    private fun showSetup() {
        screen = "setup"
        val col = Ui.column(this)
        col.addView(Ui.title(this, L.t("اربط التطبيق بالسيرفر", "Connect to your server")))
        col.addView(Ui.body(this, L.t(
            "اكتب رابط السيرفر (https://...) اللي شغال عليه الميني اب.",
            "Enter the https:// address of the server that runs the Mini App.",
        )))
        val input = EditText(this)
        input.hint = "https://example.trycloudflare.com"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        input.setSingleLine(true)
        input.setTextColor(Ui.FG)
        input.setHintTextColor(Ui.MUTED)
        input.setText(Prefs.server(this))
        col.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val status = Ui.body(this, "")
        col.addView(status)
        col.addView(Ui.button(this, L.t("متابعة", "Continue"), true) {
            val s = Prefs.normalizeServer(input.text.toString())
            if (s == null) {
                status.text = L.t("الرابط غير صحيح. لازم يبدأ بـ https://", "Invalid address. It must start with https://")
            } else {
                status.text = L.t("جاري الاتصال…", "Connecting…")
                Thread {
                    val ok = try { Net.request("$s/healthz").code == 200 } catch (e: Exception) { false }
                    runOnUiThread {
                        if (ok) {
                            if (s != Prefs.server(this)) Prefs.logout(this)
                            Prefs.setServer(this, s)
                            screen = ""
                            route()
                        } else {
                            status.text = L.t("مقدرتش أوصل للسيرفر. تأكد من الرابط وإنه شغال.", "Could not reach the server. Check the address and that it is running.")
                        }
                    }
                }.start()
            }
        })
        showOverlay(Ui.screen(this, col))
    }

    // ------------------------------------------------------------------ 2) sign in through the bot
    private fun showLogin() {
        val col = Ui.column(this)
        col.addView(Ui.title(this, L.t("سجّل دخولك", "Sign in")))
        col.addView(Ui.body(this, L.t(
            "هيفتح تيليجرام، دوس \"تأكيد\" في البوت وارجع هنا.",
            "Telegram will open. Tap \"Confirm\" in the bot, then come back here.",
        )))
        val status = Ui.body(this, "")
        statusView = status
        col.addView(status)
        col.addView(Ui.button(this, L.t("تسجيل الدخول بتيليجرام", "Sign in with Telegram"), true) { startLogin() })
        col.addView(Ui.button(this, L.t("تغيير السيرفر", "Change server"), false) { showSetup() })
        showOverlay(Ui.screen(this, col))
    }

    private fun setStatus(t: String) {
        statusView?.text = t
    }

    private fun randomNonce(): String {
        val b = ByteArray(16)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    private fun startLogin() {
        val server = Prefs.server(this)
        setStatus(L.t("جاري التحضير…", "Preparing…"))
        Thread {
            try {
                val r = Net.request("$server/api/bot")
                if (r.code != 200) throw IllegalStateException("HTTP ${r.code}")
                val username = JSONObject(r.body).optString("username")
                if (username.isEmpty()) throw IllegalStateException("bot")
                val nonce = randomNonce()
                runOnUiThread {
                    Prefs.setPending(this, nonce)
                    setStatus(L.t("في انتظار تأكيدك في تيليجرام…", "Waiting for your confirmation in Telegram…"))
                    openExternal("https://t.me/$username?start=al_$nonce")
                    beginPolling()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setStatus(L.t("مقدرتش أوصل للسيرفر أو البوت مش شغال. جرب تاني.", "Could not reach the server or the bot is offline. Try again."))
                }
            }
        }.start()
    }

    private fun beginPolling() {
        if (polling) return
        polling = true
        pollOnce()
    }

    private fun pollOnce() {
        if (!polling) return
        val nonce = Prefs.pending(this)
        if (nonce.isEmpty()) {
            polling = false
            setStatus(L.t("انتهى وقت الطلب. دوس تسجيل الدخول تاني.", "The request expired. Tap sign in again."))
            return
        }
        val server = Prefs.server(this)
        Thread {
            var res: JSONObject? = null
            try {
                val r = Net.request("$server/api/app/login/poll", "POST", "{\"nonce\":\"$nonce\"}")
                if (r.code == 200) res = JSONObject(r.body)
            } catch (e: Exception) {
                // network hiccup: try again
            }
            val result = res
            runOnUiThread {
                if (!polling) return@runOnUiThread
                if (result != null && result.optString("status") == "ok") {
                    polling = false
                    onLoginOk(result)
                } else {
                    handler.postDelayed({ pollOnce() }, 2000L)
                }
            }
        }.start()
    }

    private fun onLoginOk(res: JSONObject) {
        Prefs.setToken(this, res.optString("token"))
        Prefs.setUserJson(this, res.optJSONObject("user")?.toString() ?: "{}")
        Prefs.setLastId(this, 0L)
        Prefs.clearPending(this)
        screen = ""
        route()
    }

    // ------------------------------------------------------------------ 3) the Mini App
    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun buildWebView(): WebView {
        val w = WebView(this)
        w.setBackgroundColor(Ui.BG)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        s.userAgentString = s.userAgentString + " DuckApp/1.0"
        w.addJavascriptInterface(Bridge(), "AndroidBridge")
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url
                val path = u.path ?: ""
                if (request.isForMainFrame && request.method == "GET" && sameHost(u) && (path == "" || path == "/" || path == "/index.html")) {
                    return try { fetchIndex(u.toString()) } catch (e: Exception) { errorPage(0) }
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.scheme == "about" || sameHost(u)) return false
                openExternal(u.toString())
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result.confirm() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result.confirm() }
                    .setNegativeButton(L.t("إلغاء", "Cancel")) { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }
        }
        return w
    }

    private fun showWeb(server: String) {
        overlay?.let { root.removeView(it) }
        overlay = null
        var w = web
        if (w == null) {
            w = buildWebView()
            web = w
            root.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        w.visibility = View.VISIBLE
        w.loadUrl("$server/")
        startNotifications()
    }

    private fun sameHost(u: Uri): Boolean {
        val host = Uri.parse(Prefs.server(this)).host
        return host != null && host.equals(u.host, ignoreCase = true)
    }

    private fun buildShim(): String {
        val js = assets.open("tg-shim.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val user = Prefs.userJson(this).replace("<", "\\u003c")
        return js.replace("__TOKEN__", JSONObject.quote(Prefs.token(this))).replace("__USER__", user)
    }

    /** Downloads the server's page and swaps Telegram's script for the shim (everything else stays as the server sent it). */
    private fun fetchIndex(urlStr: String): WebResourceResponse {
        val c = URL(urlStr).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 25000
            c.setRequestProperty("User-Agent", Net.UA)
            val code = c.responseCode
            if (code != 200) return errorPage(code)
            val html = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val shim = "<script>" + buildShim() + "</script>"
            val tag = Regex("<script[^>]*telegram-web-app\\.js[^>]*></script>")
            val out = if (tag.containsMatchIn(html)) tag.replace(html) { shim } else html.replaceFirst("<head>", "<head>$shim")
            return WebResourceResponse(
                "text/html", "UTF-8", 200, "OK",
                mapOf("Cache-Control" to "no-store"),
                ByteArrayInputStream(out.toByteArray(Charsets.UTF_8)),
            )
        } finally {
            c.disconnect()
        }
    }

    private fun errorPage(code: Int): WebResourceResponse {
        val msg = if (code == 0) L.t("مفيش اتصال بالسيرفر", "Can't reach the server")
        else L.t("السيرفر مش متاح دلوقتي ($code)", "The server is unavailable ($code)")
        val retry = L.t("إعادة المحاولة", "Retry")
        val html = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>" +
            "<body style='margin:0;background:#0f1015;color:#fff;font-family:sans-serif;display:grid;place-items:center;height:100vh;text-align:center'>" +
            "<div><div style='font-size:42px'>🦆</div><p>$msg</p>" +
            "<button onclick='location.reload()' style='background:#ffcc1a;border:0;border-radius:12px;padding:12px 24px;font-size:16px'>$retry</button></div>"
        return WebResourceResponse(
            "text/html", "UTF-8", 200, "OK",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)),
        )
    }

    // ------------------------------------------------------------------ links
    private fun openExternal(url: String) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            toast(L.t("مفيش تطبيق يفتح اللينك ده", "No app can open this link"))
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun haptic(kind: String) {
            runOnUiThread { web?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
        }

        @JavascriptInterface
        fun openLink(url: String) {
            if (url.startsWith("https://") || url.startsWith("http://") || url.startsWith("tg://")) {
                runOnUiThread { openExternal(url) }
            }
        }

        @JavascriptInterface
        fun openTelegram(url: String) {
            if (url.startsWith("https://t.me/") || url.startsWith("https://telegram.me/") || url.startsWith("tg://")) {
                runOnUiThread { openExternal(url) }
            }
        }

        @JavascriptInterface
        fun close() {
            runOnUiThread { moveTaskToBack(true) }
        }

        /** The page asked for a header colour: the system bars follow it (and their icons flip for light colours). */
        @JavascriptInterface
        fun setColors(c: String) {
            runOnUiThread {
                try {
                    val col = Color.parseColor(c)
                    window.statusBarColor = col
                    window.navigationBarColor = col
                    root.setBackgroundColor(col)
                    val light = ColorUtils.calculateLuminance(col) > 0.5
                    val ctl = WindowCompat.getInsetsController(window, window.decorView)
                    ctl.isAppearanceLightStatusBars = light
                    ctl.isAppearanceLightNavigationBars = light
                } catch (e: Exception) {
                    // not a colour we understand: keep the current bars
                }
            }
        }

        @JavascriptInterface
        fun openSettings() {
            runOnUiThread { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }

        /** The server said 401: the sign-in is no longer valid, go back to the sign-in screen. */
        @JavascriptInterface
        fun authFailed() {
            runOnUiThread {
                if (!screen.startsWith("web")) return@runOnUiThread
                Prefs.setToken(this@MainActivity, "")
                AlertService.stop(this@MainActivity)
                web?.loadUrl("about:blank")
                screen = ""
                toast(L.t("انتهت الجلسة، سجّل دخولك تاني", "Your session ended, please sign in again"))
                route()
            }
        }
    }

    // ------------------------------------------------------------------ notifications on this phone
    private fun startNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
            return
        }
        finishNotificationSetup()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 11) finishNotificationSetup()
    }

    private fun finishNotificationSetup() {
        if (Prefs.serviceOn(this)) AlertService.start(this)
        askBatteryOnce()
    }

    private fun askBatteryOnce() {
        if (Prefs.askedBattery(this)) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        Prefs.setAskedBattery(this)
        AlertDialog.Builder(this)
            .setTitle(L.t("إشعارات فورية", "Instant notifications"))
            .setMessage(L.t(
                "عشان الإشعارات توصلك فورًا حتى لو الشاشة مقفولة، اسمح للتطبيق يشتغل في الخلفية بدون توفير بطارية.",
                "To get notifications instantly even with the screen off, let the app run in the background without battery optimization.",
            ))
            .setPositiveButton(L.t("السماح", "Allow")) { _, _ ->
                try {
                    val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    i.data = Uri.parse("package:$packageName")
                    startActivity(i)
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
            .setNegativeButton(L.t("لاحقًا", "Later"), null)
            .show()
    }
}
