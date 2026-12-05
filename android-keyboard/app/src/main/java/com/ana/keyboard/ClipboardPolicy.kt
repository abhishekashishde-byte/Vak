package com.ana.keyboard

/** Limits apply to stored and quick-paste payloads, never just their previews. */
object ClipboardPolicy {
    const val MAX_CHARACTERS = 20_000
    const val MAX_ITEMS = 20
    const val HISTORY_TTL_MS = 60 * 60 * 1000L
    const val OTP_TTL_MS = 60_000L
    private val otpContext = Regex("""\b(otp|one[ -]?time(?: password| code)?|verification[ -]?code|sms[ -]?code|auth(?:entication)?[ -]?code|security[ -]?code|passcode|login[ -]?code|(?:your|dein|ihr)(?:[ -]login)?[ -]code|anmeldecode|bestätigungscode|bestaetigungscode|einmal(?:passwort|code)|sicherheitscode|verifizierungscode)\b""", RegexOption.IGNORE_CASE)
    private val digits = Regex("""(?<![\p{L}\d])\d{4,8}(?![\p{L}\d])""")
    private val addressContext = Regex("""\b(postcode|postal|zip|plz|postleitzahl|street|straße|strasse|address|adresse)\b""", RegexOption.IGNORE_CASE)

    fun boundedText(text: String): String {
        val count = text.codePointCount(0, text.length)
        return if (count <= MAX_CHARACTERS) text else text.substring(0, text.offsetByCodePoints(0, MAX_CHARACTERS))
    }
    fun isOtpField(hints: String): Boolean = otpContext.containsMatchIn(hints) && !addressContext.containsMatchIn(hints)
    fun containsOtp(text: String, label: String = ""): Boolean =
        (otpContext.containsMatchIn(text.take(2_000)) || isOtpField(label)) && digits.containsMatchIn(text.take(2_000))

    /** A short number alone is never an OTP outside an explicitly recognized OTP field. */
    fun otpCode(text: String, label: String = "", otpField: Boolean = false): String? {
        val limited = text.take(2_000)
        if (otpField && limited.trim().matches(Regex("\\d{4,8}"))) return limited.trim()
        val matches = digits.findAll(limited).toList()
        if (matches.size != 1) return null
        val number = matches.single()
        val nearby = limited.substring((number.range.first - 80).coerceAtLeast(0), (number.range.last + 81).coerceAtMost(limited.length))
        if (addressContext.containsMatchIn(nearby)) return null
        return number.value.takeIf { otpContext.containsMatchIn(nearby) || isOtpField(label) }
    }
    fun expired(createdAt: Long, ttl: Long, now: Long): Boolean = createdAt <= 0 || createdAt > now + 5_000 || now - createdAt >= ttl

    fun access(active: Boolean, incognito: Boolean, password: Boolean, noLearning: Boolean, privateApp: Boolean, otpField: Boolean): Access =
        if (!active || incognito || password || noLearning || privateApp) Access.NONE else if (otpField) Access.OTP_ONLY else Access.NORMAL

    enum class Access { NONE, OTP_ONLY, NORMAL }
}
