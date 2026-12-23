package com.reelcounter.detection

class ReelDetector {
    private var current: String? = null
    fun shouldCount(candidate: ReelCandidate): Boolean {
        if (candidate.fingerprint == current) return false
        current = candidate.fingerprint
        return true
    }
}
