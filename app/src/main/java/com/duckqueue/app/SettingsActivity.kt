package com.duckqueue.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

/** Reached from the launcher icon's long-press menu or the "Settings" button of the small notice. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        build()
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.token(this).isNotEmpty() && Prefs.serviceOn(this)) AlertService.start(this)
    }

    private fun build() {
        val col = Ui.column(this)
        col.addView(Ui.title(this, L.t("الإعدادات", "Settings")))

        // ---- notifications switch
        val sw = SwitchCompat(this)
        sw.text = L.t("إشعارات على الهاتف", "Phone notifications")
        sw.setTextColor(Ui.FG)
        sw.textSize = 17f
        sw.isChecked = Prefs.serviceOn(this)
        sw.setOnCheckedChangeListener { _, on ->
            Prefs.setServiceOn(this, on)
            if (on && Prefs.token(this).isNotEmpty()) AlertService.start(this) else AlertService.stop(this)
        }
        col.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)))
        col.addView(Ui.body(this, L.t(
            "لما يكون شغال، التنبيهات بتيجي كإشعار على الهاتف بدل رسالة تيليجرام. لو التطبيق مقفول، التنبيه بيروح لتيليجرام زي الأول.",
            "When on, alerts arrive as a phone notification instead of a Telegram message. If the app is not running, the alert goes to Telegram as before.",
        )))

        col.addView(Ui.button(this, L.t("إرسال إشعار تجريبي", "Send a test notification"), true) { sendTest() })
        col.addView(Ui.button(this, L.t("السماح بالعمل في الخلفية (البطارية)", "Allow background activity (battery)"), false) { batterySettings() })
        col.addView(Ui.button(this, L.t("إعدادات الإشعارات في الأندرويد", "Android notification settings"), false) { notificationSettings() })

        // ---- server
        col.addView(Ui.spacer(this, 16))
        col.addView(Ui.body(this, L.t("السيرفر", "Server")))
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        input.setSingleLine(true)
        input.setTextColor(Ui.FG)
        input.setHintTextColor(Ui.MUTED)
        input.hint = "https://…"
        input.setText(Prefs.server(this))
        col.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(Ui.button(this, L.t("حفظ السيرفر", "Save server"), false) { saveServer(input.text.toString()) })

        status = Ui.body(this, "")
        col.addView(status)

        col.addView(Ui.button(this, L.t("تسجيل الخروج", "Sign out"), false) { signOut() })

        val ver = Ui.body(this, "v" + versionName())
        col.addView(ver)
        setContentView(Ui.screen(this, col))
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun sendTest() {
        val server = Prefs.server(this)
        val token = Prefs.token(this)
        if (server.isEmpty() || token.isEmpty()) {
            status.text = L.t("سجّل دخولك الأول من الشاشة الرئيسية.", "Sign in first from the main screen.")
            return
        }
        if (!Prefs.serviceOn(this)) {
            status.text = L.t("شغّل \"إشعارات على الهاتف\" الأول.", "Turn on \"Phone notifications\" first.")
            return
        }
        AlertService.start(this)
        status.text = L.t("جاري الإرسال…", "Sending…")
        Thread {
            val msg = try {
                val r = Net.request("$server/api/app/test", "POST", "{}", token)
                if (r.code == 200) L.t("اتبعت. المفروض يظهر الإشعار خلال ثواني.", "Sent. The notification should appear in a few seconds.")
                else L.t("السيرفر رد بخطأ (${r.code}).", "The server answered with an error (${r.code}).")
            } catch (e: Exception) {
                L.t("مقدرتش أوصل للسيرفر.", "Could not reach the server.")
            }
            runOnUiThread { status.text = msg }
        }.start()
    }

    private fun batterySettings() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, L.t("التطبيق مسموح له بالفعل ✅", "Already allowed ✅"), Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            i.data = Uri.parse("package:$packageName")
            startActivity(i)
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun notificationSettings() {
        val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        i.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        startActivity(i)
    }

    private fun saveServer(raw: String) {
        val s = Prefs.normalizeServer(raw)
        if (s == null) {
            status.text = L.t("الرابط غير صحيح. لازم يبدأ بـ https://", "Invalid address. It must start with https://")
            return
        }
        if (s != Prefs.server(this)) {
            AlertService.stop(this)
            Prefs.logout(this)
        }
        Prefs.setServer(this, s)
        status.text = L.t("اتحفظ. افتح التطبيق وسجّل دخولك لو طُلب منك.", "Saved. Open the app and sign in if asked.")
    }

    private fun signOut() {
        AlertService.stop(this)
        Prefs.logout(this)
        val i = Intent(this, MainActivity::class.java)
        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        startActivity(i)
        finish()
    }
}
