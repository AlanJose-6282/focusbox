package com.reelcounter.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.reelcounter.data.SettingsStore

class OverlayService : Service() {
    companion object {
        const val ACTION_UPDATE = "com.reelcounter.UPDATE_OVERLAY"
    }

    private var wm: WindowManager? = null
    private var chip: TextView? = null
    private var receiverRegistered = false
    private val settings by lazy { SettingsStore(this) }

    private val updates = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val count = intent?.getIntExtra("count", 0) ?: 0
            val limit = intent?.getIntExtra("limit", settings.dailyLimit) ?: settings.dailyLimit
            updateLabel(count, limit)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(ACTION_UPDATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(updates, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(updates, filter)
        }
        receiverRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val count = intent?.getIntExtra("count", 0) ?: 0
        val limit = intent?.getIntExtra("limit", settings.dailyLimit) ?: settings.dailyLimit
        if (chip == null) {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val density = resources.displayMetrics.density
            val hPad = (12 * density).toInt()
            val vPad = (7 * density).toInt()
            chip = TextView(this).apply {
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(0xDD5648BE.toInt())
                    cornerRadius = 18 * density
                }
                setPadding(hPad, vPad, hPad, vPad)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
            }
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = (12 * density).toInt()
                y = (72 * density).toInt()
            }
            try {
                wm?.addView(chip, p)
            } catch (_: Exception) {
                chip = null
                stopSelf()
                return START_NOT_STICKY
            }
        }
        updateLabel(count, limit)
        return START_NOT_STICKY
    }

    private fun updateLabel(count: Int, limit: Int) {
        chip?.text = "Reels: $count/$limit"
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try {
                unregisterReceiver(updates)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        chip?.let { view ->
            try {
                wm?.removeView(view)
            } catch (_: Exception) {
            }
        }
        chip = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
