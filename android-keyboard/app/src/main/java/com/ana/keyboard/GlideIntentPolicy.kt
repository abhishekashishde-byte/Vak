package com.ana.keyboard

object GlideIntentPolicy {
    fun shouldStart(elapsedMs: Long, distanceDp: Float, crossedKeys: Int, overlapping: Boolean): Boolean {
        if (overlapping || elapsedMs < 110 || distanceDp < 42f) return false
        if (distanceDp / elapsedMs.coerceAtLeast(1) < 0.08f) return false
        return crossedKeys >= 3 || (crossedKeys >= 2 && distanceDp >= 68f)
    }
}
