package com.reelcounter.detection

data class ReelCandidate(val creator: String, val caption: String, val fingerprint: String, val isReelsFeed: Boolean)

object InstagramConfig {
    const val PACKAGE = "com.instagram.android"
    private val reelHints = listOf("reel", "reels_viewer", "clips_viewer", "clips_tab")
    private val generic = setOf("reels", "instagram", "follow", "like", "comment", "share", "send", "more", "audio", "original audio", "sponsored", "see translation")

    fun inspect(root: android.view.accessibility.AccessibilityNodeInfo?): ReelCandidate? {
        if (root == null) return null
        val text = mutableListOf<String>(); val ids = mutableListOf<String>()
        val stack = java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>(); stack.add(root)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 350) {
            val n = stack.removeFirst()
            n.text?.toString()?.trim()?.takeIf { it.length >= 2 }?.let { text.add(it) }
            n.contentDescription?.toString()?.trim()?.takeIf { it.length >= 2 }?.let { text.add(it) }
            n.viewIdResourceName?.let { ids.add(it.lowercase()) }
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
        val all = (text + ids).joinToString(" ").lowercase()
        val feed = reelHints.any { all.contains(it) } || text.any { it.equals("Reels", true) }
        if (!feed) return null
        val meaningful = text.map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 3 && it.lowercase() !in generic && !it.startsWith("http", true) }
            .distinct().take(24)
        val creator = meaningful.firstOrNull { it.startsWith("@") || (it.matches(Regex("[A-Za-z0-9._]{2,30}")) && !it.contains(" ")) }.orEmpty()
        val caption = meaningful.firstOrNull { it.length > 18 && !it.startsWith("@") }.orEmpty()
        // Include the visible text signature so Reels without author/caption labels can still advance.
        val signature = meaningful.joinToString("|").lowercase()
        val fingerprint = if (signature.isNotBlank()) signature else "reels-screen"
        return ReelCandidate(creator, caption, fingerprint, true)
    }
}
