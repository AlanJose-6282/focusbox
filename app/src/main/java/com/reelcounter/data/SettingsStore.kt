package com.reelcounter.data

import android.content.Context

class SettingsStore(context: Context) {
    private val p=context.getSharedPreferences("settings",Context.MODE_PRIVATE)
    var dailyLimit: Int get()=p.getInt("daily_limit",50); set(v){p.edit().putInt("daily_limit",v.coerceIn(1,999)).apply()}
    var blocking: Boolean get()=p.getBoolean("blocking",false); set(v){p.edit().putBoolean("blocking",v).apply()}
    var overlay: Boolean get()=p.getBoolean("overlay",false); set(v){p.edit().putBoolean("overlay",v).apply()}
}
