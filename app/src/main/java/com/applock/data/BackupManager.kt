package com.applock.data

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Guarda um snapshot do estado (PIN, apps bloqueados, modo restrito, horas de
 * punição) fora da pasta privada do app — em /storage/emulated/0/TBE/.
 *
 * A pasta privada do app (onde ficam as SharedPreferences) é apagada pelo
 * Android no momento da desinstalação, sem exceção. Armazenamento compartilhado
 * (a mesma área onde ficam Download/, DCIM/ etc.) não é tocado por uma
 * desinstalação — só some se o próprio usuário apagar manualmente. É por isso
 * que o backup precisa morar lá, e não em getFilesDir()/getExternalFilesDir().
 *
 * Isso exige a permissão "Acesso a todos os arquivos" (MANAGE_EXTERNAL_STORAGE
 * no Android 11+), que o Android também revoga na desinstalação — então depois
 * de reinstalar, o usuário precisa conceder essa permissão de novo antes do
 * app conseguir enxergar o backup e se restaurar sozinho.
 */
object BackupManager {

    private fun backupDir(): File = File(Environment.getExternalStorageDirectory(), "TBE")
    private fun backupFile(): File = File(backupDir(), "backup.json")

    fun hasBackup(): Boolean = try {
        backupFile().exists()
    } catch (e: Exception) {
        false
    }

    fun saveSnapshot(ctx: Context) {
        try {
            val dir = backupDir()
            if (!dir.exists()) dir.mkdirs()

            val json = JSONObject().apply {
                put("pin", AppLockPrefs.getPin(ctx))
                put("restrictedUntil", AppLockPrefs.getRestrictedUntil(ctx))
                put("penaltyHours", AppLockPrefs.getPenaltyHours(ctx))
                put(
                    "lockedApps",
                    JSONArray(AppLockPrefs.getLockedApps(ctx).map { app ->
                        JSONObject().apply {
                            put("packageName", app.packageName)
                            put("appName", app.appName)
                            put("blockType", app.blockType.name)
                            put("dailyLimitMinutes", app.dailyLimitMinutes)
                        }
                    })
                )
                // Punições pendentes (app removido mas ainda em contagem regressiva).
                // Sem isso, desinstalar e reinstalar durante uma punição ativa zerava
                // ela de graça — o app voltava liberado antes da hora.
                put(
                    "penaltyEntries",
                    JSONArray(AppLockPrefs.getPenaltyEntries(ctx).map { entry ->
                        JSONObject().apply {
                            put("packageName", entry.packageName)
                            put("appName", entry.appName)
                            put("penaltyUntil", entry.penaltyUntil)
                        }
                    })
                )
            }
            backupFile().writeText(json.toString())
        } catch (e: Exception) {
            // Falha de backup nunca deve travar o uso normal do app.
        }
    }

    /**
     * @return true se encontrou e restaurou um backup válido (e o chamador
     * deve pular a tela de "criar senha").
     */
    fun restoreFromBackup(ctx: Context): Boolean {
        return try {
            val file = backupFile()
            if (!file.exists()) return false
            val json = JSONObject(file.readText())

            val pin = json.optString("pin", "")
            if (pin.isEmpty()) return false

            AppLockPrefs.setPin(ctx, pin)
            // setRestrictedUntilRaw (não activateRestrictedMode) preserva o prazo
            // original — se faltavam 2 dias antes de reinstalar, continua faltando
            // 2 dias, não reinicia a contagem.
            AppLockPrefs.setRestrictedUntilRaw(ctx, json.optLong("restrictedUntil", 0L))
            AppLockPrefs.setPenaltyHours(ctx, json.optInt("penaltyHours", 2))

            val restored = mutableListOf<LockedApp>()
            json.optJSONArray("lockedApps")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    restored.add(
                        LockedApp(
                            packageName = o.getString("packageName"),
                            appName = o.getString("appName"),
                            blockType = BlockType.valueOf(o.optString("blockType", "TOTAL")),
                            dailyLimitMinutes = o.optInt("dailyLimitMinutes", 0)
                        )
                    )
                }
            }
            AppLockPrefs.saveLockedApps(ctx, restored)

            val now = System.currentTimeMillis()
            val restoredPenalties = mutableListOf<PenaltyEntry>()
            json.optJSONArray("penaltyEntries")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val until = o.optLong("penaltyUntil", 0L)
                    if (until > now) { // não recria punição que já tinha vencido
                        restoredPenalties.add(
                            PenaltyEntry(
                                packageName = o.getString("packageName"),
                                appName = o.getString("appName"),
                                penaltyUntil = until
                            )
                        )
                    }
                }
            }
            AppLockPrefs.restorePenaltyEntries(ctx, restoredPenalties)
            true
        } catch (e: Exception) {
            false
        }
    }
}
