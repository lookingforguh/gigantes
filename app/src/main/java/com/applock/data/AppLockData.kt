package com.applock.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class LockedApp(
    val packageName: String,
    val appName: String,
    val blockType: BlockType = BlockType.TOTAL,
    val dailyLimitMinutes: Int = 0,
    val usedTodayMinutes: Int = 0
)

// App removido da lista mas ainda em punição
data class PenaltyEntry(
    val packageName: String,
    val appName: String,
    val penaltyUntil: Long   // timestamp millis
)

enum class BlockType {
    TOTAL,
    TIME_LIMIT
}

object AppLockPrefs {
    private const val PREFS_NAME = "applock_prefs"
    private const val KEY_PIN = "pin"
    private const val KEY_LOCKED_APPS = "locked_apps"
    private const val KEY_PENALTY_ENTRIES = "penalty_entries"
    private const val KEY_PENALTY_HOURS = "penalty_hours"
    private const val KEY_LAST_RESET_DAY = "last_reset_day"
    private const val KEY_RESTRICTED_UNTIL = "restricted_until"

    private val gson = Gson()

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ── PIN ──────────────────────────────────────────────────────────────────

    fun getPin(ctx: Context): String = prefs(ctx).getString(KEY_PIN, "") ?: ""
    fun setPin(ctx: Context, pin: String) = prefs(ctx).edit().putString(KEY_PIN, pin).apply()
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

    // Ao remover, registra punição ativa separadamente
    fun removeLockedApp(ctx: Context, packageName: String) {
        val app = getLockedApp(ctx, packageName) ?: return
        val penaltyMs = getPenaltyHours(ctx) * 60 * 60 * 1000L
        addPenaltyEntry(ctx, PenaltyEntry(
            packageName = packageName,
            appName = app.appName,
            penaltyUntil = System.currentTimeMillis() + penaltyMs
        ))
        val apps = getLockedApps(ctx).filter { it.packageName != packageName }
        saveLockedApps(ctx, apps)
    }

    // ── Punições ativas (apps removidos em período de bloqueio) ───────────────

    fun getPenaltyEntries(ctx: Context): MutableList<PenaltyEntry> {
        val json = prefs(ctx).getString(KEY_PENALTY_ENTRIES, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<PenaltyEntry>>() {}.type
        return gson.fromJson(json, type) ?: mutableListOf()
    }

    private fun savePenaltyEntries(ctx: Context, entries: List<PenaltyEntry>) {
        prefs(ctx).edit().putString(KEY_PENALTY_ENTRIES, gson.toJson(entries)).apply()
    }

    private fun addPenaltyEntry(ctx: Context, entry: PenaltyEntry) {
        val entries = getPenaltyEntries(ctx)
        val idx = entries.indexOfFirst { it.packageName == entry.packageName }
        if (idx >= 0) entries[idx] = entry else entries.add(entry)
        savePenaltyEntries(ctx, entries)
    }

    fun clearExpiredPenalties(ctx: Context) {
        val now = System.currentTimeMillis()
        val entries = getPenaltyEntries(ctx).filter { it.penaltyUntil > now }
        savePenaltyEntries(ctx, entries)
    }

    fun clearPenaltyEntry(ctx: Context, packageName: String) {
        val entries = getPenaltyEntries(ctx).filter { it.packageName != packageName }
        savePenaltyEntries(ctx, entries)
    }

    // Só pro restore de backup: repõe as punições pendentes como vieram do
    // snapshot, sem passar pela lógica de "adicionar" (que é pra remoções novas).
    fun restorePenaltyEntries(ctx: Context, entries: List<PenaltyEntry>) =
        savePenaltyEntries(ctx, entries)

    fun getPenaltyEntry(ctx: Context, packageName: String): PenaltyEntry? =
        getPenaltyEntries(ctx).find { it.packageName == packageName }

    // ── Penalidade ────────────────────────────────────────────────────────────

    fun getPenaltyHours(ctx: Context): Int = prefs(ctx).getInt(KEY_PENALTY_HOURS, 2)
    fun setPenaltyHours(ctx: Context, h: Int) = prefs(ctx).edit().putInt(KEY_PENALTY_HOURS, h).apply()

    // ── Modo restrito ─────────────────────────────────────────────────────────
    // Tem prazo escolhido pelo usuário (ex.: 3 dias) guardado como timestamp de
    // término. Enquanto não vencer, não existe função pra desativar pela UI: só
    // dá pra adicionar apps novos à lista, nunca afrouxar o que já configurou.
    // Depois que vence, volta a ser editável sozinho, sem precisar de ação manual.

    fun getRestrictedUntil(ctx: Context): Long = prefs(ctx).getLong(KEY_RESTRICTED_UNTIL, 0L)

    fun isRestrictedMode(ctx: Context): Boolean = getRestrictedUntil(ctx) > System.currentTimeMillis()

    fun activateRestrictedMode(ctx: Context, durationMs: Long) {
        setRestrictedUntilRaw(ctx, System.currentTimeMillis() + durationMs)
    }

    // Só pro restore de backup: preserva o prazo original em vez de reiniciar a
    // contagem quando o app é reinstalado no meio da janela do modo restrito.
    fun setRestrictedUntilRaw(ctx: Context, untilMillis: Long) =
        prefs(ctx).edit().putLong(KEY_RESTRICTED_UNTIL, untilMillis).apply()

    // ── Reset diário ──────────────────────────────────────────────────────────

    fun getLastResetDay(ctx: Context): String = prefs(ctx).getString(KEY_LAST_RESET_DAY, "") ?: ""
    fun setLastResetDay(ctx: Context, day: String) = prefs(ctx).edit().putString(KEY_LAST_RESET_DAY, day).apply()

    // ── Navegadores (bloqueio automático em modo restrito) ───────────────────
    // Detecta qualquer app capaz de abrir links http/https — é assim que o
    // próprio Android decide quem aparece como "navegador padrão", então pega
    // Chrome, Firefox, navegador da MIUI, qualquer um que for instalado depois.

    private var browserPkgsCache: Set<String>? = null
    private var browserPkgsCachedAt = 0L
    private const val BROWSER_CACHE_TTL_MS = 30_000L

    fun isBrowserPackage(ctx: Context, packageName: String): Boolean {
        val now = System.currentTimeMillis()
        if (browserPkgsCache == null || now - browserPkgsCachedAt > BROWSER_CACHE_TTL_MS) {
            browserPkgsCache = try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))
                ctx.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    .map { it.activityInfo.packageName }
                    .toSet()
            } catch (e: Exception) {
                emptySet()
            }
            browserPkgsCachedAt = now
        }
        return packageName in (browserPkgsCache ?: emptySet())
    }

    // ── Configurações/Segurança/instalador (bloqueio automático em modo restrito) ──
    // Sem isso, dava pra correr até o Configurações, desativar o Device Admin e
    // desinstalar o TBE antes de qualquer tela de bloqueio aparecer. Com isso,
    // abrir qualquer um desses já dispara o bloqueio e tranca a tela na hora,
    // igual um app comum da lista.
    private val systemConfigPackages = setOf(
        "com.android.settings",
        "com.miui.securitycenter",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.vending"
    )

    fun isSystemConfigPackage(packageName: String): Boolean = packageName in systemConfigPackages

    // ── Helpers ───────────────────────────────────────────────────────────────

    fun isLocked(ctx: Context, packageName: String): Boolean {
        val now = System.currentTimeMillis()
        // Verifica punição ativa (app foi removido mas ainda está em bloqueio)
        val penalty = getPenaltyEntry(ctx, packageName)
        if (penalty != null && penalty.penaltyUntil > now) return true

        // Modo restrito bloqueia todo navegador automaticamente — sem isso seria
        // fácil contornar o bloqueio de um app abrindo a versão web dele.
        if (isRestrictedMode(ctx) && isBrowserPackage(ctx, packageName)) return true

        // Modo restrito também bloqueia Configurações/Segurança/instalador —
        // sem isso dava pra desativar o Device Admin e desinstalar o TBE.
        if (isRestrictedMode(ctx) && isSystemConfigPackage(packageName)) return true

        val app = getLockedApp(ctx, packageName) ?: return false
        return when (app.blockType) {
            BlockType.TOTAL -> true
            BlockType.TIME_LIMIT -> app.usedTodayMinutes >= app.dailyLimitMinutes
        }
    }

    fun addUsageMinutes(ctx: Context, packageName: String, minutes: Int) {
        val app = getLockedApp(ctx, packageName) ?: return
        updateLockedApp(ctx, app.copy(usedTodayMinutes = app.usedTodayMinutes + minutes))
    }

    fun resetDailyUsage(ctx: Context) {
        val apps = getLockedApps(ctx).map { it.copy(usedTodayMinutes = 0) }
        saveLockedApps(ctx, apps)
        clearExpiredPenalties(ctx)
    }
}
