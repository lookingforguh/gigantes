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
    // A detecção instantânea agora é feita pelo AppLockAccessibilityService
    // (evento do sistema, sem espera). Este loop fica como contador de tempo
    // de uso e como rede de segurança caso a acessibilidade seja desativada,
    // por isso o intervalo pode ser bem mais folgado.
    private val checkInterval = 3_000L
    private var lastForegroundApp = ""
    private var appEnteredForegroundAt = 0L   // quando o app atual entrou em foreground
    private var lastUsageCountedAt = 0L        // último momento em que contou +1min
    private val usageCheckInterval = 60_000L

    private var lastDailyCheck = 0L
    private val dailyCheckInterval = 30_000L // checa reset diário a cada 30s, não a cada 200ms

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
        // Agenda watchdog pra se relançar mesmo após forçar parada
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
            // Novo app entrou em foreground — registra a chegada
            lastForegroundApp = current
            appEnteredForegroundAt = now
            lastUsageCountedAt = now
        } else {
            // Mesmo app continua em foreground — conta minutos completos desde a última contagem
            val minutesPassed = ((now - lastUsageCountedAt) / usageCheckInterval).toInt()
            if (minutesPassed >= 1) {
                AppLockPrefs.addUsageMinutes(this, current, minutesPassed)
                lastUsageCountedAt += minutesPassed * usageCheckInterval
            }
        }

        if (AppLockPrefs.isLocked(this, current)) {
            // Relança toda vez que detectar — cobre split screen e volta pelo recents
            showLockScreen(current)
        }
    }

    private fun getForegroundApp(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        // Janela de 3s — mais curta captura melhor o app atual
        // Janela de 30s — fallback se a de 3s vier vazia (MIUI/HyperOS tem delay)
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
        val intent = Intent(this, LockScreenActivity::class.java).apply {
            // FLAG_ACTIVITY_SINGLE_TOP removido: permite relançar por cima no split screen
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
