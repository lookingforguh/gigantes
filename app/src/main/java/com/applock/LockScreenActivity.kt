package com.applock

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.*

class LockScreenActivity : Activity() {

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val keepOnTopRunnable = object : Runnable {
        override fun run() {
            // Garante que a tela de bloqueio fica sempre em cima (anti-split e anti-recents)
            window.decorView.bringToFront()
            handler.postDelayed(this, 150)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        setContentView(buildLayout())
        handler.post(keepOnTopRunnable)
    }

    override fun onResume() {
        super.onResume()
        // Volta pro topo sempre que retomar (ex: saiu pelo recents e voltou)
        handler.post(keepOnTopRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(keepOnTopRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(keepOnTopRunnable)
    }

    override fun onBackPressed() {
        // Botão voltar → vai pra home em vez de abrir o app bloqueado
        val home = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
            addCategory(android.content.Intent.CATEGORY_HOME)
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
    }

    private fun buildLayout(): android.view.View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 80, 48, 80)
            setBackgroundColor(Color.parseColor("#0F0F0F"))
        }

        // Ícone de cadeado
        root.addView(TextView(this).apply {
            text = "🔒"
            textSize = 56f
            gravity = Gravity.CENTER
        })

        root.addView(spacer(24))

        root.addView(TextView(this).apply {
            text = "App bloqueado"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })

        root.addView(spacer(12))

        root.addView(TextView(this).apply {
            text = "Este app está bloqueado pelo TBE."
            textSize = 14f
            setTextColor(Color.parseColor("#888888"))
            gravity = Gravity.CENTER
        })

        root.addView(spacer(48))

        // Botão voltar
        root.addView(Button(this).apply {
            text = "← Voltar"
            textSize = 15f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * resources.displayMetrics.density
                setColor(Color.parseColor("#222222"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 130
            )
            setOnClickListener { onBackPressed() }
        })

        return root
    }

    private fun spacer(dp: Int) = android.view.View(this).apply {
        val px = (dp * resources.displayMetrics.density).toInt()
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px)
    }
}
