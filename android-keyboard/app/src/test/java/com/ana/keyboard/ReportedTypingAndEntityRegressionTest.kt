package com.ana.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportedTypingAndEntityRegressionTest {
    @Test fun highConfidenceSlipsHaveImmediateReplacements() {
        assertEquals("good", TypingCorrections.replacement("goood"))
        assertEquals("thing", TypingCorrections.replacement("yhing"))
        assertEquals("with", TypingCorrections.replacement("wuth"))
        assertNull(TypingCorrections.replacement("mujhe"))
    }

    @Test fun editorMetadataRecognizesCommonFieldNames() {
        assertEquals("email", EntityPolicy.category("billingEmail"))
        assertEquals("email", EntityPolicy.category("mail_address"))
        assertEquals("street", EntityPolicy.category("shipping_address_line_1"))
        assertEquals("postcode", EntityPolicy.category("billingPostalCode"))
        assertEquals("phone", EntityPolicy.category("mobile_number"))
        assertNull(EntityPolicy.category("appSearch"))
    }
}
