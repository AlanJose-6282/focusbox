package com.reelcounter.detection

/**
 * Stateful tracker for a single Instagram Reels viewing session.
 *
 * Design goals:
 * - Opening Reels establishes a baseline (0 count).
 * - Scrolling forward increments cleanly even if two consecutive Reels share missing/same text
 *   (via [maxVisitedIndex]).
 * - Scrolling backward to re-watch a previous Reel (or returning to a recently seen Reel) does
 *   not double-count.
 * - Tapping Like/Save/Follow/Mute/Pause or expanding a caption on the same Reel never counts.
 * - Huge index jumps (e.g. feed reload or new entry point) re-baseline instead of adding fake
 *   counts.
 * - Overlay sheets (comments/share) pause counting until dismissed.
 */
class ReelDetector {
    companion object {
        private const val MAX_SINGLE_SETTLE_JUMP = 3
        private const val RECENT_KEY_LIMIT = 8
    }

    var inFeed: Boolean = false
        private set

    private var currentIndex: Int? = null
    private var maxVisitedIndex: Int? = null
    private var currentKey: String? = null
    private var pendingContentKey: String? = null
    private var pendingContentCount: Int = 0
    private val recentStrongKeys = ArrayDeque<String>()

    /**
     * Call whenever a valid Reels screen is inspected. If not yet in a feed session, establishes
     * the baseline and returns true so the caller knows a new session just began.
     */
    fun ensureBaseline(candidate: ReelCandidate, eventIndex: Int? = null): Boolean {
        if (inFeed) return false
        inFeed = true
        val idx = eventIndex ?: candidate.feedIndex
        currentIndex = idx
        maxVisitedIndex = idx
        currentKey = candidate.fingerprintKey
        pendingContentKey = null
        pendingContentCount = 0
        recentStrongKeys.clear()
        if (candidate.hasStableIdentity) {
            rememberKey(candidate.fingerprintKey)
        }
        return true
    }

    /**
     * Call after a vertical Reels pager scroll has settled.
     *
     * @param candidate Freshly inspected Reels screen.
     * @param eventIndex Exact settled pager index (`fromIndex == toIndex`) if reported.
     * @param burstDy Accumulated vertical scroll delta (positive = down/next, negative = up/prev).
     * @return Number of newly watched Reels to record (0 for no change, back-scroll, or re-baseline).
     */
    fun onSettledScroll(
        candidate: ReelCandidate,
        eventIndex: Int?,
        burstDy: Int
    ): Int {
        if (candidate.isOverlayOpen) return 0
        if (!inFeed) {
            ensureBaseline(candidate, eventIndex)
            return 0
        }

        // Reset any pending content-fallback candidate whenever a real scroll settles.
        pendingContentKey = null
        pendingContentCount = 0

        val resolvedIndex = eventIndex ?: candidate.feedIndex
        val key = candidate.fingerprintKey
        val strong = candidate.hasStableIdentity && key != "unknown:empty"

        // Case 1: Both current and previous pager indices are known — most reliable signal.
        val prevIdx = currentIndex
        if (resolvedIndex != null && prevIdx != null) {
            val delta = resolvedIndex - prevIdx
            if (delta == 0) {
                // Still on the same Reel (cancelled drag or in-place UI update).
                if (strong && currentKey == "unknown:empty") {
                    currentKey = key
                    rememberKey(key)
                }
                return 0
            }

            if (delta < 0) {
                currentIndex = resolvedIndex
                // Huge negative jump while scrolling forward means Instagram reloaded the adapter.
                if (delta < -MAX_SINGLE_SETTLE_JUMP && burstDy > 0) {
                    maxVisitedIndex = resolvedIndex
                    currentKey = key
                    if (strong && !recentStrongKeys.contains(key)) {
                        rememberKey(key)
                        return 1
                    }
                    return 0
                }
                currentKey = key
                return 0
            }

            // Huge positive jump means the user jumped into a different feed context: re-baseline.
            if (delta > MAX_SINGLE_SETTLE_JUMP) {
                currentIndex = resolvedIndex
                maxVisitedIndex = resolvedIndex
                currentKey = key
                if (strong) rememberKey(key)
                return 0
            }

            currentIndex = resolvedIndex
            currentKey = key
            val prevMax = maxVisitedIndex ?: prevIdx
            val newMax = if (resolvedIndex > prevMax) resolvedIndex else prevMax
            val count = (newMax - prevMax).coerceIn(0, MAX_SINGLE_SETTLE_JUMP)
            maxVisitedIndex = newMax
            if (strong) rememberKey(key)
            return count
        }

        // Case 2: Index became known for the first time after baseline.
        if (resolvedIndex != null && prevIdx == null) {
            currentIndex = resolvedIndex
            maxVisitedIndex = resolvedIndex
            // Still verify using key so we don't double-count the baseline Reel.
            if (burstDy < 0) {
                currentKey = key
                return 0
            }
            if (strong && key != currentKey && !recentStrongKeys.contains(key)) {
                currentKey = key
                rememberKey(key)
                return 1
            }
            if (!strong && burstDy > 0 && key != currentKey && key != "unknown:empty") {
                currentKey = key
                return 1
            }
            return 0
        }

        // Case 3: No pager index available — rely on stable Reel identity and scroll direction.
        if (burstDy < 0) {
            if (strong) currentKey = key
            return 0
        }
        if (strong && key != currentKey && !recentStrongKeys.contains(key)) {
            currentKey = key
            rememberKey(key)
            return 1
        }
        return 0
    }

    /**
     * Fallback check driven by throttled content-change events in case Instagram drops or alters
     * `TYPE_VIEW_SCROLLED`. Only counts when a new strong-identity Reel stays visible across two
     * consecutive checks (preventing fleeting mid-animation frames from causing fake counts).
     */
    fun onContentCheck(candidate: ReelCandidate): Int {
        if (candidate.isOverlayOpen) {
            pendingContentKey = null
            pendingContentCount = 0
            return 0
        }
        if (!inFeed) {
            ensureBaseline(candidate)
            return 0
        }

        val key = candidate.fingerprintKey
        if (!candidate.hasStableIdentity || key == "unknown:empty") {
            pendingContentKey = null
            pendingContentCount = 0
            return 0
        }

        val idx = candidate.feedIndex
        val prevIdx = currentIndex
        if (idx != null && prevIdx != null && idx == prevIdx) {
            // Same pager position: ignore in-place label updates.
            pendingContentKey = null
            pendingContentCount = 0
            return 0
        }

        if (key == currentKey || recentStrongKeys.contains(key)) {
            pendingContentKey = null
            pendingContentCount = 0
            if (idx != null) currentIndex = idx
            return 0
        }

        if (pendingContentKey == key) {
            pendingContentCount++
            if (pendingContentCount >= 2) {
                pendingContentKey = null
                pendingContentCount = 0
                currentKey = key
                if (idx != null) {
                    currentIndex = idx
                    val prevMax = maxVisitedIndex ?: idx
                    if (idx > prevMax) maxVisitedIndex = idx
                }
                rememberKey(key)
                return 1
            }
            return 0
        }

        pendingContentKey = key
        pendingContentCount = 1
        return 0
    }

    fun reset() {
        inFeed = false
        currentIndex = null
        maxVisitedIndex = null
        currentKey = null
        pendingContentKey = null
        pendingContentCount = 0
        recentStrongKeys.clear()
    }

    private fun rememberKey(key: String) {
        if (key.isEmpty() || key == "unknown:empty") return
        recentStrongKeys.remove(key)
        recentStrongKeys.addLast(key)
        while (recentStrongKeys.size > RECENT_KEY_LIMIT) {
            recentStrongKeys.removeFirst()
        }
    }
}
