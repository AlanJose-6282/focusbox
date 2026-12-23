package com.reelcounter.detection

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Snapshot of the currently visible Instagram Reels screen.
 *
 * @param creator Visible creator username (empty if unavailable).
 * @param caption Visible caption snippet (empty if unavailable).
 * @param fingerprintKey Stable key representing the active Reel, safe for deduplication.
 * @param fingerprint Hash of [fingerprintKey] for lightweight comparisons.
 * @param feedIndex Zero-based position inside the Reels pager when exposed by Android.
 * @param hasStableIdentity True when [fingerprintKey] came from creator/caption/audio metadata
 *   rather than a fallback screen hash.
 * @param isOverlayOpen True when a comments/share/modal sheet is covering the Reel player.
 */
data class ReelCandidate(
    val creator: String,
    val caption: String,
    val fingerprintKey: String,
    val fingerprint: Int,
    val feedIndex: Int?,
    val hasStableIdentity: Boolean,
    val isOverlayOpen: Boolean = false
)

object InstagramConfig {
    const val PACKAGE = "com.instagram.android"

    // High-confidence view IDs belonging to the Reels ("clips") viewer itself.
    // Note: intentionally excludes "clips_tab" (present on the bottom nav bar of every screen)
    // and "reel_viewer" (Instagram's internal name for Stories, not Reels).
    private val pagerIds = listOf(
        "com.instagram.android:id/clips_viewer_view_pager",
        "com.instagram.android:id/clips_viewer_recycler_view"
    )
    private val explicitReelsIdSubstrings = listOf(
        "clips_viewer_view_pager",
        "clips_viewer_recycler_view",
        "clips_viewer_root",
        "clips_viewer_container",
        "clips_video_container",
        "clips_media_component",
        "clips_viewer_media_info",
        "clips_author_username",
        "clips_item_overlay"
    )
    // Stories viewer IDs — used to avoid ever miscounting Stories as Reels.
    private val storiesIdSubstrings = listOf(
        "reel_viewer_root",
        "reel_viewer_container",
        "reel_viewer_media_container",
        "reel_viewer_media_layout",
        "reel_viewer_progress_bar",
        "reel_viewer_reply_bar"
    )
    // Bottom sheets / overlays that appear on top of Reels (comments, share sheet, etc.).
    private val overlayIdSubstrings = listOf(
        "comment_thread",
        "comment_composer",
        "layout_comment_thread",
        "direct_share_sheet",
        "clips_comments",
        "bottom_sheet_container",
        "modal_container"
    )
    private val creatorIdSubstrings = listOf(
        "clips_author_username",
        "author_username",
        "owner_username",
        "reel_author",
        "clips_viewer_username",
        "username"
    )
    private val creatorExcludeIdSubstrings = listOf(
        "comment", "liker", "facepile", "social_context", "reply", "viewer", "tab", "header"
    )
    private val captionIdSubstrings = listOf(
        "clips_caption",
        "media_description",
        "clips_viewer_description",
        "clips_media_info_caption",
        "caption"
    )
    private val captionExcludeIdSubstrings = listOf("comment", "audio", "music", "composer")
    private val audioIdSubstrings = listOf(
        "clips_music",
        "audio_title",
        "sound_info",
        "music_attribution",
        "clips_attribution"
    )

    private val noiseOnly = Regex("[0-9:.,/ KkMmBb%+\\-•·|]*")
    private val engagementOrTime = Regex(
        """^\s*[\d.,]+\s*[kKmMbB]?\s*(likes?|comments?|shares?|views?|plays?|reposts?|saves?|s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|mo|month|months|y|yr|yrs|year|years)(\s+ago)?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val volatileLabels = setOf(
        "like", "liked", "comment", "comments", "share", "send", "save", "saved",
        "follow", "following", "requested", "unfollow", "remix", "use audio",
        "more", "more options", "mute", "unmute", "audio on", "audio off",
        "sound on", "sound off", "play", "pause", "tap to pause", "tap to play",
        "double tap to like", "sponsored", "suggested for you", "reels", "reel",
        "watch again", "view insights", "boost reel", "add comment", "add a comment",
        "original audio", "verified", "close", "back", "camera", "home", "search",
        "profile", "messages", "direct", "notifications", "create", "shop",
        "see translation", "translate", "less", "see more"
    )
    private val trailingCreatorSuffix = Regex("""\s*[•·,|]\s*(follow|following|requested|verified).*$""", RegexOption.IGNORE_CASE)
    private val trailingCaptionSuffix = Regex("""(\.\.\.|…)?\s*(more|less|see more|see translation|translate)\s*$""", RegexOption.IGNORE_CASE)
    private val nonAlnum = Regex("[^a-z0-9]+")
    private val reelActionMarkers = setOf("like", "liked", "comment", "comments", "share", "send", "remix", "more options", "save", "saved")

    fun inspect(root: AccessibilityNodeInfo?, screenW: Int, screenH: Int): ReelCandidate? {
        if (root == null || root.packageName?.toString() != PACKAGE) return null
        if (screenW <= 0 || screenH <= 0) return null

        var hasExplicitReelsId = false
        var hasStoriesId = false
        var hasOverlaySheet = false
        var explicitPager: AccessibilityNodeInfo? = null
        var structuralPager: AccessibilityNodeInfo? = null
        val rect = Rect()

        // Fast native ID lookup for the main Reels pager so deep view hierarchies never hit
        // the traversal budget. Still verify visibility and full-screen bounds because Instagram
        // can keep an offscreen cached Reels fragment in memory.
        for (pid in pagerIds) {
            val matches = try {
                root.findAccessibilityNodeInfosByViewId(pid)
            } catch (_: Exception) {
                emptyList()
            }
            for (node in matches) {
                if (node != null && node.isVisibleToUser) {
                    node.getBoundsInScreen(rect)
                    if (rect.width() >= screenW * 0.85 && rect.height() >= screenH * 0.60) {
                        explicitPager = node
                        hasExplicitReelsId = true
                        break
                    }
                }
            }
            if (explicitPager != null) break
        }

        // Only run the full scan when we still need to detect Reels, Stories, or overlays.
        var scanBudget = 550
        fun scan(n: AccessibilityNodeInfo?) {
            if (n == null || scanBudget-- <= 0) return
            val id = n.viewIdResourceName?.substringAfter(":id/")?.lowercase().orEmpty()
            val visible = n.isVisibleToUser

            if (id.isNotEmpty()) {
                if (!hasExplicitReelsId && visible && storiesIdSubstrings.any { id.contains(it) }) {
                    hasStoriesId = true
                }
                if (visible && overlayIdSubstrings.any { id.contains(it) }) {
                    n.getBoundsInScreen(rect)
                    if (rect.height() >= screenH * 0.25 && rect.width() >= screenW * 0.6) {
                        hasOverlaySheet = true
                    }
                }
                if (!hasExplicitReelsId && visible && explicitReelsIdSubstrings.any { id.contains(it) }) {
                    n.getBoundsInScreen(rect)
                    if (rect.width() > 0 && rect.height() > 0) {
                        hasExplicitReelsId = true
                        if (id.contains("clips_viewer_view_pager") || id.contains("clips_viewer_recycler_view")) {
                            if (rect.width() >= screenW * 0.85 && rect.height() >= screenH * 0.60) {
                                explicitPager = n
                            }
                        }
                    }
                }
            }

            if (explicitPager == null && structuralPager == null && visible && n.isScrollable && isLargeVerticalPager(n, screenW, screenH)) {
                structuralPager = n
            }

            val count = n.childCount
            for (i in 0 until count) {
                scan(n.getChild(i))
            }
        }

        try {
            scan(root)
        } catch (_: Exception) {
            return null
        }

        // Exclude Stories viewer whenever there's no explicit Reels container.
        if (hasStoriesId && !hasExplicitReelsId) return null

        val pager = explicitPager ?: structuralPager
        if (!hasExplicitReelsId) {
            // Require a full-screen vertical pager containing multiple Reel action markers.
            val candidatePager = pager ?: return null
            if (!hasReelsActionMarkers(candidatePager, screenH)) return null
        }

        // Scope metadata extraction to the centered active page when a pager is available.
        val scope = if (pager != null) findActivePage(pager, screenH) ?: pager else root
        val pageIndex = scope.collectionItemInfo?.rowIndex?.takeIf { it >= 0 }

        var creator = ""
        var caption = ""
        var audio = ""
        var fallbackHash = 17
        var fallbackTokens = 0
        val actionTextCandidates = mutableListOf<String>()

        var walkBudget = 300
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || walkBudget-- <= 0) return
            if (n.isVisibleToUser) {
                val id = n.viewIdResourceName?.substringAfter(":id/")?.lowercase().orEmpty()
                val text = n.text?.toString()?.trim().orEmpty()
                val desc = n.contentDescription?.toString()?.trim().orEmpty()
                val raw = if (text.isNotEmpty()) text else desc

                // Skip nodes that belong to comment/share overlays.
                if (id.isNotEmpty() && overlayIdSubstrings.any { id.contains(it) }) return

                if (raw.isNotEmpty()) {
                    if (creator.isBlank() && id.isNotEmpty() &&
                        creatorIdSubstrings.any { id.contains(it) } &&
                        creatorExcludeIdSubstrings.none { id.contains(it) }
                    ) {
                        val cleaned = cleanCreator(raw)
                        if (cleaned.isNotEmpty() && !isVolatileOrNoise(cleaned)) creator = cleaned
                    }
                    if (caption.isBlank() && id.isNotEmpty() &&
                        captionIdSubstrings.any { id.contains(it) } &&
                        captionExcludeIdSubstrings.none { id.contains(it) }
                    ) {
                        val cleaned = cleanCaption(raw)
                        if (cleaned.isNotEmpty() && !isVolatileOrNoise(cleaned)) caption = cleaned
                    }
                    if (audio.isBlank() && id.isNotEmpty() && audioIdSubstrings.any { id.contains(it) }) {
                        val cleaned = raw.trim()
                        if (cleaned.length > 2 && !isVolatileOrNoise(cleaned)) audio = cleaned
                    }

                    // Keep a few non-volatile visible strings as fallback when IDs are obfuscated.
                    if (raw.length > 2 && !isVolatileOrNoise(raw) && !isLikelyBottomNav(n, screenH)) {
                        actionTextCandidates.add(raw)
                        if (fallbackTokens < 16) {
                            fallbackHash = fallbackHash * 31 + normalizeKey(raw).hashCode()
                            fallbackTokens++
                        }
                    }
                }
            }
            val count = n.childCount
            for (i in 0 until count) {
                walk(n.getChild(i))
            }
        }

        try {
            walk(scope)
        } catch (_: Exception) {
            return null
        }

        // Handle heuristic creator extraction when Instagram obfuscates view IDs.
        if (creator.isBlank()) {
            val handle = actionTextCandidates.firstOrNull {
                val cleaned = cleanCreator(it)
                cleaned.startsWith("@") && cleaned.length in 3..32 && !cleaned.contains(" ")
            }
            if (handle != null) creator = cleanCreator(handle)
        }

        val normCreator = normalizeKey(creator)
        val normCaption = normalizeKey(caption).take(40)
        val normAudio = normalizeKey(audio).take(32)

        val hasStable = normCreator.isNotEmpty() || normCaption.isNotEmpty() || normAudio.isNotEmpty()
        val key = if (hasStable) {
            "reel:$normCreator|$normCaption|$normAudio"
        } else if (fallbackTokens >= 2) {
            "weak:$fallbackHash"
        } else {
            // Too little visible information to identify a Reel reliably.
            "unknown:empty"
        }
        val hash = key.hashCode().let { if (it == 0) 1 else it }

        return ReelCandidate(
            creator = creator,
            caption = caption,
            fingerprintKey = key,
            fingerprint = hash,
            feedIndex = pageIndex,
            hasStableIdentity = hasStable,
            isOverlayOpen = hasOverlaySheet
        )
    }

    /**
     * Checks whether a scroll event originated from the Reels vertical pager (not comments,
     * horizontal carousels, or small sub-views).
     */
    fun isReelsPagerSource(source: AccessibilityNodeInfo?, screenW: Int, screenH: Int): Boolean {
        if (source == null) return false
        val id = source.viewIdResourceName?.substringAfter(":id/")?.lowercase().orEmpty()
        if (overlayIdSubstrings.any { id.contains(it) } || storiesIdSubstrings.any { id.contains(it) }) {
            return false
        }
        if (pagerIds.any { source.viewIdResourceName == it } ||
            id.contains("clips_viewer_view_pager") ||
            id.contains("clips_viewer_recycler_view")
        ) {
            return true
        }
        val bounds = Rect()
        source.getBoundsInScreen(bounds)
        val largeVertical = bounds.width() >= screenW * 0.85 && bounds.height() >= screenH * 0.60
        if (!largeVertical) return false
        // Make sure it's not a horizontal pager or a comments list spanning >=60% height.
        val cls = source.className?.toString()?.lowercase().orEmpty()
        val looksLikePager = cls.contains("viewpager") || cls.contains("recyclerview") || cls.contains("scrollview")
        return looksLikePager && source.isScrollable
    }

    private fun isLargeVerticalPager(node: AccessibilityNodeInfo, sw: Int, sh: Int): Boolean {
        val count = node.childCount
        if (count !in 1..6) return false
        val actions = node.actionList
        val verticalScrollable = actions.any {
            it == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP ||
                it == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN ||
                it == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD ||
                it == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD
        }
        if (!verticalScrollable) return false
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.width() < sw * 0.85 || r.height() < sh * 0.65) return false
        val cr = Rect()
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            child.getBoundsInScreen(cr)
            if (child.isVisibleToUser && cr.width() >= r.width() * 0.85 && cr.height() >= r.height() * 0.78) {
                return true
            }
        }
        return false
    }

    private fun hasReelsActionMarkers(pager: AccessibilityNodeInfo, screenH: Int): Boolean {
        val found = mutableSetOf<String>()
        var budget = 220
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || budget-- <= 0 || found.size >= 3) return
            if (n.isVisibleToUser && !isLikelyBottomNav(n, screenH)) {
                val desc = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val text = n.text?.toString()?.trim()?.lowercase().orEmpty()
                for (marker in reelActionMarkers) {
                    if (desc == marker || desc.startsWith("$marker ") || text == marker) {
                        found.add(marker)
                    }
                }
            }
            val count = n.childCount
            for (i in 0 until count) {
                walk(n.getChild(i))
            }
        }
        walk(pager)
        return found.size >= 3
    }

    private fun findActivePage(pager: AccessibilityNodeInfo, screenH: Int): AccessibilityNodeInfo? {
        // ViewPager2 wraps an internal RecyclerView as its single child; unwrap it so we
        // pick the centered active Reel item rather than the whole RecyclerView (which holds
        // pre-loaded previous/next Reels too).
        var container: AccessibilityNodeInfo = pager
        repeat(2) {
            if (container.childCount == 1) {
                val only = container.getChild(0)
                if (only != null && only.isVisibleToUser &&
                    (only.className?.toString()?.contains("RecyclerView", ignoreCase = true) == true || only.isScrollable)
                ) {
                    container = only
                }
            }
        }

        val pagerRect = Rect()
        container.getBoundsInScreen(pagerRect)
        val viewportTop = pagerRect.top.coerceAtLeast(0)
        val viewportBottom = pagerRect.bottom.coerceAtMost(screenH)
        val centerY = (viewportTop + viewportBottom) / 2

        var best: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE
        val childRect = Rect()
        val count = container.childCount
        for (i in 0 until count) {
            val child = container.getChild(i) ?: continue
            if (!child.isVisibleToUser) continue
            child.getBoundsInScreen(childRect)
            if (childRect.height() < (viewportBottom - viewportTop) * 0.45) continue
            val overlap = (childRect.bottom.coerceAtMost(viewportBottom) - childRect.top.coerceAtLeast(viewportTop)).coerceAtLeast(0)
            val distFromCenter = kotlin.math.abs(childRect.centerY() - centerY)
            val score = overlap - distFromCenter
            if (score > bestScore) {
                bestScore = score
                best = child
            }
        }
        return best ?: container
    }

    private fun isLikelyBottomNav(node: AccessibilityNodeInfo, screenH: Int): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        return r.top >= screenH * 0.91
    }

    private fun cleanCreator(raw: String): String {
        return raw.trim()
            .replace(trailingCreatorSuffix, "")
            .trim()
            .take(80)
    }

    private fun cleanCaption(raw: String): String {
        return raw.trim()
            .replace(trailingCaptionSuffix, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(500)
    }

    private fun isVolatileOrNoise(value: String): Boolean {
        val lower = value.trim().lowercase()
        if (lower.isEmpty()) return true
        if (lower in volatileLabels) return true
        if (noiseOnly.matches(lower)) return true
        if (engagementOrTime.matches(lower)) return true
        return false
    }

    private fun normalizeKey(value: String): String {
        return value.lowercase().replace(nonAlnum, "")
    }
}
