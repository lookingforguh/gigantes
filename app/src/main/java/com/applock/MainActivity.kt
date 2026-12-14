package com.applock

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.applock.data.*
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {

    // ── Cores ──────────────────────────────────────────────────────────────────
    private val cBg       = Color.parseColor("#0F0F0F")
    private val cSurface  = Color.parseColor("#1A1A1A")
    private val cCard     = Color.parseColor("#222222")
    private val cPrimary  = Color.parseColor("#4CAF50")
    private val cDanger   = Color.parseColor("#EF5350")
    private val cText     = Color.parseColor("#FFFFFF")
    private val cSubtext  = Color.parseColor("#888888")
    private val cBorder   = Color.parseColor("#333333")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = cBg
        checkPermissions()
    }

    // ── Fluxo de permissões ───────────────────────────────────────────────────

    private fun checkPermissions() {
        // Acesso a arquivos primeiro: é dele que depende checar se existe um
        // backup pra restaurar — sem essa permissão nem dá pra enxergar o arquivo.
        if (!hasBackupPermission()) {
            askBackupPermission()
            return
        }
        if (!AppLockPrefs.hasPin(this)) {
            if (BackupManager.hasBackup() && BackupManager.restoreFromBackup(this)) {
                Toast.makeText(this, "Configuração anterior restaurada ✅", Toast.LENGTH_LONG).show()
                // cai pro resto do fluxo (usage stats, overlay etc.) com o PIN já restaurado
            } else {
                showSetPin()
                return
            }
        }
        when {
            !hasUsageStatsPermission()  -> askUsageStats()
            !hasAccessibilityPermission() -> askAccessibility()
            !hasDeviceAdminPermission() -> askDeviceAdmin()
            !hasBatteryOptimizationExemption() -> askBatteryOptimization()
            // Em modo restrito não dá pra mexer em nada mesmo, então o PIN de
            // entrada vira atrito sem função — pula direto pra tela principal.
            AppLockPrefs.isRestrictedMode(this) -> { unlocked = true; showMain() }
            else -> if (!showingPin) showUnlockPin()
        }
    }

    private fun hasUsageStatsPermission(): Boolean {
        val ops = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(), packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun askUsageStats() {
        Toast.makeText(this, "Ative o acesso ao uso de apps para o TBE", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    // ── Acessibilidade (detecção instantânea de troca de app) ────────────────

    private fun hasAccessibilityPermission(): Boolean {
        val expected = "$packageName/${AppLockAccessibilityService::class.java.canonicalName}"
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        return enabled.split(":").any { it.equals(expected, ignoreCase = true) }
    }

    private fun askAccessibility() {
        Toast.makeText(
            this,
            "Ative o TBE em Serviços de Acessibilidade para o bloqueio ser instantâneo",
            Toast.LENGTH_LONG
        ).show()
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    // ── Device Admin (impede desinstalar o app) ──────────────────────────────

    private fun deviceAdminComponent() = ComponentName(this, AppDeviceAdminReceiver::class.java)

    private fun hasDeviceAdminPermission(): Boolean {
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(deviceAdminComponent())
    }

    private fun askDeviceAdmin() {
        Toast.makeText(
            this,
            "Ative a proteção do TBE pra ele não poder ser desinstalado",
            Toast.LENGTH_LONG
        ).show()
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, deviceAdminComponent())
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Isso impede que o TBE seja desinstalado sem antes desativar esta permissão."
            )
        }
        startActivity(intent)
    }

    // ── Ignorar otimização de bateria (impede o sistema matar o serviço) ─────

    private fun hasBatteryOptimizationExemption(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun askBatteryOptimization() {
        Toast.makeText(
            this,
            "Permita que o TBE ignore a otimização de bateria pra não ser encerrado",
            Toast.LENGTH_LONG
        ).show()
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    // ── Acesso a arquivos (backup que sobrevive a desinstalar/reinstalar) ────

    private fun hasBackupPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun askBackupPermission() {
        Toast.makeText(
            this,
            "Permita acesso a todos os arquivos pro TBE conseguir voltar bloqueado se for reinstalado",
            Toast.LENGTH_LONG
        ).show()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 7001)
        }
    }

    private var unlocked = false
    private var showingPin = false  // evita redesenhar PIN se já está na tela dele

    override fun onStop() {
        super.onStop()
        unlocked = false   // exige PIN ao voltar pro app
        showingPin = false // libera pra redesenhar na próxima abertura
    }

    override fun onResume() {
        super.onResume()
        if (!unlocked) checkPermissions()
    }

    // ── Tela: validar PIN ao abrir o app ─────────────────────────────────────

    private fun showUnlockPin() {
        var entered = StringBuilder()
        lateinit var dots: List<TextView>
        lateinit var status: TextView

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 80, 48, 48)
            setBackgroundColor(cBg)
        }

        root.addView(TextView(this).apply {
            text = "TBE"
            textSize = 28f
            setTextColor(cPrimary)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(spacer(8))
        root.addView(TextView(this).apply {
            text = "Digite sua senha"
            textSize = 16f
            setTextColor(cText)
            gravity = Gravity.CENTER
        })
        root.addView(spacer(8))

        status = TextView(this).apply {
            text = " "
            textSize = 13f
            setTextColor(cDanger)
            gravity = Gravity.CENTER
        }
        root.addView(status)
        root.addView(spacer(32))

        val dotsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val dotList = mutableListOf<TextView>()
        repeat(6) {
            val d = TextView(this).apply {
                text = "○"; textSize = 22f
                setTextColor(cBorder); setPadding(12, 0, 12, 0)
            }
            dotList.add(d); dotsRow.addView(d)
        }
        dots = dotList
        root.addView(dotsRow)
        root.addView(spacer(40))

        fun updateDots() = dots.forEachIndexed { i, d ->
            d.text = if (i < entered.length) "●" else "○"
            d.setTextColor(if (i < entered.length) cPrimary else cBorder)
        }

        val numpad = GridLayout(this).apply { columnCount = 3; rowCount = 4 }
        listOf("1","2","3","4","5","6","7","8","9","✓","0","⌫").forEachIndexed { i, k ->
            numpad.addView(Button(this).apply {
                text = k; textSize = 22f
                setTextColor(if (k == "✓") Color.WHITE else cText)
                background = rippleBg(when (k) {
                    "✓" -> cPrimary
                    "⌫" -> Color.parseColor("#2A2A2A")
                    else -> cCard
                }, 16f)
                val lp = GridLayout.LayoutParams().apply {
                    width = 0; height = 150
                    columnSpec = GridLayout.spec(i % 3, 1f)
                    rowSpec = GridLayout.spec(i / 3)
                    setMargins(8, 8, 8, 8)
                }
                layoutParams = lp
                setOnClickListener {
                    when (k) {
                        "⌫" -> { if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1); updateDots() }
                        "✓" -> {
                            if (entered.toString() == AppLockPrefs.getPin(this@MainActivity)) {
                                unlocked = true
                                showMain()
                            } else {
                                status.text = "Senha incorreta"
                                entered.clear()
                                updateDots()
                            }
                        }
                        else -> { if (entered.length < 6) entered.append(k); updateDots() }
                    }
                }
            })
        }
        root.addView(numpad)
        showingPin = true
        setContentView(root)
    }

    // ── Tela: definir PIN ─────────────────────────────────────────────────────

    private fun showSetPin() {
        showingPin = true
        setContentView(buildPinScreen())
    }

    private fun buildPinScreen(): View {
        var entered = StringBuilder()
        lateinit var dots: List<TextView>
        lateinit var status: TextView

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 80, 48, 48)
            setBackgroundColor(cBg)
        }

        root.addView(TextView(this).apply {
            text = "TBE"
            textSize = 28f
            setTextColor(cPrimary)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(spacer(8))
        root.addView(TextView(this).apply {
            text = "Crie sua senha"
            textSize = 16f
            setTextColor(cText)
            gravity = Gravity.CENTER
        })
        root.addView(spacer(8))

        status = TextView(this).apply {
            text = "Mínimo 4 dígitos — pressione ✓ para confirmar"
            textSize = 12f
            setTextColor(cSubtext)
            gravity = Gravity.CENTER
        }
        root.addView(status)
        root.addView(spacer(32))

        // Bolinhas
        val dotsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val dotList = mutableListOf<TextView>()
        repeat(6) {
            val d = TextView(this).apply {
                text = "○"; textSize = 22f
                setTextColor(cBorder); setPadding(12, 0, 12, 0)
            }
            dotList.add(d); dotsRow.addView(d)
        }
        dots = dotList
        root.addView(dotsRow)
        root.addView(spacer(40))

        fun updateDots() = dots.forEachIndexed { i, d ->
            d.text = if (i < entered.length) "●" else "○"
            d.setTextColor(if (i < entered.length) cPrimary else cBorder)
        }

        // Numpad
        val numpad = GridLayout(this).apply { columnCount = 3; rowCount = 4 }
        listOf("1","2","3","4","5","6","7","8","9","✓","0","⌫").forEachIndexed { i, k ->
            numpad.addView(Button(this).apply {
                text = k; textSize = 22f
                setTextColor(if (k == "✓") Color.WHITE else cText)
                background = rippleBg(
                    when (k) {
                        "✓" -> cPrimary
                        "⌫" -> Color.parseColor("#2A2A2A")
                        else -> cCard
                    }, 16f
                )
                val lp = GridLayout.LayoutParams().apply {
                    width = 0; height = 150
                    columnSpec = GridLayout.spec(i % 3, 1f)
                    rowSpec = GridLayout.spec(i / 3)
                    setMargins(8, 8, 8, 8)
                }
                layoutParams = lp
                setOnClickListener {
                    when (k) {
                        "⌫" -> { if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1); updateDots() }
                        "✓" -> {
                            if (entered.length >= 4) {
                                AppLockPrefs.setPin(this@MainActivity, entered.toString())
                                BackupManager.saveSnapshot(this@MainActivity)
                                checkPermissions()
                            } else {
                                status.text = "Mínimo 4 dígitos"
                                status.setTextColor(cDanger)
                            }
                        }
                        else -> { if (entered.length < 6) entered.append(k); updateDots() }
                    }
                }
            })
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
            setBackgroundColor(cBg)
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(cSurface)
            setPadding(32, 48, 32, 24)
        }
        header.addView(TextView(this).apply {
            text = "TBE"
            textSize = 20f
            setTextColor(cPrimary)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "⚙"
            textSize = 20f
            setTextColor(cSubtext)
            setPadding(16, 8, 16, 8)
            setOnClickListener { showConfig() }
        })
        root.addView(header)

        // Divisor
        root.addView(View(this).apply {
            setBackgroundColor(cBorder)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })

        // Lista
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
        }
        refreshAppList(list)
        scroll.addView(list)
        root.addView(scroll)

        // Botão adicionar
        val addArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cSurface)
            setPadding(24, 16, 24, 32)
        }
        addArea.addView(View(this).apply {
            setBackgroundColor(cBorder)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })
        addArea.addView(spacer(16))
        addArea.addView(Button(this).apply {
            text = "+ Adicionar app"
            textSize = 15f
            setTextColor(Color.WHITE)
            background = rippleBg(cPrimary, 12f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 140)
            setOnClickListener { showAddApp { showMain() } }
        })
        root.addView(addArea)
        return root
    }

    private fun refreshAppList(container: LinearLayout) {
        container.removeAllViews()
        val lockedApps = AppLockPrefs.getLockedApps(this)
        val penalties = AppLockPrefs.getPenaltyEntries(this)
        val now = System.currentTimeMillis()
        val activePenalties = penalties.filter { it.penaltyUntil > now }

        if (AppLockPrefs.isRestrictedMode(this)) {
            val remaining = formatRemaining(AppLockPrefs.getRestrictedUntil(this) - now)
            container.addView(TextView(this).apply {
                text = "🔒 Modo restrito — libera em $remaining • navegadores bloqueados"
                textSize = 12f
                setTextColor(cSubtext)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 20)
            })
        }

        if (lockedApps.isEmpty() && activePenalties.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "Nenhum app bloqueado ainda.\nToque em + para adicionar."
                textSize = 14f
                setTextColor(cSubtext)
                gravity = Gravity.CENTER
                setPadding(0, 80, 0, 0)
            })
            return
        }

        // Apps bloqueados ativos
        lockedApps.forEach { app ->
            container.addView(appCard(
                name = app.appName,
                sub = when (app.blockType) {
                    BlockType.TOTAL -> "Bloqueio total"
                    BlockType.TIME_LIMIT -> "Hoje: ${app.usedTodayMinutes}min / ${app.dailyLimitMinutes}min"
                },
                tagColor = if (app.blockType == BlockType.TOTAL) cDanger else Color.parseColor("#FF9800"),
                // Em modo restrito não existe botão de remover: sem isso, dava pra tirar o
                // app da lista, esperar a punição passar e ele saía bloqueado de vez —
                // o que anula o sentido do modo restrito.
                showRemove = !AppLockPrefs.isRestrictedMode(this)
            ) {
                AppLockPrefs.removeLockedApp(this, app.packageName)
                BackupManager.saveSnapshot(this)
                showMain()
            })
        }

        // Apps em punição (removidos mas ainda bloqueados)
        activePenalties.forEach { penalty ->
            val remaining = TimeUnit.MILLISECONDS.toMinutes(penalty.penaltyUntil - now)
            container.addView(appCard(
                name = penalty.appName,
                sub = "Punição ativa — libera em ${remaining}min",
                tagColor = Color.parseColor("#9E9E9E"),
                showRemove = false
            ) {}
            )
        }
    }

    private fun appCard(
        name: String,
        sub: String,
        tagColor: Int,
        showRemove: Boolean,
        onRemove: () -> Unit
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20, 20, 16, 20)
            background = roundedBg(cCard, 12f)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 0, 0, 12)
            layoutParams = lp
        }
        elevate(card, 2f)

        // Tag colorida lateral
        card.addView(View(this).apply {
            background = roundedBg(tagColor, 4f)
            layoutParams = LinearLayout.LayoutParams(8, 56).apply { setMargins(0, 0, 16, 0) }
        })

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        info.addView(TextView(this).apply {
            text = name; textSize = 15f
            setTextColor(cText)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        info.addView(TextView(this).apply {
            text = sub; textSize = 12f
            setTextColor(cSubtext)
        })
        card.addView(info)

        if (showRemove) {
            card.addView(TextView(this).apply {
                text = "✕"
                textSize = 18f
                setTextColor(cDanger)
                setPadding(16, 8, 8, 8)
                setOnClickListener { onRemove() }
            })
        }
        return card
    }

    // ── Tela: adicionar app ───────────────────────────────────────────────────

    private fun showAddApp(onDone: () -> Unit) {
        // TODOS os apps instalados — não só os com ícone no launcher. Precisa de
        // QUERY_ALL_PACKAGES no manifest, senão o Android filtra a lista. Isso
        // inclui bastante coisa de sistema sem nome reconhecível — é pra isso
        // que serve o campo de busca logo abaixo.
        val installedApps: List<ApplicationInfo> = packageManager
            .getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { it.packageName != packageName }
            // com.android.systemui nunca é de fato bloqueável (o serviço de
            // acessibilidade ignora esse pacote de propósito, pra não travar a
            // própria interface do sistema) — listá-lo como "selecionável" só
            // engana quem tentar bloquear e ver que nunca funciona.
            .filter { it.packageName != "com.android.systemui" }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(cSurface)
            setPadding(16, 48, 32, 24)
        }
        header.addView(TextView(this).apply {
            text = "←"
            textSize = 22f
            setTextColor(cSubtext)
            setPadding(16, 8, 24, 8)
            setOnClickListener { onDone() }
        })
        header.addView(TextView(this).apply {
            text = "Selecionar app"
            textSize = 17f
            setTextColor(cText)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(header)

        // Campo de busca
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(cSurface)
            setPadding(28, 0, 28, 20)
        }
        searchRow.addView(TextView(this).apply {
            text = "🔍"
            textSize = 16f
            setTextColor(cSubtext)
            setPadding(0, 0, 16, 0)
        })
        val searchInput = EditText(this).apply {
            hint = "Buscar app..."
            setHintTextColor(cSubtext)
            setTextColor(cText)
            textSize = 15f
            background = null
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        searchRow.addView(searchInput)
        root.addView(searchRow)

        root.addView(View(this).apply {
            setBackgroundColor(cBorder)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })

        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
        }

        val now = System.currentTimeMillis()
        val activePenaltyPackages = AppLockPrefs.getPenaltyEntries(this)
            .filter { it.penaltyUntil > now }
            .map { it.packageName }
            .toSet()

        fun renderRows(query: String) {
            list.removeAllViews()
            val q = query.trim().lowercase()
            installedApps
                .filter { q.isEmpty() || it.loadLabel(packageManager).toString().lowercase().contains(q) }
                .forEach { info ->
                    val name = info.loadLabel(packageManager).toString()
                    val pkg = info.packageName

                    val alreadyLocked = AppLockPrefs.getLockedApp(this, pkg) != null
                    val inPenalty = pkg in activePenaltyPackages

                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(20, 18, 20, 18)
                        background = rippleBg(cCard, 12f)
                        val lp = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                        lp.setMargins(0, 0, 0, 10)
                        layoutParams = lp
                        setOnClickListener {
                            showConfigApp(pkg, name, onDone)
                        }
                    }
                    elevate(row, 1f)
                    row.addView(TextView(this).apply {
                        text = name
                        textSize = 15f
                        setTextColor(if (inPenalty) cSubtext else cText)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    // Sub-texto de punição ativa
                    if (inPenalty) {
                        val penalty = AppLockPrefs.getPenaltyEntry(this, pkg)
                        val remaining = if (penalty != null)
                            TimeUnit.MILLISECONDS.toMinutes(penalty.penaltyUntil - now) else 0
                        val sub = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
                        sub.addView(TextView(this).apply { text = name; textSize = 15f; setTextColor(cSubtext)
                            typeface = android.graphics.Typeface.DEFAULT_BOLD })
                        sub.addView(TextView(this).apply { text = "Punição — ${remaining}min restantes"
                            textSize = 11f; setTextColor(Color.parseColor("#FF9800")) })
                        // Remove o TextView de nome já adicionado acima e substitui pelo sub
                        row.removeAllViews()
                        row.addView(sub)
                    }
                    row.addView(TextView(this).apply {
                        text = when {
                            inPenalty -> "⏳"
                            alreadyLocked -> "✓"
                            else -> "›"
                        }
                        textSize = 20f
                        setTextColor(when {
                            inPenalty -> Color.parseColor("#FF9800")
                            alreadyLocked -> cPrimary
                            else -> cSubtext
                        })
                    })
                    if (alreadyLocked || inPenalty) row.alpha = 0.5f
                    list.addView(row)
                }

            if (list.childCount == 0) {
                list.addView(TextView(this).apply {
                    text = "Nenhum app encontrado."
                    textSize = 14f
                    setTextColor(cSubtext)
                    gravity = Gravity.CENTER
                    setPadding(0, 60, 0, 0)
                })
            }
        }

        renderRows("")
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = renderRows(s?.toString() ?: "")
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        scroll.addView(list)
        root.addView(scroll)
        setContentView(root)
    }

    // ── Tela: configurar app individual ──────────────────────────────────────

    private fun showConfigApp(pkg: String, appName: String, onDone: () -> Unit) {
        val existing = AppLockPrefs.getLockedApp(this, pkg)
        var selectedType = existing?.blockType ?: BlockType.TOTAL
        var selectedMinutes = existing?.dailyLimitMinutes?.takeIf { it > 0 } ?: 30
        // Modo restrito só trava apps que JÁ tinham config salva — um app novo
        // ainda pode ser configurado pela primeira vez (é o que "só adicionar" permite).
        val configLocked = AppLockPrefs.isRestrictedMode(this) && existing != null

        val root = ScrollView(this).apply { setBackgroundColor(cBg) }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 48)
        }

        inner.addView(TextView(this).apply {
            text = appName
            textSize = 20f
            setTextColor(cText)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        inner.addView(spacer(32))

        if (configLocked) {
            inner.addView(TextView(this).apply {
                text = "🔒 Modo restrito ativo — esta configuração já foi definida e não pode mais ser alterada."
                textSize = 12f
                setTextColor(cDanger)
                gravity = Gravity.CENTER
            })
            inner.addView(spacer(24))
        }

        // Tipo de bloqueio
        inner.addView(sectionLabel("Tipo de bloqueio"))
        inner.addView(spacer(12))

        val typeGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbTotal = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Bloqueio total"
            setTextColor(cText); textSize = 15f; isChecked = true
            isEnabled = !configLocked
        }
        val rbTime = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Limite de tempo diário"
            setTextColor(cText); textSize = 15f; isChecked = false
            isEnabled = !configLocked
        }
        typeGroup.addView(rbTotal)
        typeGroup.addView(rbTime)
        typeGroup.check(if (selectedType == BlockType.TIME_LIMIT) rbTime.id else rbTotal.id)
        inner.addView(typeGroup)
        inner.addView(spacer(28))

        // Seção de tempo (visível se já era TIME_LIMIT)
        val timeSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (selectedType == BlockType.TIME_LIMIT) View.VISIBLE else View.GONE
        }
        timeSection.addView(sectionLabel("Limite diário"))
        timeSection.addView(spacer(12))

        val initialH = selectedMinutes / 60
        val initialM = selectedMinutes % 60

        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val hoursInput = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(initialH.toString())
            setTextColor(cText); textSize = 20f; gravity = Gravity.CENTER
            background = roundedBg(cCard, 10f)
            isEnabled = !configLocked
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0,0,8,0) }
        }
        val minutesInput = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(initialM.toString())
            setTextColor(cText); textSize = 20f; gravity = Gravity.CENTER
            background = roundedBg(cCard, 10f)
            isEnabled = !configLocked
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(8,0,0,0) }
        }
        timeRow.addView(hoursInput)
        timeRow.addView(TextView(this).apply { text = "h"; setTextColor(cSubtext); setPadding(12,0,12,0) })
        timeRow.addView(minutesInput)
        timeRow.addView(TextView(this).apply { text = "min"; setTextColor(cSubtext); setPadding(12,0,0,0) })
        timeSection.addView(timeRow)

        fun readMinutes(): Int {
            val h = hoursInput.text.toString().toIntOrNull() ?: 0
            val m = minutesInput.text.toString().toIntOrNull() ?: 0
            return (h * 60 + m).coerceAtLeast(1)
        }
        val timeWatcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { selectedMinutes = readMinutes() }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        }
        hoursInput.addTextChangedListener(timeWatcher)
        minutesInput.addTextChangedListener(timeWatcher)
        selectedMinutes = readMinutes()

        inner.addView(timeSection)

        typeGroup.setOnCheckedChangeListener { _, checkedId ->
            selectedType = if (checkedId == rbTotal.id) BlockType.TOTAL else BlockType.TIME_LIMIT
            timeSection.visibility = if (selectedType == BlockType.TIME_LIMIT) View.VISIBLE else View.GONE
        }

        inner.addView(spacer(40))

        inner.addView(Button(this).apply {
            text = if (configLocked) "BLOQUEADO PELO MODO RESTRITO" else "SALVAR"
            textSize = 15f
            setTextColor(Color.WHITE)
            background = rippleBg(if (configLocked) cSubtext else cPrimary, 12f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 140)
            isEnabled = !configLocked
            setOnClickListener {
                if (configLocked) return@setOnClickListener
                val newEntry = LockedApp(
                    packageName = pkg,
                    appName = appName,
                    blockType = selectedType,
                    dailyLimitMinutes = if (selectedType == BlockType.TIME_LIMIT) selectedMinutes else 0
                )
                AppLockPrefs.updateLockedApp(this@MainActivity, newEntry)
                // Se havia penalty ativa pra esse app, cancela — agora está bloqueado de novo
                AppLockPrefs.clearPenaltyEntry(this@MainActivity, pkg)
                BackupManager.saveSnapshot(this@MainActivity)
                onDone()
            }
        })

        root.addView(inner)
        setContentView(root)
    }

    // ── Tela: configurações ───────────────────────────────────────────────────

    private fun showConfig() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(cSurface)
            setPadding(16, 48, 32, 24)
        }
        header.addView(TextView(this).apply {
            text = "←"
            textSize = 22f
            setTextColor(cSubtext)
            setPadding(16, 8, 24, 8)
            setOnClickListener { showMain() }
        })
        header.addView(TextView(this).apply {
            text = "Configurações"
            textSize = 17f
            setTextColor(cText)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(header)
        root.addView(View(this).apply {
            setBackgroundColor(cBorder)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        // Mudar senha
        // Bloqueada durante o modo restrito: como a tela de PIN é pulada nesse
        // estado (nada mais pode ser alterado mesmo), deixar essa única porta
        // aberta permitiria trocar a senha sem saber a antiga — por exemplo se
        // alguém pegar o celular enquanto o restrito tá ativo.
        val restrictedNow = AppLockPrefs.isRestrictedMode(this)
        body.addView(sectionLabel("Senha do app"))
        body.addView(spacer(12))
        body.addView(Button(this).apply {
            text = if (restrictedNow) "Bloqueado pelo modo restrito" else "Alterar senha"
            textSize = 14f
            setTextColor(if (restrictedNow) cSubtext else cText)
            background = rippleBg(cCard, 12f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 120)
            isEnabled = !restrictedNow
            setOnClickListener {
                if (restrictedNow) return@setOnClickListener
                AppLockPrefs.setPin(this@MainActivity, "")
                showSetPin()
            }
        })
        body.addView(spacer(32))

        // Tempo de punição
        body.addView(sectionLabel("Tempo de punição ao remover app"))
        body.addView(spacer(12))
        val penaltyGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val currentPenalty = AppLockPrefs.getPenaltyHours(this)
        var penaltyDefaultId = -1
        listOf(1, 2, 4, 8).forEach { h ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = "${h}h"; setTextColor(cText); textSize = 15f; tag = h
            }
            if (h == currentPenalty) penaltyDefaultId = rb.id
            penaltyGroup.addView(rb)
        }
        if (penaltyDefaultId != -1) penaltyGroup.check(penaltyDefaultId)
        penaltyGroup.setOnCheckedChangeListener { group, checkedId ->
            val h = (group.findViewById<RadioButton>(checkedId)?.tag as? Int) ?: 2
            AppLockPrefs.setPenaltyHours(this@MainActivity, h)
            BackupManager.saveSnapshot(this@MainActivity)
        }
        body.addView(penaltyGroup)
        body.addView(spacer(32))

        // Modo restrito
        val restrictedOn = AppLockPrefs.isRestrictedMode(this)
        body.addView(sectionLabel("Modo restrito"))
        body.addView(spacer(12))

        if (restrictedOn) {
            val remaining = formatRemaining(AppLockPrefs.getRestrictedUntil(this) - System.currentTimeMillis())
            body.addView(TextView(this).apply {
                text = "🔒 Ativo — libera sozinho em $remaining"
                textSize = 14f
                setTextColor(cPrimary)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            body.addView(spacer(8))
            body.addView(TextView(this).apply {
                text = "Enquanto não vencer o prazo, os apps já configurados, todo navegador e o " +
                    "Configurações/Segurança/Play Store ficam travados — sem exceção, sem opção " +
                    "de desligar antes da hora."
                textSize = 12f
                setTextColor(cSubtext)
            })
        } else {
            body.addView(TextView(this).apply {
                text = "Escolha por quanto tempo travar a configuração atual. Depois de ativar, " +
                    "não dá mais pra mudar o tipo de bloqueio nem o tempo dos apps já configurados " +
                    "— só pra adicionar apps novos — e todo navegador, o Configurações, a Segurança " +
                    "e a Play Store passam a ser bloqueados na hora (fecha a brecha de correr lá e " +
                    "desinstalar). Não tem como desligar antes do prazo acabar — e mesmo assim, " +
                    "Modo Seguro do Android ainda desativa qualquer app de terceiros, isso não tem " +
                    "como fechar de dentro do app."
                textSize = 12f
                setTextColor(cSubtext)
            })
            body.addView(spacer(16))

            val durationRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val daysInput = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText("3")
                setTextColor(cText); textSize = 20f; gravity = Gravity.CENTER
                background = roundedBg(cCard, 10f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0,0,8,0) }
            }
            val hoursInput = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText("0")
                setTextColor(cText); textSize = 20f; gravity = Gravity.CENTER
                background = roundedBg(cCard, 10f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(8,0,0,0) }
            }
            durationRow.addView(daysInput)
            durationRow.addView(TextView(this).apply { text = "dias"; setTextColor(cSubtext); setPadding(12,0,12,0) })
            durationRow.addView(hoursInput)
            durationRow.addView(TextView(this).apply { text = "horas"; setTextColor(cSubtext); setPadding(12,0,0,0) })
            body.addView(durationRow)
            body.addView(spacer(20))

            body.addView(Button(this).apply {
                text = "ATIVAR MODO RESTRITO"
                textSize = 14f
                setTextColor(Color.WHITE)
                background = rippleBg(cDanger, 12f)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 130)
                setOnClickListener {
                    val days = daysInput.text.toString().toLongOrNull() ?: 0
                    val hours = hoursInput.text.toString().toLongOrNull() ?: 0
                    val totalMs = (days * 24 + hours) * 60 * 60 * 1000L
                    if (totalMs <= 0) {
                        Toast.makeText(this@MainActivity, "Informe pelo menos 1 hora", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    AppLockPrefs.activateRestrictedMode(this@MainActivity, totalMs)
                    BackupManager.saveSnapshot(this@MainActivity)
                    showConfig()
                }
            })
        }

        root.addView(body)
        setContentView(root)
    }

    // ── UI helpers ────────────────────────────────────────────────────────────

    private fun roundedBg(color: Int, radiusDp: Float): GradientDrawable {
        val r = radiusDp * resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(color)
        }
    }

    // Mesma forma arredondada, mas com feedback de toque (ripple) — sem isso,
    // botão nenhum reage visualmente a um toque, o que é a maior causa de um
    // app feito na mão parecer cru.
    private fun rippleBg(color: Int, radiusDp: Float): Drawable {
        val shape = roundedBg(color, radiusDp)
        val mask = roundedBg(Color.WHITE, radiusDp)
        val rippleColor = ColorStateList.valueOf(Color.parseColor("#40FFFFFF"))
        return RippleDrawable(rippleColor, shape, mask)
    }

    private fun elevate(view: View, dp: Float = 3f) {
        view.elevation = dp * resources.displayMetrics.density
    }

    private fun formatRemaining(ms: Long): String {
        if (ms <= 0) return "0min"
        val totalMinutes = ms / 60_000
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return buildString {
            if (days > 0) append("${days}d ")
            if (days > 0 || hours > 0) append("${hours}h ")
            append("${minutes}min")
        }
    }

    private fun spacer(dp: Int) = View(this).apply {
        val px = (dp * resources.displayMetrics.density).toInt()
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px)
    }

    private fun sectionLabel(text: String) = TextView(this).apply {
        this.text = text.uppercase()
        textSize = 11f
        setTextColor(cSubtext)
        letterSpacing = 0.1f
    }

    override fun onBackPressed() {
        // Não permite voltar na tela de PIN — minimiza o app
        if (!unlocked) {
            moveTaskToBack(true)
        } else {
            // Nas sub-telas (adicionar, config app, configurações), volta pra tela principal
            showMain()
        }
    }

    companion object
}
