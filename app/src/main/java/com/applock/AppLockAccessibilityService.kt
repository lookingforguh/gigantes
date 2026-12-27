package com.applock

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.applock.data.AppLockPrefs

class AppLockAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var isRunning = false

        // Exceção temporária para telas de permissão solicitadas pelo próprio app
        @Volatile
        var allowedSettingsUntil = 0L

        fun allowSettingsTemporarily(durationMs: Long = 20_000L) {
            allowedSettingsUntil = System.currentTimeMillis() + durationMs
        }
    }

    private var lastShownAt = 0L
    private var lastShownPackage = ""

    private var packageToForceStop: String? = null
    private var forceStopStartedAt = 0L
    private var clickedFirstButton = false

    private val handler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        // 1. Fluxo automático de "Forçar parada"
        if (packageToForceStop != null) {
            if (System.currentTimeMillis() - forceStopStartedAt > 3500) {
                finishAndShutdown(packageToForceStop!!)
                return
            }
            handleForceStopFlow(event)
            return
        }

        // 2. Detecção em tempo real do app bloqueado
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                tryLock(event.packageName?.toString())
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                val visible = windows ?: return
                for (window in visible) {
                    val pkg = window.root?.packageName?.toString()
                    if (tryLock(pkg)) break
                }
            }
        }
    }

    private fun tryLock(pkg: String?): Boolean {
        if (pkg == null) return false
        if (pkg == packageName) return false

        // Libera o acesso às Configurações se o próprio app acabou de pedir uma permissão
        if (System.currentTimeMillis() < allowedSettingsUntil &&
            (pkg == "com.android.settings" || pkg == "com.miui.securitycenter")
        ) {
            return false
        }

        if (pkg == "com.android.systemui" || pkg == "com.android.settings" || pkg == "com.miui.securitycenter") return false
        if (!AppLockPrefs.isLocked(this, pkg)) return false

        val now = System.currentTimeMillis()
        if (pkg == lastShownPackage && now - lastShownAt < 2000) return false
        lastShownPackage = pkg
        lastShownAt = now

        packageToForceStop = pkg
        forceStopStartedAt = now
        clickedFirstButton = false

        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
        }
        startActivity(settingsIntent)
        return true
    }

    private fun handleForceStopFlow(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return
        val pkgName = event.packageName?.toString() ?: ""

        if (pkgName != "com.miui.securitycenter" && pkgName != "com.android.settings") return

        if (!clickedFirstButton) {
            if (clickNodeByText(root, listOf("Forçar parada", "Force stop"))) {
                clickedFirstButton = true
            }
        } else {
            if (clickNodeByText(root, listOf("OK", "Forçar parada", "Force stop"))) {
                val targetPkg = packageToForceStop ?: return
                finishAndShutdown(targetPkg)
            }
        }
    }

    private fun clickNodeByText(root: AccessibilityNodeInfo, texts: List<String>): Boolean {
        for (text in texts) {
            val nodes = root.findAccessibilityNodeInfosByText(text)
            for (node in nodes) {
                var clickableNode: AccessibilityNodeInfo? = node
                while (clickableNode != null && !clickableNode.isClickable) {
                    clickableNode = clickableNode.parent
                }
                if (clickableNode != null && clickableNode.isEnabled) {
                    clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return true
                }
            }
        }
        return false
    }

    private fun finishAndShutdown(pkg: String) {
        packageToForceStop = null
        clickedFirstButton = false

        // Volta para a tela inicial
        performGlobalAction(GLOBAL_ACTION_HOME)

        // Abre a tela de bloqueio do app por baixo
        val intent = Intent(this, LockScreenActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("locked_package", pkg)
        }
        startActivity(intent)

        // Abre o menu de desligamento do sistema e desliza para desligar
        handler.postDelayed({
            performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)

            handler.postDelayed({
                performSwipeUpToShutdown()
            }, 500)
        }, 150)
    }

    private fun performSwipeUpToShutdown() {
        val metrics = resources.displayMetrics
        val centerX = metrics.widthPixels / 2f
        val startY = metrics.heightPixels * 0.50f
        val endY = metrics.heightPixels * 0.25f

        val swipePath = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(swipePath, 0, 300))
            .build()

        dispatchGesture(gesture, null, null)
    }

    override fun onInterrupt() {}
}
