package com.applock

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.*

class LockScreenActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    private val keepOnTopRunnable = object : Runnable {
        override fun run() {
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

        // Vai pra home automaticamente após 2.5s
        handler.postDelayed({ goHome() }, 2500)
    }

    override fun onResume() {
        super.onResume()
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
        goHome()
    }

    private fun goHome() {
        startActivity(
            android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
                addCategory(android.content.Intent.CATEGORY_HOME)
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            }
        )
    }

    private fun buildLayout(): android.view.View {
        val root = RelativeLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Imagem alquímica — ocupa toda a tela com leve escurecimento nas bordas
        val img = ImageView(this).apply {
            try {
                setImageDrawable(resources.getDrawable(R.drawable.lock_illustration, null))
            } catch (e: Exception) {
                setBackgroundColor(Color.BLACK)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                RelativeLayout.LayoutParams.MATCH_PARENT
            ).apply {
                setMargins(0, 0, 0, 180)
            }
        }
        root.addView(img)

        // Gradiente escuro na parte de baixo pra texto ficar legível
        val gradient = android.view.View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.BLACK, Color.TRANSPARENT)
            )
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT, 400
            ).apply { addRule(RelativeLayout.ALIGN_PARENT_BOTTOM) }
        }
        root.addView(gradient)

        // Texto "BLOQUEADO"
        val textLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                RelativeLayout.LayoutParams.WRAP_CONTENT
            ).apply { addRule(RelativeLayout.ALIGN_PARENT_BOTTOM); setMargins(0, 0, 0, 80) }
        }

        textLayout.addView(TextView(this).apply {
            text = "BLOQUEADO"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.3f
        })
        textLayout.addView(TextView(this).apply {
            text = "Este app está bloqueado pelo TBE"
            textSize = 13f
            setTextColor(Color.parseColor("#888888"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 0)
        })

        root.addView(textLayout)
        return root
    }
}
