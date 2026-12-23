package com.reelcounter

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.reelcounter.data.AppDatabase
import com.reelcounter.data.SettingsStore
import com.reelcounter.service.OverlayService
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var db: AppDatabase
    private lateinit var prefs: SettingsStore
    private lateinit var body: LinearLayout
    private var currentPage = "Home"
    private val bg = Color.rgb(16, 17, 22)
    private val cardBg = Color.rgb(27, 28, 36)
    private val cardAlt = Color.rgb(33, 34, 43)
    private val purple = Color.rgb(139, 92, 246)
    private val green = Color.rgb(34, 197, 94)
    private val orange = Color.rgb(245, 158, 11)
    private val red = Color.rgb(239, 68, 68)
    private val text = Color.rgb(245, 245, 247)
    private val secondary = Color.rgb(146, 147, 159)
    private val line = Color.rgb(41, 42, 51)

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = AppDatabase.getInstance(this); prefs = SettingsStore(this)
        window.statusBarColor = bg; window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        render(currentPage)
    }
    override fun onResume() { super.onResume(); if (::db.isInitialized && ::prefs.isInitialized) render(currentPage) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun isAccessibilityEnabled(): Boolean {
        return try {
            val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val full = "$packageName/$packageName.service.ReelAccessibilityService"
            val short = "$packageName/.service.ReelAccessibilityService"
            enabled.split(':').any { it.equals(full, true) || it.equals(short, true) }
        } catch (_: Exception) { false }
    }
    private fun render(page: String) {
        currentPage = page
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(20), dp(22), dp(22)) }
        scroll.addView(body); root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        bottomNav(root, page); setContentView(root)
        when (page) { "Stats" -> stats(); "History" -> history(); "Settings" -> settingsPage(); else -> home() }
    }

    private fun bottomNav(root: LinearLayout, page: String) {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(cardBg); elevation = dp(12).toFloat(); gravity = Gravity.CENTER }
        listOf("Home" to "⌂", "Stats" to "▥", "History" to "◷").forEach { (name, icon) ->
            val active = page == name || (page == "Settings" && name == "Home")
            val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, dp(11), 0, dp(10)); setOnClickListener { render(name) } }
            TextView(this).apply { this.text = icon; textSize = 20f; gravity = Gravity.CENTER; setTextColor(if (active) purple else secondary) }.also(item::addView)
            TextView(this).apply { this.text = name; textSize = 11f; gravity = Gravity.CENTER; setTextColor(if (active) this@MainActivity.text else secondary); setPadding(0, dp(2), 0, 0) }.also(item::addView)
            bar.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(bar)
    }

    private fun header(kicker: String, heading: String, detail: String = "", gear: Boolean = false) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        label(labels, kicker.uppercase(), 10, purple, true)
        label(labels, heading, 27, text, true, 3)
        if (detail.isNotBlank()) label(labels, detail, 13, secondary, false, 4)
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        if (gear) { val b = pill("⚙", cardAlt, text, 18); row.addView(b, LinearLayout.LayoutParams(dp(48), dp(48))); b.setOnClickListener { render("Settings") } }
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(22) })
    }
    private fun label(parent: LinearLayout, value: String, size: Int, color: Int, bold: Boolean, top: Int = 0): TextView {
        return TextView(this).apply { text = value; textSize = size.toFloat(); setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD); if (top > 0) setPadding(0, dp(top), 0, 0) }.also(parent::addView)
    }
    private fun pill(value: String, color: Int, foreground: Int, size: Int = 14): TextView = TextView(this).apply {
        text = value; gravity = Gravity.CENTER; textSize = size.toFloat(); setTextColor(foreground)
        background = rounded(color, 15); setPadding(dp(12), dp(9), dp(12), dp(9))
    }
    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(17), dp(18), dp(17)); background = rounded(cardBg, 20)
    }.also { body.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }) }
    private fun section(name: String) { label(body, name.uppercase(), 11, secondary, true, 15); (body.getChildAt(body.childCount - 1).layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(10) }
    private fun line(parent: LinearLayout) { View(this).apply { setBackgroundColor(line) }.also { parent.addView(it, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(11); bottomMargin = dp(11) }) } }

    private fun home() {
        header("ReelCounter", "Your focus, today", LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault())), true)
        val count = db.countToday(); val limit = prefs.dailyLimit.coerceAtLeast(1); val remaining = (limit - count).coerceAtLeast(0)
        section("Daily progress")
        val progressCard = card()
        val countLine = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        label(countLine, "$count", 42, text, true); label(countLine, " / $limit", 20, secondary, false, 14); progressCard.addView(countLine)
        label(progressCard, "REELS WATCHED TODAY", 11, secondary, true, 4).gravity = Gravity.CENTER
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = limit; progress = count.coerceAtMost(limit); progressTintList = ColorStateList.valueOf(if (count >= limit) red else purple); progressBackgroundTintList = ColorStateList.valueOf(line)
        }
        progressCard.addView(bar, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(18); bottomMargin = dp(12) })
        label(progressCard, "$remaining Reels remaining", 13, if (remaining == 0) red else secondary, false).gravity = Gravity.CENTER

        section("Quick controls")
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controlCard(controls, "◉", "Tracking", if (isAccessibilityEnabled()) "Active" else "Setup", isAccessibilityEnabled(), purple) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        controlCard(controls, "◈", "Blocking", if (prefs.blocking) "On" else "Off", prefs.blocking, orange) {
            prefs.blocking = !prefs.blocking; render("Home")
        }
        body.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })

        section("Floating counter")
        val floating = rowCard("◉", "Floating counter", "View your count over Instagram", prefs.overlay && Settings.canDrawOverlays(this)) {
            if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            else { prefs.overlay = !prefs.overlay; if (prefs.overlay) startService(Intent(this, OverlayService::class.java).putExtra("count", db.countToday()).putExtra("limit", prefs.dailyLimit)) else stopService(Intent(this, OverlayService::class.java)); render("Home") }
        }
        floating
        section("Today's activity")
        val activity = card()
        statRow(activity, "Reels watched", count.toString()); line(activity); statRow(activity, "Daily limit", limit.toString()); line(activity); statRow(activity, "Remaining", remaining.toString(), if (remaining == 0) red else green)
    }

    private fun controlCard(parent: LinearLayout, icon: String, title: String, state: String, on: Boolean, tint: Int, action: () -> Unit) {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(12), dp(14)); background = rounded(cardBg, 18); setOnClickListener { action() } }
        label(c, icon, 18, tint, true); label(c, title, 13, text, true, 10); label(c, state, 12, if (on) green else secondary, false, 3)
        parent.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { if (title == "Tracking") rightMargin = dp(8) })
    }
    private fun rowCard(icon: String, title: String, subtitle: String, enabled: Boolean, action: () -> Unit): LinearLayout {
        val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setOnClickListener { action() } }
        val detail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        label(detail, "$icon  $title", 14, text, true); label(detail, subtitle, 12, secondary, false, 5)
        c.addView(detail, LinearLayout.LayoutParams(0, -2, 1f))
        label(c, if (enabled) "ON" else "OFF", 11, if (enabled) green else secondary, true)
        return c
    }
    private fun statRow(parent: LinearLayout, title: String, value: String, valueColor: Int = text) {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        label(r, title, 13, secondary, false); val spacer = View(this); r.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f)); label(r, value, 14, valueColor, true); parent.addView(r)
    }

    private fun stats() {
        header("Statistics", "Your activity", "Understand your scrolling habits")
        val week = db.countSince(7); val month = db.countSince(30)
        val pair = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        miniMetric(pair, "LAST 7 DAYS", week.toString()); miniMetric(pair, "LAST 30 DAYS", month.toString())
        body.addView(pair, LinearLayout.LayoutParams(-1, -2))
        val daily = db.dailyCounts(7).associate { it.first to it.second }
        val values = (6 downTo 0).map { LocalDate.now().minusDays(it.toLong()) to (daily[LocalDate.now().minusDays(it.toLong()).toString()] ?: 0) }
        section("Activity overview")
        val chart = card(); val max = (values.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
        val bars = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; minimumHeight = dp(115) }
        values.forEach { (day, amount) ->
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
            val h = dp((amount.toFloat() / max * 78).toInt().coerceAtLeast(4))
            val v = View(this).apply { background = rounded(if (day == LocalDate.now()) purple else Color.rgb(78, 62, 125), 5) }
            col.addView(v, LinearLayout.LayoutParams(dp(20), h)); label(col, day.dayOfWeek.name.take(1), 10, secondary, false, 7)
            bars.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        chart.addView(bars)
        section("Daily breakdown")
        values.reversed().forEach { (day, amount) -> val c = card(); statRow(c, day.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }, amount.toString()) }
    }
    private fun miniMetric(parent: LinearLayout, name: String, value: String) {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(15), dp(14), dp(15)); background = rounded(cardBg, 18) }
        label(c, name, 10, secondary, true); label(c, value, 28, text, true, 8); label(c, "Total Reels", 11, secondary, false, 2)
        parent.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { if (name.contains("7")) rightMargin = dp(8) })
    }

    private fun history() {
        header("History", "Recent activity", "Your locally saved Reel timeline")
        val entries = db.history()
        if (entries.isEmpty()) { val c = card(); label(c, "No Reels recorded yet", 16, text, true); label(c, "Enable tracking, then open Instagram Reels.", 13, secondary, false, 8); return }
        var previousDay = ""
        entries.forEach { e ->
            val day = SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(e.watchedAt))
            if (day != previousDay) { section(if (previousDay.isBlank()) "Today · $day" else day); previousDay = day }
            val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
            label(c, "◎", 18, purple, true)
            val detail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            label(detail, "Instagram Reel", 14, text, true)
            if (e.creator.isNotBlank()) label(detail, e.creator, 12, purple, true, 4)
            if (e.caption.isNotBlank()) label(detail, e.caption, 12, secondary, false, 4)
            val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(e.watchedAt))
            c.addView(detail, LinearLayout.LayoutParams(0, -2, 1f)); label(c, time, 11, secondary, false)
        }
    }

    private fun settingsPage() {
        header("Settings", "Your preferences", "A calmer way to use Reels")
        section("Daily goal")
        val goal = card(); label(goal, "Daily Reel limit", 14, text, true); label(goal, "Blocking starts when this limit is reached", 12, secondary, false, 5)
        val input = EditText(this).apply { inputType = 2; setText(prefs.dailyLimit.toString()); setTextColor(this@MainActivity.text); setHintTextColor(secondary); hint = "Reels per day"; background = rounded(cardAlt, 12); setPadding(dp(14), dp(12), dp(14), dp(12)) }
        goal.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        actionButton(goal, "Save daily limit", true) { prefs.dailyLimit = input.text.toString().toIntOrNull()?.coerceIn(1, 999) ?: 50; Toast.makeText(this, "Daily limit saved", Toast.LENGTH_SHORT).show(); render("Settings") }
        section("Tracking")
        actionRow("Accessibility service", if (isAccessibilityEnabled()) "Active" else "Needs setup") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        actionRow("Floating counter", if (prefs.overlay) "On" else "Off") {
            if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            else { prefs.overlay = !prefs.overlay; if (prefs.overlay) startService(Intent(this, OverlayService::class.java).putExtra("count", db.countToday()).putExtra("limit", prefs.dailyLimit)) else stopService(Intent(this, OverlayService::class.java)); render("Settings") }
        }
        section("Restrictions")
        actionRow("Reel blocking", if (prefs.blocking) "On" else "Off") { prefs.blocking = !prefs.blocking; render("Settings") }
        section("About")
        val about = card(); label(about, "ReelCounter", 14, text, true); label(about, "Version 1.0 · Data stays on this device", 12, secondary, false, 5)
    }
    private fun actionRow(name: String, state: String, action: () -> Unit) {
        val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setOnClickListener { action() } }
        label(c, name, 14, text, true); val spacer = View(this); c.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f)); label(c, state, 12, if (state == "On" || state == "Active") green else secondary, true); label(c, "  ›", 21, secondary, false)
    }
    private fun actionButton(parent: LinearLayout, title: String, primary: Boolean, action: () -> Unit) {
        val b = pill(title, if (primary) purple else cardAlt, text, 14).apply { setOnClickListener { action() } }
        parent.addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }
}


