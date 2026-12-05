package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class GlideIntentPolicyTest {
    @Test fun fastTapDriftAndOverlappingThumbsNeverBecomeGlide() {
        assertFalse(GlideIntentPolicy.shouldStart(70, 90f, 4, false))
        assertFalse(GlideIntentPolicy.shouldStart(200, 15f, 3, false))
        assertFalse(GlideIntentPolicy.shouldStart(200, 90f, 5, true))
        assertFalse(GlideIntentPolicy.shouldStart(2000, 60f, 3, false))
    }

    @Test fun deliberateSingleFingerPathsCanBecomeGlide() {
        assertTrue(GlideIntentPolicy.shouldStart(160, 80f, 3, false))
        assertTrue(GlideIntentPolicy.shouldStart(220, 80f, 2, false))
        assertFalse(GlideIntentPolicy.shouldStart(220, 50f, 2, false))
    }
}
