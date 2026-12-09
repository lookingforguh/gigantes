package com.applock

import android.app.admin.DevicePolicyManager
import android.content.Context

/**
 * Trava a tela do aparelho inteiro (igual apertar o botão de ligar) no
 * instante em que um app bloqueado é aberto — além da tela "BLOQUEADO" do
 * TBE, o usuário cai direto na tela de desbloqueio REAL do Android (PIN,
 * padrão, digital, o que ele tiver configurado) pra conseguir usar
 * qualquer coisa de novo.
 *
 * Usa DevicePolicyManager.lockNow(), que só funciona porque o Device Admin
 * do TBE já declara a política force-lock (device_admin_policies.xml). Não
 * precisa de root nem de nenhuma permissão extra.
 */
object DeviceLockHelper {
    fun lockScreenNow(ctx: Context) {
        try {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.lockNow()
        } catch (e: Exception) {
            // Sem Device Admin ativo (usuário ainda não concedeu, ou
            // desativou), ou falha momentânea do sistema — nunca deve
            // travar o resto da detecção/bloqueio.
        }
    }
}
