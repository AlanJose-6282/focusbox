package com.reelcounter.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import com.reelcounter.data.AppDatabase
import com.reelcounter.data.SettingsStore
import com.reelcounter.detection.InstagramConfig
import com.reelcounter.detection.ReelCandidate
import com.reelcounter.detection.ReelDetector

class ReelAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val detector = ReelDetector()
    private var pending: Runnable? = null
    private var lastBlockedAt = 0L
    private var lastScrollCountAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName?.toString() != InstagramConfig.PACKAGE) return
        val candidate = InstagramConfig.inspect(rootInActiveWindow) ?: return
        val db = AppDatabase(this)
        val settings = SettingsStore(this)
        if ((settings.blocking || db.countToday() >= settings.dailyLimit) && System.currentTimeMillis() - lastBlockedAt > 1800) {
            lastBlockedAt = System.currentTimeMillis(); performGlobalAction(GLOBAL_ACTION_BACK); return
        }
        val now = System.currentTimeMillis()
        val scrollEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        val next = if (scrollEvent && now - lastScrollCountAt > 1100) {
            lastScrollCountAt = now
            candidate.copy(fingerprint = "scroll:$now")
        } else candidate
        if (!detector.shouldCount(next)) return
        pending?.let(handler::removeCallbacks)
        val stableCandidate = next
        val runnable = Runnable {
            val current = InstagramConfig.inspect(rootInActiveWindow)
            if (current != null && (stableCandidate.fingerprint.startsWith("scroll:") || current.fingerprint == stableCandidate.fingerprint)) {
                if (db.record(stableCandidate.creator, stableCandidate.caption, stableCandidate.fingerprint)) {
                    if (settings.overlay && android.provider.Settings.canDrawOverlays(this)) sendBroadcast(Intent(OverlayService.ACTION_UPDATE).setPackage(packageName).putExtra("count", db.countToday()))
                }
            }
        }
        pending = runnable; handler.postDelayed(runnable, 700)
    }
    override fun onInterrupt() { pending?.let(handler::removeCallbacks) }
}
