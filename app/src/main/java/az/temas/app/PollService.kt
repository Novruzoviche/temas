package az.temas.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.security.MessageDigest

class PollService : Service() {

    companion object {
        const val ACTION_START = "az.temas.START"
        const val ACTION_POLL = "az.temas.POLL"
        const val ACTION_BASELINE = "az.temas.BASELINE"
        const val EXTRA_KEY = "key"

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(
                    ctx, Intent(ctx, PollService::class.java).setAction(ACTION_START)
                )
            } catch (_: Exception) {
            }
        }

        fun baseline(ctx: Context, key: String) {
            try {
                ctx.startService(
                    Intent(ctx, PollService::class.java)
                        .setAction(ACTION_BASELINE)
                        .putExtra(EXTRA_KEY, key)
                )
            } catch (_: Exception) {
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var checker: PageChecker
    private val queue = LinkedHashMap<String, Boolean>()
    private var running = false
    private var foregroundStarted = false
    private var initialized = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        checker = PageChecker(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            val n = Notifier.serviceNotification(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    Notifier.SERVICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(Notifier.SERVICE_ID, n)
            }
            foregroundStarted = true
        }

        when (intent?.action) {
            ACTION_BASELINE -> intent.getStringExtra(EXTRA_KEY)?.let { enqueue(it, true) }
            ACTION_POLL -> {
                initialized = true
                pollCycle()
            }
            else -> if (!initialized) {
                initialized = true
                pollCycle()
            }
        }
        return START_STICKY
    }

    private fun pollCycle() {
        Config.TABS.filter { it.monitored }.forEach {
            if (AppState.visibleTab != it.key) enqueue(it.key, false)
        }
        scheduleNext()
    }

    private fun scheduleNext() {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            this, 100,
            Intent(this, PollReceiver::class.java).setAction(ACTION_POLL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + Config.POLL_INTERVAL_MS,
            pi
        )
    }

    private fun enqueue(key: String, silent: Boolean) {
        if (Config.tab(key) == null) return
        queue[key] = (queue[key] ?: false) || silent
        if (!running) drain()
    }

    private fun drain() {
        if (queue.isEmpty()) {
            running = false
            releaseWakeLock()
            handler.post { if (!running) checker.destroy() }
            return
        }
        running = true
        acquireWakeLock()
        val entry = queue.entries.first()
        val key = entry.key
        val silent = entry.value
        queue.remove(key)
        val tab = Config.tab(key)!!
        checker.fetch(tab.url, tab.js) { ok, finalUrl, text ->
            try {
                handleResult(tab, silent, ok, finalUrl, text)
            } catch (_: Exception) {
            }
            drain()
        }
    }

    private fun handleResult(tab: Config.Tab, silent: Boolean, ok: Boolean, finalUrl: String, text: String) {
        if (!ok) return
        if (isLoginPage(finalUrl)) return
        val normalized = normalize(text)
        if (normalized.length < Config.MIN_TEXT_LEN) return

        val sig = sha256(normalized)
        val prefs = getSharedPreferences("temas", MODE_PRIVATE)
        val k = "sig_${tab.key}"
        val old = prefs.getString(k, null)
        prefs.edit().putString(k, sig).apply()

        if (!silent && old != null && old != sig && AppState.visibleTab != tab.key) {
            Notifier.alert(this, tab)
        }
    }

    private fun isLoginPage(url: String): Boolean {
        val u = Uri.parse(url)
        if (u.host != null && u.host != Config.BUSINESS_HOST) return true
        val path = (u.path ?: "").lowercase()
        return Config.LOGIN_HINTS.any { path.contains(it) }
    }

    private fun normalize(t: String): String {
        var s = t
        Config.VOLATILE_REGEXES.forEach { s = it.replace(s, "") }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "temas:poll").apply {
            acquire(120_000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        checker.destroy()
        super.onDestroy()
    }
}