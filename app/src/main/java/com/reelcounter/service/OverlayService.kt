package com.reelcounter.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class OverlayService : Service() {
    companion object { const val ACTION_UPDATE = "com.reelcounter.UPDATE_OVERLAY" }
    private var wm: WindowManager? = null
    private var chip: TextView? = null
    private val updates = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            chip?.text = "Reels today: ${intent?.getIntExtra("count", 0) ?: 0}"
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(updates, IntentFilter(ACTION_UPDATE), Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        val count = intent?.getIntExtra("count", 0) ?: 0
        if (chip == null) {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            chip = TextView(this).apply {
                setTextColor(Color.WHITE); setBackgroundColor(0xDD6750A4.toInt()); setPadding(22, 14, 22, 14)
                textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            }
            val p = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT)
            p.gravity = Gravity.TOP or Gravity.END; p.y = 160; wm?.addView(chip, p)
        }
        chip?.text = "Reels today: $count"
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        unregisterReceiver(updates); chip?.let { wm?.removeView(it) }; chip = null; super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
