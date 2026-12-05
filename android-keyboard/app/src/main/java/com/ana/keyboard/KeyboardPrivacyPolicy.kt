package com.ana.keyboard

import java.util.Locale

/** One policy for automatic learning, entity memory, clipboard and cloud/voice tools. */
object KeyboardPrivacyPolicy {
    private val sensitivePackageTerms = listOf(
        "bank", "sparkasse", "dkb", "comdirect", "revolut", "n26", "paypal", "wallet",
        "finanz", "authenticator", "secureid", "bitwarden", "lastpass", "1password",
        "onepassword", "keepass", "dashlane", "protonpass", "proton.pass", "nordpass",
        "enpass", "keepersecurity", "samsung.android.samsungpass"
    )

    fun isSensitivePackage(packageName: String?): Boolean {
        val value = packageName?.lowercase(Locale.ROOT).orEmpty()
        return sensitivePackageTerms.any { value.contains(it) }
    }

    fun isProtectedInput(password: Boolean, otp: Boolean, noPersonalizedLearning: Boolean, packageName: String?): Boolean =
        password || otp || noPersonalizedLearning || isSensitivePackage(packageName)

    fun canLearn(protectedInput: Boolean, incognito: Boolean, storageAvailable: Boolean): Boolean =
        !protectedInput && !incognito && storageAvailable
}

/** Process-local gate also prevents already queued account sync from starting in private input. */
object KeyboardPrivacySession {
    @Volatile var protectedInput: Boolean = false
}
