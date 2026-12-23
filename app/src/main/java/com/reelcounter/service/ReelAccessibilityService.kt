package com.reelcounter.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.reelcounter.data.AppDatabase
import com.reelcounter.data.SettingsStore
import com.reelcounter.detection.InstagramConfig
import com.reelcounter.detection.ReelCandidate
import com.reelcounter.detection.ReelDetector

class ReelAccessibilityService : AccessibilityService() {
    companion object {
        private const val SCROLL_SETTLE_MS = 380L
        private const val CONTENT_CHECK_THROTTLE_MS = 450L
        private const val BLOCK_COOLDOWN_MS = 1800L

        // Transient system packages (notification shade, keyboards, dialogs) should not wipe
        // the current Reels session state.
        private val transientPackages = setOf(
            "com.android.systemui",
            "android",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard",
            "com.android.inputmethod.latin"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val detector = ReelDetector()
    private val db by lazy { AppDatabase.getInstance(this) }
    private val settings by lazy { SettingsStore(this) }

    private var burstIndex: Int? = null
    private var burstDy: Int = 0
    private var pendingScroll: Runnable? = null
    private var lastBlockedAt: Long = 0L
    private var lastContentCheckAt: Long = 0L
    private var nonReelsStreak: Int = 0

    private val screenW get() = resources.displayMetrics.widthPixels
    private val screenH get() = resources.displayMetrics.heightPixels

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()

        // Reset session when the user leaves Instagram for another app.
        if (pkg != InstagramConfig.PACKAGE) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                pkg.isNotEmpty() && pkg !in transientPackages
            ) {
                resetFeed()
            }
            return
        }

        val eventType = event.eventType
        val now = System.currentTimeMillis()

        // Handle scroll events from the Reels vertical pager.
        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            val dy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaY else 0
            val dx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaX else 0
            // Ignore pure horizontal scrolls (carousels / Stories / tab swipes).
            if (dx != 0 && dy == 0) return

            val src = try { event.source } catch (_: Exception) { null }
            val fromPager = InstagramConfig.isReelsPagerSource(src, screenW, screenH)
            if (!fromPager) return

            val root = safeRoot() ?: return
            val candidate = InstagramConfig.inspect(root, screenW, screenH)
            if (candidate == null) {
                resetFeed()
                return
            }
            nonReelsStreak = 0
            if (candidate.isOverlayOpen) return

            if (shouldBlockNow(now)) {
                blockReels(now)
                return
            }

            if (!detector.inFeed) {
                val idx = if (event.fromIndex >= 0 && event.fromIndex == event.toIndex) event.fromIndex else candidate.feedIndex
                detector.ensureBaseline(candidate, idx)
                return
            }

            burstDy += dy
            if (event.fromIndex >= 0 && event.fromIndex == event.toIndex) {
                burstIndex = event.fromIndex
            }
            scheduleSettledScroll()
            return
        }

        // Window state changes or throttled content changes detect entering/leaving Reels and
        // serve as a fallback if Instagram swallows a scroll event.
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            now - lastContentCheckAt < CONTENT_CHECK_THROTTLE_MS
        ) {
            return
        }
        lastContentCheckAt = now

        val root = safeRoot() ?: return
        val candidate = InstagramConfig.inspect(root, screenW, screenH)
        if (candidate == null) {
            // Require either a window state change or 2 consecutive non-Reels checks before
            // resetting, so momentary loading frames don't drop session state.
            nonReelsStreak++
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || nonReelsStreak >= 2) {
                resetFeed()
            }
            return
        }
        nonReelsStreak = 0

        if (candidate.isOverlayOpen) return

        if (shouldBlockNow(now)) {
            blockReels(now)
            return
        }

        if (!detector.inFeed) {
            detector.ensureBaseline(candidate)
            return
        }

        // Fallback: if no scroll burst is currently settling, check whether a new stable Reel
        // appeared without emitting a usable scroll event.
        if (pendingScroll == null) {
            val added = detector.onContentCheck(candidate)
            if (added > 0) {
                recordReels(candidate, added, candidate.feedIndex)
            }
        }
    }

    private fun scheduleSettledScroll() {
        pendingScroll?.let(handler::removeCallbacks)
        val run = Runnable {
            pendingScroll = null
            val capturedIndex = burstIndex
            val capturedDy = burstDy
            burstIndex = null
            burstDy = 0

            val root = safeRoot() ?: return@Runnable
            val settled = InstagramConfig.inspect(root, screenW, screenH)
            if (settled == null) {
                resetFeed()
                return@Runnable
            }
            if (settled.isOverlayOpen) return@Runnable

            val added = detector.onSettledScroll(settled, capturedIndex, capturedDy)
            if (added > 0) {
                recordReels(settled, added, capturedIndex ?: settled.feedIndex)
            }
        }
        pendingScroll = run
        handler.postDelayed(run, SCROLL_SETTLE_MS)
    }

    private fun recordReels(candidate: ReelCandidate, count: Int, resolvedIndex: Int?) {
        var recordedAny = false
        for (i in 0 until count) {
            val fp = when {
                candidate.hasStableIdentity && i == 0 -> candidate.fingerprintKey
                candidate.hasStableIdentity -> "${candidate.fingerprintKey}:jump:$i:${resolvedIndex ?: "x"}"
                else -> "${candidate.fingerprintKey}:idx:${resolvedIndex ?: "x"}:$i:${System.currentTimeMillis() / 1000}"
            }
            val windowMs = if (candidate.hasStableIdentity && i == 0) 15_000L else 1_500L
            if (db.record(candidate.creator, candidate.caption, fp, windowMs)) {
                recordedAny = true
            }
        }
        if (recordedAny) {
            val today = db.countToday()
            updateOverlay(today)
            val now = System.currentTimeMillis()
            if (today >= settings.dailyLimit && now - lastBlockedAt > BLOCK_COOLDOWN_MS) {
                blockReels(now)
            }
        }
    }

    private fun shouldBlockNow(now: Long): Boolean {
        if (now - lastBlockedAt <= BLOCK_COOLDOWN_MS) return false
        return settings.blocking || db.countToday() >= settings.dailyLimit
    }

    private fun blockReels(now: Long) {
        lastBlockedAt = now
        performGlobalAction(GLOBAL_ACTION_BACK)
        resetFeed()
    }

    private fun updateOverlay(count: Int) {
        if (settings.overlay && Settings.canDrawOverlays(this)) {
            sendBroadcast(
                Intent(OverlayService.ACTION_UPDATE)
                    .setPackage(packageName)
                    .putExtra("count", count)
                    .putExtra("limit", settings.dailyLimit)
            )
        }
    }

    private fun safeRoot() = try {
        rootInActiveWindow
    } catch (_: Exception) {
        null
    }

    private fun resetFeed() {
        pendingScroll?.let(handler::removeCallbacks)
        pendingScroll = null
        burstIndex = null
        burstDy = 0
        nonReelsStreak = 0
        detector.reset()
    }

    override fun onInterrupt() {
        pendingScroll?.let(handler::removeCallbacks)
        pendingScroll = null
    }

    override fun onDestroy() {
        resetFeed()
        super.onDestroy()
    }
}
