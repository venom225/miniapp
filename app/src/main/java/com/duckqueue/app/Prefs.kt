package com.duckqueue.app

import android.content.Context
import android.net.Uri
import java.util.Locale

/** Everything the app remembers: server address, sign-in token, notification state. */
object Prefs {
    private const val PENDING_TTL_MS = 10 * 60 * 1000L

    private fun sp(c: Context) = c.getSharedPreferences("duck", Context.MODE_PRIVATE)

    fun server(c: Context): String = sp(c).getString("server", "") ?: ""
    fun setServer(c: Context, v: String) = sp(c).edit().putString("server", v).apply()

    fun token(c: Context): String = sp(c).getString("token", "") ?: ""
    fun setToken(c: Context, v: String) = sp(c).edit().putString("token", v).apply()

    fun userJson(c: Context): String = sp(c).getString("user", "{}") ?: "{}"
    fun setUserJson(c: Context, v: String) = sp(c).edit().putString("user", v).apply()

    /** Id of the last notification already shown (the server keeps ids growing). */
    fun lastId(c: Context): Long = sp(c).getLong("last_id", 0L)
    fun setLastId(c: Context, v: Long) = sp(c).edit().putLong("last_id", v).apply()

    fun serviceOn(c: Context): Boolean = sp(c).getBoolean("service_on", true)
    fun setServiceOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("service_on", v).apply()

    fun askedBattery(c: Context): Boolean = sp(c).getBoolean("asked_battery", false)
    fun setAskedBattery(c: Context) = sp(c).edit().putBoolean("asked_battery", true).apply()

    fun setPending(c: Context, nonce: String) =
        sp(c).edit().putString("pending", nonce).putLong("pending_at", System.currentTimeMillis()).apply()

    fun clearPending(c: Context) = sp(c).edit().remove("pending").remove("pending_at").apply()

    /** The sign-in request waiting for the person's confirmation in Telegram ("" when none / too old). */
    fun pending(c: Context): String {
        val n = sp(c).getString("pending", "") ?: ""
        val at = sp(c).getLong("pending_at", 0L)
        return if (n.isNotEmpty() && System.currentTimeMillis() - at < PENDING_TTL_MS) n else ""
    }

    fun logout(c: Context) {
        sp(c).edit().remove("token").remove("user").remove("last_id").remove("pending").remove("pending_at").apply()
    }

    /** "my-server.com" / "https://my-server.com/x" -> "https://my-server.com"; null when it is not a usable https address. */
    fun normalizeServer(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.lowercase(Locale.ROOT).startsWith("http://")) return null
        if (!s.lowercase(Locale.ROOT).startsWith("https://")) s = "https://$s"
        val u = try { Uri.parse(s) } catch (e: Exception) { return null }
        val host = u.host ?: return null
        if (!host.contains(".") && host != "localhost") return null
        val port = if (u.port > 0) ":" + u.port else ""
        return "https://$host$port"
    }
}
