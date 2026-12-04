package com.applock

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.app.usage.UsageStatsManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.applock.data.AppLockPrefs
import java.text.SimpleDateFormat
import java.util.*

class LockService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val checkInterval = 500L // verifica a cada 500ms
    private var lastForegroundApp = ""
    private var lastUsageCheckTime = 0L
    private val usageCheckInterval = 60_000L // adiciona uso a cada 1 min

    private val checkRunnable = object : Runnable {
        override fun run() {
            checkForegroundApp()
            checkDailyReset()
            handler.postDelayed(this, checkInterval)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotification())
        handler.post(checkRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(checkRunnable)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

    // ── Verifica app em foreground ────────────────────────────────────────────

    private fun checkForegroundApp() {
        val current = getForegroundApp() ?: return
        if (current == packageName) return // ignora o próprio app

        val now = System.currentTimeMillis()

        // Adiciona uso ao app atual a cada minuto
        if (current == lastForegroundApp &&
            now - lastUsageCheckTime >= usageCheckInterval) {
            AppLockPrefs.addUsageMinutes(this, current, 1)
            lastUsageCheckTime = now
        }

        if (current != lastForegroundApp) {
            lastForegroundApp = current
            lastUsageCheckTime = now
        }

        // Verifica se deve bloquear
        if (AppLockPrefs.isLocked(this, current)) {
            showLockScreen(current)
        }
    }

    private fun getForegroundApp(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            now - 10_000,
            now
        )
        return stats?.maxByOrNull { it.lastTimeUsed }?.packageName
    }

    private fun showLockScreen(packageName: String) {
        val intent = Intent(this, LockScreenActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("locked_package", packageName)
        }
        startActivity(intent)
    }

    // ── Reset diário à meia-noite ─────────────────────────────────────────────

    private fun checkDailyReset() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val lastReset = AppLockPrefs.getLastResetDay(this)
        if (lastReset != today) {
            AppLockPrefs.resetDailyUsage(this)
            AppLockPrefs.setLastResetDay(this, today)
        }
    }

    // ── Notificação foreground ────────────────────────────────────────────────

    private fun buildNotification(): Notification {
        val channelId = "applock_service"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId, "AppLocker ativo",
                NotificationManager.IMPORTANCE_MIN
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("AppLocker")
            .setContentText("Proteção ativa")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        private const val NOTIF_ID = 1001

        fun start(ctx: Context) {
            val intent = Intent(ctx, LockService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }
    }
}
