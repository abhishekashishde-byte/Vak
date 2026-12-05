package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class ClipboardPolicyTest {
    @Test fun enlargedLimitPreservesWhitespaceNewlinesAndUnicode() {
        val text = "  " + "x".repeat(18_000) + "\nGrüße नमस्ते 🙂  "
        assertEquals(text, ClipboardPolicy.boundedText(text))
        val capped = ClipboardPolicy.boundedText("🙂".repeat(20_001))
        assertEquals(20_000, capped.codePointCount(0, capped.length))
        assertFalse(capped.last().isHighSurrogate())
    }
    @Test fun otpNeedsContextAndNeverGuessesPostcodesByLength() {
        for (text in listOf("70825", "123456", "Postcode 70825", "PLZ 70825 Korntal", "Street 42, 70825", "Phone 0711234567")) assertNull(text, ClipboardPolicy.otpCode(text))
        assertEquals("123456", ClipboardPolicy.otpCode("Your verification code is 123456"))
        assertEquals("654321", ClipboardPolicy.otpCode("Dein Bestätigungscode: 654321"))
        assertEquals("123456", ClipboardPolicy.otpCode("123456", otpField = true))
        assertNull(ClipboardPolicy.otpCode("postcode 70825", otpField = true))
        assertNull(ClipboardPolicy.otpCode("OTP 123456; call 07111"))
        assertTrue(ClipboardPolicy.containsOtp("OTP 123456; call 07111"))
        assertEquals("123456", ClipboardPolicy.otpCode("Your code is 123456"))
        assertFalse(ClipboardPolicy.isOtpField("postal code"))
    }
    @Test fun expiryHasNoRefreshOrPinnedCodeException() {
        assertFalse(ClipboardPolicy.expired(1000, 60_000, 60_999))
        assertTrue(ClipboardPolicy.expired(1000, 60_000, 61_000))
        assertTrue(ClipboardPolicy.expired(100_000, 60_000, 1000))
    }
    @Test fun privateGatesLeaveOnlyNarrowOtpAccess() {
        val normal = ClipboardPolicy.access(true, false, false, false, false, false)
        assertEquals(ClipboardPolicy.Access.NORMAL, normal)
        assertEquals(ClipboardPolicy.Access.OTP_ONLY, ClipboardPolicy.access(true, false, false, false, false, true))
        assertEquals(ClipboardPolicy.Access.NONE, ClipboardPolicy.access(false, false, false, false, false, false))
        assertEquals(ClipboardPolicy.Access.NONE, ClipboardPolicy.access(true, true, false, false, false, true))
        assertEquals(ClipboardPolicy.Access.NONE, ClipboardPolicy.access(true, false, true, false, false, true))
        assertEquals(ClipboardPolicy.Access.NONE, ClipboardPolicy.access(true, false, false, true, false, true))
        assertEquals(ClipboardPolicy.Access.NONE, ClipboardPolicy.access(true, false, false, false, true, true))
    }
}
