package com.applock.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class LockedApp(
    val packageName: String,
    val appName: String,
    val blockType: BlockType = BlockType.TOTAL,
    val dailyLimitMinutes: Int = 0,       // 0 = bloqueio total
    val usedTodayMinutes: Int = 0,
    val penaltyUntil: Long = 0L,          // timestamp até quando está em punição
    val lastUnlockedAt: Long = 0L         // última vez que foi desbloqueado
)

enum class BlockType {
    TOTAL,       // nunca abre
    TIME_LIMIT   // abre até bater o limite diário
}

object AppLockPrefs {
    private const val PREFS_NAME = "applock_prefs"
    private const val KEY_PIN = "pin"
    private const val KEY_LOCKED_APPS = "locked_apps"
    private const val KEY_PENALTY_HOURS = "penalty_hours"
    private const val KEY_LAST_RESET_DAY = "last_reset_day"

    private val gson = Gson()

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ── PIN ──────────────────────────────────────────────────────────────────

    fun getPin(ctx: Context): String = prefs(ctx).getString(KEY_PIN, "") ?: ""

    fun setPin(ctx: Context, pin: String) =
        prefs(ctx).edit().putString(KEY_PIN, pin).apply()

    fun hasPin(ctx: Context): Boolean = getPin(ctx).isNotEmpty()

    // ── Apps bloqueados ───────────────────────────────────────────────────────

    fun getLockedApps(ctx: Context): MutableList<LockedApp> {
        val json = prefs(ctx).getString(KEY_LOCKED_APPS, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<LockedApp>>() {}.type
        return gson.fromJson(json, type) ?: mutableListOf()
    }

    fun saveLockedApps(ctx: Context, apps: List<LockedApp>) {
        prefs(ctx).edit().putString(KEY_LOCKED_APPS, gson.toJson(apps)).apply()
    }

    fun getLockedApp(ctx: Context, packageName: String): LockedApp? =
        getLockedApps(ctx).find { it.packageName == packageName }

    fun updateLockedApp(ctx: Context, app: LockedApp) {
        val apps = getLockedApps(ctx)
        val idx = apps.indexOfFirst { it.packageName == app.packageName }
        if (idx >= 0) apps[idx] = app else apps.add(app)
        saveLockedApps(ctx, apps)
    }

    fun removeLockedApp(ctx: Context, packageName: String) {
        val apps = getLockedApps(ctx).filter { it.packageName != packageName }
        saveLockedApps(ctx, apps)
    }

    // ── Penalidade ────────────────────────────────────────────────────────────

    fun getPenaltyHours(ctx: Context): Int =
        prefs(ctx).getInt(KEY_PENALTY_HOURS, 2)

    fun setPenaltyHours(ctx: Context, h: Int) =
        prefs(ctx).edit().putInt(KEY_PENALTY_HOURS, h).apply()

    // ── Reset diário ──────────────────────────────────────────────────────────

    fun getLastResetDay(ctx: Context): String =
        prefs(ctx).getString(KEY_LAST_RESET_DAY, "") ?: ""

    fun setLastResetDay(ctx: Context, day: String) =
        prefs(ctx).edit().putString(KEY_LAST_RESET_DAY, day).apply()

    // ── Helpers ───────────────────────────────────────────────────────────────

    fun isLocked(ctx: Context, packageName: String): Boolean {
        val app = getLockedApp(ctx, packageName) ?: return false
        val now = System.currentTimeMillis()

        // em período de punição?
        if (app.penaltyUntil > now) return true

        return when (app.blockType) {
            BlockType.TOTAL -> true
            BlockType.TIME_LIMIT -> app.usedTodayMinutes >= app.dailyLimitMinutes
        }
    }

    // Registra desbloqueio e inicia punição (reseta se já estava em punição)
    fun registerUnlock(ctx: Context, packageName: String) {
        val app = getLockedApp(ctx, packageName) ?: return
        val penaltyMs = getPenaltyHours(ctx) * 60 * 60 * 1000L
        val now = System.currentTimeMillis()
        updateLockedApp(ctx, app.copy(
            penaltyUntil = now + penaltyMs,
            lastUnlockedAt = now
        ))
    }

    // Adiciona minutos de uso hoje
    fun addUsageMinutes(ctx: Context, packageName: String, minutes: Int) {
        val app = getLockedApp(ctx, packageName) ?: return
        updateLockedApp(ctx, app.copy(usedTodayMinutes = app.usedTodayMinutes + minutes))
    }

    // Reseta uso diário de todos os apps (chamado à meia-noite)
    fun resetDailyUsage(ctx: Context) {
        val apps = getLockedApps(ctx).map { it.copy(usedTodayMinutes = 0) }
        saveLockedApps(ctx, apps)
    }
}
