package com.applock

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * Ativar este Device Admin é o que faz o botão "Desinstalar" do Android
 * ficar desabilitado para o TBE — sem isso, qualquer app pode ser
 * removido normalmente pelas Configurações, não importa o que o app faça
 * em memória.
 */
class AppDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
    }

    // Mensagem mostrada pelo sistema quando o usuário tenta desativar o admin
    // (passo obrigatório antes de conseguir desinstalar o app).
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Desativar isso permite desinstalar o TBE. Tem certeza?"
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
    }
}
