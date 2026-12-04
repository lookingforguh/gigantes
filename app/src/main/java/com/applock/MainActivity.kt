package com.applock

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.app.AppOpsManager
import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.widget.*
import com.applock.data.*
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {

    private val dpm by lazy { getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager }
    private val adminComponent by lazy { ComponentName(this, AdminReceiver::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkPermissions()
    }

    // ── Fluxo de permissões ───────────────────────────────────────────────────

    private fun checkPermissions() {
        when {
            !AppLockPrefs.hasPin(this) -> showSetPin()
            !hasUsageStatsPermission() -> askUsageStats()
            !Settings.canDrawOverlays(this) -> askOverlay()
            !dpm.isAdminActive(adminComponent) -> askDeviceAdmin()
            else -> showMain()
        }
    }

    private fun hasUsageStatsPermission(): Boolean {
        val ops = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun askUsageStats() {
        Toast.makeText(this, "Ative o acesso ao uso de apps para o TBE", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    private fun askOverlay() {
        Toast.makeText(this, "Permita exibir sobre outros apps", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun askDeviceAdmin() {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Necessário para dificultar a desinstalação do AppLocker.")
        }
        startActivityForResult(intent, REQ_ADMIN)
    }

    override fun onResume() {
        super.onResume()
        // Verifica de novo ao voltar (usuário pode ter dado permissão)
        if (AppLockPrefs.hasPin(this) &&
            hasUsageStatsPermission() &&
            Settings.canDrawOverlays(this)) {
            if (!dpm.isAdminActive(adminComponent)) {
                askDeviceAdmin()
            } else {
                showMain()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ADMIN) showMain()
    }

    // ── Tela: definir PIN ─────────────────────────────────────────────────────

    private fun showSetPin() {
        setContentView(buildPinScreen(isSetup = true))
    }

    private fun buildPinScreen(isSetup: Boolean): View {
        var entered = StringBuilder()
        lateinit var dots: List<TextView>
        lateinit var status: TextView

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 100, 48, 48)
            setBackgroundColor(0xFF1A1A1A.toInt())
        }

        root.addView(TextView(this).apply {
            text = if (isSetup) "Crie sua senha" else "Digite a senha"
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        })
        root.addView(spacer(16))

        status = TextView(this).apply {
            text = if (isSetup) "Mínimo 4 dígitos — pressione ✓ para confirmar" else ""
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(status)
        root.addView(spacer(24))

        val dotsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val dotList = mutableListOf<TextView>()
        repeat(6) {
            val d = TextView(this).apply {
                text = "○"; textSize = 24f
                setTextColor(0xFF555555.toInt()); setPadding(10,0,10,0)
            }
            dotList.add(d); dotsRow.addView(d)
        }
        dots = dotList
        root.addView(dotsRow)
        root.addView(spacer(40))

        fun updateDots() = dots.forEachIndexed { i, d ->
            d.text = if (i < entered.length) "●" else "○"
            d.setTextColor(if (i < entered.length) 0xFFFFFFFF.toInt() else 0xFF555555.toInt())
        }

        val numpad = GridLayout(this).apply { columnCount = 3; rowCount = 4 }
        val keys = listOf("1","2","3","4","5","6","7","8","9","✓","0","⌫")
        keys.forEachIndexed { i, k ->
            val btn = Button(this).apply {
                text = k; textSize = 20f
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(when(k) {
                    "✓" -> 0xFF4CAF50.toInt()
                    "" -> 0x00000000.toInt()
                    else -> 0xFF222222.toInt()
                })
                val lp = GridLayout.LayoutParams().apply {
                    width = 0; height = GridLayout.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(i % 3, 1f)
                    rowSpec = GridLayout.spec(i / 3)
                    setMargins(6,6,6,6)
                }
                layoutParams = lp
                setOnClickListener {
                    when (k) {
                        "⌫" -> { if (entered.isNotEmpty()) entered.deleteCharAt(entered.length-1); updateDots() }
                        "✓" -> {
                            if (entered.length >= 4) {
                                AppLockPrefs.setPin(this@MainActivity, entered.toString())
                                checkPermissions()
                            } else {
                                status.text = "Mínimo 4 dígitos"
                                status.setTextColor(0xFFEF5350.toInt())
                            }
                        }
                        else -> { if (entered.length < 6) entered.append(k); updateDots() }
                    }
                }
            }
            numpad.addView(btn)
        }
        root.addView(numpad)
        return root
    }

    // ── Tela principal ────────────────────────────────────────────────────────

    private fun showMain() {
        LockService.start(this)
        setContentView(buildMainScreen())
    }

    private fun buildMainScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF111111.toInt())
        }

        // Topbar
        val topbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1E1E1E.toInt())
            setPadding(24, 32, 24, 20)
        }
        topbar.addView(TextView(this).apply {
            text = "🔒 TBE"
            textSize = 18f
            setTextColor(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topbar.addView(Button(this).apply {
            text = "⚙ Config"
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setBackgroundColor(0x00000000.toInt())
            setOnClickListener { showConfig() }
        })
        root.addView(topbar)

        // Lista de apps bloqueados
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        refreshAppList(list)
        scroll.addView(list)
        root.addView(scroll)

        // Botão adicionar
        val addBtn = Button(this).apply {
            text = "+ Adicionar app"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF333333.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 160)
            setOnClickListener { showAddApp { showMain() } }
        }
        root.addView(addBtn)
        return root
    }

    private fun refreshAppList(container: LinearLayout) {
        container.removeAllViews()
        val apps = AppLockPrefs.getLockedApps(this)
        if (apps.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "Nenhum app bloqueado ainda"
                textSize = 14f
                setTextColor(0xFF888888.toInt())
                gravity = Gravity.CENTER
                setPadding(0, 80, 0, 0)
            })
            return
        }
        apps.forEach { app ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(24, 20, 24, 20)
                setBackgroundColor(0xFF1A1A1A.toInt())
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 1, 0, 1)
                layoutParams = lp
            }

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = app.appName
                textSize = 15f
                setTextColor(0xFFFFFFFF.toInt())
            })

            val now = System.currentTimeMillis()
            val subText = when {
                app.penaltyUntil > now -> {
                    val remaining = TimeUnit.MILLISECONDS.toMinutes(app.penaltyUntil - now)
                    "Desbloqueado — trava em ${remaining}min"
                }
                app.blockType == BlockType.TOTAL -> "Bloqueio total"
                else -> "Hoje: ${app.usedTodayMinutes}min / ${app.dailyLimitMinutes}min"
            }
            info.addView(TextView(this).apply {
                text = subText
                textSize = 12f
                setTextColor(0xFF888888.toInt())
            })
            row.addView(info)

            // Botão remover
            row.addView(Button(this).apply {
                text = "✕"
                textSize = 14f
                setTextColor(0xFFEF5350.toInt())
                setBackgroundColor(0x00000000.toInt())
                setOnClickListener {
                    AppLockPrefs.removeLockedApp(this@MainActivity, app.packageName)
                    // Iniciar punição de 2h ao remover
                    val penaltyMs = AppLockPrefs.getPenaltyHours(this@MainActivity) * 60 * 60 * 1000L
                    AppLockPrefs.updateLockedApp(this@MainActivity, app.copy(
                        penaltyUntil = System.currentTimeMillis() + penaltyMs
                    ))
                    // Re-adiciona com punição ativa por 2h, depois some
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        AppLockPrefs.removeLockedApp(this@MainActivity, app.packageName)
                    }, penaltyMs)
                    showMain()
                }
            })
            container.addView(row)
        }
    }

    // ── Tela: adicionar app ───────────────────────────────────────────────────

    private fun showAddApp(onDone: () -> Unit) {
        val installedApps = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != packageName }
            .sortedBy { packageManager.getApplicationLabel(it).toString() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF111111.toInt())
        }

        // Topbar
        val topbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1E1E1E.toInt())
            setPadding(24, 32, 24, 20)
        }
        topbar.addView(Button(this).apply {
            text = "← Voltar"
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setBackgroundColor(0x00000000.toInt())
            setOnClickListener { onDone() }
        })
        topbar.addView(TextView(this).apply {
            text = "Selecionar app"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.CENTER
        })
        root.addView(topbar)

        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        installedApps.forEach { appInfo ->
            val name = packageManager.getApplicationLabel(appInfo).toString()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(24, 18, 24, 18)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 1, 0, 0)
                layoutParams = lp
                setBackgroundColor(0xFF1A1A1A.toInt())
                setOnClickListener { showConfigApp(appInfo.packageName, name, onDone) }
            }
            row.addView(TextView(this).apply {
                text = name
                textSize = 14f
                setTextColor(0xFFFFFFFF.toInt())
            })
            list.addView(row)
        }

        scroll.addView(list)
        root.addView(scroll)
        setContentView(root)
    }

    // ── Tela: configurar app individual ──────────────────────────────────────

    private fun showConfigApp(pkg: String, appName: String, onDone: () -> Unit) {
        var selectedType = BlockType.TOTAL
        var selectedMinutes = 30

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF111111.toInt())
            setPadding(32, 48, 32, 32)
        }

        root.addView(TextView(this).apply {
            text = appName
            textSize = 18f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        })
        root.addView(spacer(32))

        // Tipo de bloqueio — RadioGroup vertical com IDs gerados para funcionar corretamente
        root.addView(label("Tipo de bloqueio"))
        val typeGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbTotal = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Total"
            setTextColor(0xFFFFFFFF.toInt())
            isChecked = true
        }
        val rbTime = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Limite de tempo"
            setTextColor(0xFFFFFFFF.toInt())
            isChecked = false
        }
        typeGroup.addView(rbTotal)
        typeGroup.addView(rbTime)
        typeGroup.check(rbTotal.id) // garante que só Total começa marcado
        root.addView(typeGroup)
        root.addView(spacer(24))

        // Opções de tempo (aparecem ao selecionar "Limite de tempo")
        val timeSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        timeSection.addView(label("Limite diário"))
        val timeGroup = RadioGroup(this)
        listOf(15, 30, 60, 90, 120, 180).forEach { mins ->
            timeGroup.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = if (mins < 60) "${mins}min" else "${mins/60}h${if(mins%60>0)" ${mins%60}min" else ""}"
                setTextColor(0xFFFFFFFF.toInt())
                tag = mins
            })
        }
        // Marca 30min como padrão via check() para funcionar corretamente no grupo
        (timeGroup.getChildAt(1) as? RadioButton)?.let { timeGroup.check(it.id) }
        timeGroup.setOnCheckedChangeListener { group, checkedId ->
            val rb = group.findViewById<RadioButton>(checkedId)
            selectedMinutes = rb?.tag as? Int ?: 30
        }
        timeSection.addView(timeGroup)
        root.addView(timeSection)

        typeGroup.setOnCheckedChangeListener { _, checkedId ->
            selectedType = if (checkedId == rbTotal.id) BlockType.TOTAL else BlockType.TIME_LIMIT
            timeSection.visibility = if (selectedType == BlockType.TIME_LIMIT) View.VISIBLE else View.GONE
        }

        root.addView(spacer(32))

        // Botão salvar
        root.addView(Button(this).apply {
            text = "SALVAR"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF4CAF50.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 140)
            setOnClickListener {
                val locked = LockedApp(
                    packageName = pkg,
                    appName = appName,
                    blockType = selectedType,
                    dailyLimitMinutes = if (selectedType == BlockType.TIME_LIMIT) selectedMinutes else 0
                )
                AppLockPrefs.updateLockedApp(this@MainActivity, locked)
                onDone()
            }
        })

        setContentView(root)
    }

    // ── Tela: configurações gerais ────────────────────────────────────────────

    private fun showConfig() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF111111.toInt())
        }

        val topbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1E1E1E.toInt())
            setPadding(24, 32, 24, 20)
        }
        topbar.addView(Button(this).apply {
            text = "← Voltar"
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setBackgroundColor(0x00000000.toInt())
            setOnClickListener { showMain() }
        })
        topbar.addView(TextView(this).apply {
            text = "Configurações"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.CENTER
        })
        root.addView(topbar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        body.addView(label("Alterar senha do app"))
        body.addView(Button(this).apply {
            text = "Mudar senha"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF333333.toInt())
            setOnClickListener {
                AppLockPrefs.setPin(this@MainActivity, "")
                showSetPin()
            }
        })
        body.addView(spacer(24))

        body.addView(label("Tempo de punição (horas)"))
        val penaltyGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val currentPenalty = AppLockPrefs.getPenaltyHours(this)
        var penaltyDefaultId = -1
        listOf(1, 2, 4, 8).forEach { h ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = "${h}h"
                setTextColor(0xFFFFFFFF.toInt())
                tag = h
            }
            if (h == currentPenalty) penaltyDefaultId = rb.id
            penaltyGroup.addView(rb)
        }
        if (penaltyDefaultId != -1) penaltyGroup.check(penaltyDefaultId)
        penaltyGroup.setOnCheckedChangeListener { group, checkedId ->
            val rb = group.findViewById<RadioButton>(checkedId)
            val h = rb?.tag as? Int ?: 2
            AppLockPrefs.setPenaltyHours(this@MainActivity, h)
        }
        body.addView(penaltyGroup)
        body.addView(spacer(24))

        body.addView(label("Device Admin"))
        body.addView(TextView(this).apply {
            text = if (dpm.isAdminActive(adminComponent))
                "✅ Ativo — dificulta desinstalação" else "❌ Inativo"
            textSize = 13f
            setTextColor(0xFF888888.toInt())
        })

        root.addView(body)
        setContentView(root)
    }

    // ── Utilitários de UI ─────────────────────────────────────────────────────

    private fun spacer(dp: Int) = android.view.View(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp)
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(0xFF888888.toInt())
        setPadding(0, 0, 0, 8)
    }

    companion object {
        private const val REQ_ADMIN = 42
    }
}
