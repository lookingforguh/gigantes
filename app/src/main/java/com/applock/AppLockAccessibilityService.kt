package com.applock

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.applock.data.AppLockPrefs

/**
 * Detecta troca de app em tempo real (evento do sistema, não polling).
 * Muito mais rápido que ficar perguntando pro UsageStatsManager a cada
 * 200ms — aqui o Android avisa no instante em que uma nova janela assume
 * o foreground.
 *
 * TYPE_WINDOW_STATE_CHANGED sozinho só cobre a janela "ativa" principal.
 * Janela flutuante/mini-janela (HyperOS, MIUI) e split-screen abrem o app
 * numa janela que nem sempre vira "a ativa" pro Android — então esse evento
 * nunca dispara e o app passa reto pelo bloqueio. Por isso também escutamos
 * TYPE_WINDOWS_CHANGED e olhamos TODAS as janelas visíveis na tela, não só
 * a que está em foco.
 */
class AppLockAccessibilityService : AccessibilityService() {

    private var lastShownAt = 0L
    private var lastShownPackage = ""

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                tryLock(event.packageName?.toString())
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                // Varre todas as janelas na tela (inclui janela flutuante, PiP,
                // split-screen) — cobre o caso que o evento acima não pega.
                val visible = windows ?: return
                for (window in visible) {
                    val pkg = window.root?.packageName?.toString()
                    if (tryLock(pkg)) break
                }
            }
        }
    }

    /** @return true se mostrou a tela de bloqueio pra esse pacote. */
    private fun tryLock(pkg: String?): Boolean {
        if (pkg == null) return false
        if (pkg == packageName) return false // o próprio TBE
        if (pkg == "com.android.systemui") return false
        if (!AppLockPrefs.isLocked(this, pkg)) return false

        val now = System.currentTimeMillis()
        // Evita relançar a tela de bloqueio em loop pro mesmo app em menos de 400ms
        if (pkg == lastShownPackage && now - lastShownAt < 400) return false
        lastShownPackage = pkg
        lastShownAt = now

        val intent = Intent(this, LockScreenActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("locked_package", pkg)
        }
        startActivity(intent)
        // Trava o aparelho inteiro na hora — depois da tela "BLOQUEADO", o
        // usuário cai na tela de desbloqueio real do Android (PIN/digital/
        // padrão), não só na home. Desencoraja muito mais do que só voltar
        // pra home sozinho.
        DeviceLockHelper.lockScreenNow(this)
        return true
    }

    override fun onInterrupt() {}
}
