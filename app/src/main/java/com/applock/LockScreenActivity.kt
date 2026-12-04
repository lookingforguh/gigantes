package com.applock

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import com.applock.data.AppLockPrefs

class LockScreenActivity : Activity() {

    private var lockedPackage = ""
    private var entered = StringBuilder()
    private lateinit var dotsViews: List<TextView>
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Mostra mesmo com tela bloqueada
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        lockedPackage = intent.getStringExtra("locked_package") ?: ""
        setContentView(buildLayout())
    }

    override fun onBackPressed() {
        // Bloqueia o botão voltar — vai para home
        val home = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
            addCategory(android.content.Intent.CATEGORY_HOME)
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
    }

    private fun buildLayout(): android.view.View {
        val ctx = this
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(48, 80, 48, 80)
            setBackgroundColor(0xFF111111.toInt())
        }

        // Título
        root.addView(TextView(ctx).apply {
            text = "AppLocker"
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = android.view.Gravity.CENTER
        })

        root.addView(android.view.View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1,24) })

        // Status / mensagem de erro
        statusText = TextView(ctx).apply {
            text = "Digite a senha"
            textSize = 14f
            setTextColor(0xFFAAAAAA.toInt())
            gravity = android.view.Gravity.CENTER
        }
        root.addView(statusText)

        root.addView(android.view.View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1,24) })

        // Dots
        val dotsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
        }
        val dotList = mutableListOf<TextView>()
        repeat(6) {
            val dot = TextView(ctx).apply {
                text = "○"
                textSize = 24f
                setTextColor(0xFF555555.toInt())
                setPadding(10, 0, 10, 0)
            }
            dotList.add(dot)
            dotsRow.addView(dot)
        }
        dotsViews = dotList
        root.addView(dotsRow)

        root.addView(android.view.View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1,40) })

        // Numpad
        val numpad = GridLayout(ctx).apply {
            columnCount = 3
            rowCount = 4
        }
        val keys = listOf("1","2","3","4","5","6","7","8","9","","0","⌫")
        keys.forEachIndexed { i, k ->
            val btn = Button(ctx).apply {
                text = k
                textSize = 20f
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(if (k.isEmpty()) 0x00000000.toInt() else 0xFF222222.toInt())
                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    height = GridLayout.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(i % 3, 1f)
                    rowSpec = GridLayout.spec(i / 3)
                    setMargins(6, 6, 6, 6)
                }
                layoutParams = lp
                if (k.isNotEmpty()) {
                    setOnClickListener { onKey(k) }
                }
            }
            numpad.addView(btn)
        }
        root.addView(numpad)

        return root
    }

    private fun onKey(key: String) {
        if (key == "⌫") {
            if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1)
        } else {
            if (entered.length < 6) entered.append(key)
        }
        updateDots()

        // Verifica senha quando tiver pelo menos 4 dígitos e aguarda mais entrada
        if (entered.length >= 4) {
            val pin = AppLockPrefs.getPin(this)
            if (entered.toString() == pin) {
                onCorrectPin()
            } else if (entered.length == pin.length) {
                onWrongPin()
            }
        }
    }

    private fun updateDots() {
        dotsViews.forEachIndexed { i, dot ->
            dot.text = if (i < entered.length) "●" else "○"
            dot.setTextColor(if (i < entered.length) 0xFFFFFFFF.toInt() else 0xFF555555.toInt())
        }
    }

    private fun onCorrectPin() {
        // Registra desbloqueio → reseta/inicia timer de 2h
        AppLockPrefs.registerUnlock(this, lockedPackage)
        statusText.text = "Desbloqueado por 2 horas"
        statusText.setTextColor(0xFF4CAF50.toInt())
        window.decorView.postDelayed({ finish() }, 800)
    }

    private fun onWrongPin() {
        statusText.text = "Senha incorreta"
        statusText.setTextColor(0xFFEF5350.toInt())
        entered.clear()
        updateDots()
        window.decorView.postDelayed({
            statusText.text = "Digite a senha"
            statusText.setTextColor(0xFFAAAAAA.toInt())
        }, 1200)
    }
}
