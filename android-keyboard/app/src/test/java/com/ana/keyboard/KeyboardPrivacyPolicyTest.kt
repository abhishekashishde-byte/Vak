package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class KeyboardPrivacyPolicyTest {
    @Test fun sensitiveApplicationsShareThePrivateInputGate() {
        listOf("com.bitwarden.mobile", "com.onepassword.android", "com.n26.android", "de.sparkasse.mobile",
            "com.proton.pass", "com.samsung.android.samsungpass").forEach { app ->
            assertTrue(app, KeyboardPrivacyPolicy.isProtectedInput(false, false, false, app))
        }
        assertFalse(KeyboardPrivacyPolicy.isProtectedInput(false, false, false, "com.whatsapp"))
        assertFalse(KeyboardPrivacyPolicy.isSensitivePackage(null))
    }

    @Test fun passwordOtpAndBrowserNoLearningFlagsAreEachSufficient() {
        assertTrue(KeyboardPrivacyPolicy.isProtectedInput(true, false, false, "com.browser"))
        assertTrue(KeyboardPrivacyPolicy.isProtectedInput(false, true, false, "com.browser"))
        assertTrue(KeyboardPrivacyPolicy.isProtectedInput(false, false, true, "com.browser"))
    }

    @Test fun privacyAndLockedStorageNeverAllowAutomaticLearning() {
        for (privateInput in listOf(false, true)) for (incognito in listOf(false, true)) for (ready in listOf(false, true)) {
            assertEquals(!privateInput && !incognito && ready,
                KeyboardPrivacyPolicy.canLearn(privateInput, incognito, ready))
        }
    }
}
