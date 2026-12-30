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
    private val checkInterval = 3_000L
    private var lastForegroundApp = ""
    private var appEnteredForegroundAt = 0L
    private var lastUsageCountedAt = 0L
    private val usageCheckInterval = 60_000L

    private var lastDailyCheck = 0L
    private val dailyCheckInterval = 30_000L

    private val checkRunnable = object : Runnable {
        override fun run() {
            checkForegroundApp()
            val now = System.currentTimeMillis()
            if (now - lastDailyCheck >= dailyCheckInterval) {
                checkDailyReset()
                lastDailyCheck = now
            }
            handler.postDelayed(this, checkInterval)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotification())
        handler.post(checkRunnable)
        WatchdogReceiver.scheduleNext(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(checkRunnable)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun checkForegroundApp() {
        val current = getForegroundApp() ?: return
        if (current == packageName) return

        val now = System.currentTimeMillis()

        if (current != lastForegroundApp) {
            lastForegroundApp = current
            appEnteredForegroundAt = now
            lastUsageCountedAt = now
        } else {
            val minutesPassed = ((now - lastUsageCountedAt) / usageCheckInterval).toInt()
            if (minutesPassed >= 1) {
                AppLockPrefs.addUsageMinutes(this, current, minutesPassed)
                lastUsageCountedAt += minutesPassed * usageCheckInterval
            }
        }

        // Só bloqueia por aqui se o AccessibilityService NÃO estiver ativo
        if (!AppLockAccessibilityService.isRunning && AppLockPrefs.isLocked(this, current)) {
            showLockScreen(current)
        }
    }

    private fun getForegroundApp(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val short = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 3_000, now)
            ?.filter { it.lastTimeUsed > 0 }
            ?.maxByOrNull { it.lastTimeUsed }
        if (short != null) return short.packageName

        return usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 30_000, now)
            ?.filter { it.lastTimeUsed > 0 }
            ?.maxByOrNull { it.lastTimeUsed }
            ?.packageName
    }

    private fun showLockScreen(packageName: String) {
        // Joga o usuário para a tela inicial primeiro para tirar as Configurações de foco
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)

        val intent = Intent(this, LockScreenActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("locked_package", packageName)
        }
        startActivity(intent)
        DeviceLockHelper.lockScreenNow(this)
    }

    private fun checkDailyReset() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        if (AppLockPrefs.getLastResetDay(this) != today) {
            AppLockPrefs.resetDailyUsage(this)
            AppLockPrefs.setLastResetDay(this, today)
        }
    }

    private fun buildNotification(): Notification {
        val channelId = "tbe_service"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "TBE ativo", NotificationManager.IMPORTANCE_MIN)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("TBE")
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
