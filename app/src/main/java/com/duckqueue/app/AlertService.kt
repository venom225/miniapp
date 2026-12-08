package com.duckqueue.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Keeps one long-poll request open to the server (/api/app/inbox). When an alert fires on the server the
 * response comes back immediately and becomes a normal Android notification. If this service is not running
 * the server notices within ~90 seconds and sends the alert to Telegram instead.
 */
class AlertService : Service() {

    @Volatile private var running = false
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this, Notifier.ONGOING_ID, Notifier.ongoing(this),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (e: Exception) {
            // Android refused to start a foreground service from the background: try again next time the app opens.
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Prefs.serviceOn(this) || Prefs.token(this).isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker?.isAlive != true) {
            running = true
            val t = Thread({ loop() }, "duck-inbox")
            t.isDaemon = true
            worker = t
            t.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        super.onDestroy()
    }

    private fun pause(ms: Long): Boolean {
        return try {
            Thread.sleep(ms)
            running
        } catch (e: InterruptedException) {
            false
        }
    }

    private fun loop() {
        var backoff = 3000L
        while (running) {
            val server = Prefs.server(this)
            val token = Prefs.token(this)
            if (server.isEmpty() || token.isEmpty() || !Prefs.serviceOn(this)) break
            try {
                val after = Prefs.lastId(this)
                val r = Net.request("$server/api/app/inbox?after=$after&wait=25", token = token, readTimeoutMs = 45000)
                when {
                    r.code == 200 -> {
                        handle(r.body)
                        backoff = 3000L
                    }
                    r.code == 401 -> {
                        Prefs.setToken(this, "")
                        Notifier.authLost(this)
                        break
                    }
                    r.code == 403 || r.code == 503 || r.code == 404 -> if (!pause(30000L)) break
                    else -> {
                        if (!pause(backoff)) break
                        backoff = minOf(backoff * 2, 60000L)
                    }
                }
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                if (!pause(backoff)) break
                backoff = minOf(backoff * 2, 60000L)
            }
        }
        running = false
        stopSelf()
    }

    private fun handle(body: String) {
        val j = JSONObject(body)
        val items = j.optJSONArray("items")
        if (items != null) {
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                val id = item.optLong("id")
                val nid = (id % 1_000_000_000L).toInt() + 100
                Notifier.show(this, nid, item.optString("title"), item.optString("body"))
            }
        }
        val last = j.optLong("last", 0L)
        if (last > 0L) Prefs.setLastId(this, last)
    }

    companion object {
        fun start(c: Context) {
            try {
                ContextCompat.startForegroundService(c, Intent(c, AlertService::class.java))
            } catch (e: Exception) {
                // not allowed right now (background start): the next app open starts it
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, AlertService::class.java))
        }
    }
}
