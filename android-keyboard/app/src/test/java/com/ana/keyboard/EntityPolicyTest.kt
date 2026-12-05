package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class EntityPolicyTest {
    @Test fun fieldTypesAndMultilingualHintsRecognizeStructuredFields() {
        assertEquals("address", EntityPolicy.category("", postal = true))
        assertEquals("email", EntityPolicy.category("", email = true))
        assertEquals("phone", EntityPolicy.category("", phone = true))
        assertEquals("postcode", EntityPolicy.category("Postleitzahl", postal = true))
        assertEquals("city", EntityPolicy.category("Wohnort", postal = true))
        assertEquals("street", EntityPolicy.category("Address line", postal = true))
        assertEquals("iban", EntityPolicy.category("IBAN"))
        assertNull(EntityPolicy.category("General message"))
    }

    @Test fun completeAddressesKeepLineBreaksAndSupplyGermanAddressParts() {
        val address = "Hauptstraße 42\n70825 Korntal-Münchingen"
        assertEquals(address, EntityPolicy.normalize("address", address))
        assertEquals(mapOf("street" to "Hauptstraße 42", "postcode" to "70825", "city" to "Korntal-Münchingen"), EntityPolicy.addressParts(address))
        assertEquals("hauptstraße 42 70825 korntal-münchingen", EntityPolicy.prefixKey(address))
        assertEquals("Hauptstraße 42", EntityPolicy.addressParts("Abi Ashish\n$address")["street"])
    }

    @Test fun phoneAndIbanValidatorsRejectCodesAndBadChecksums() {
        assertNull(EntityPolicy.normalize("phone", "70825"))
        assertNull(EntityPolicy.normalize("phone", "123456"))
        assertEquals("+49 711 1234567", EntityPolicy.normalize("phone", "+49 711 1234567"))
        assertEquals("DE89370400440532013000", EntityPolicy.normalize("iban", "DE89 3704 0044 0532 0130 00"))
        assertNull(EntityPolicy.normalize("iban", "DE89370400440532013001"))
    }

    @Test fun emailsRemainWholeAndOversizedInputIsNeverSilentlyTruncated() {
        assertEquals("alex.mueller@gmail.com", EntityPolicy.normalize("email", "alex.mueller@gmail.com"))
        assertNull(EntityPolicy.normalize("email", "alex@@example.com"))
        assertNull(EmailSuggestionPolicy.normalizeEmail("a@" + "b".repeat(260) + ".com"))
        assertNull(EntityPolicy.normalize("address", "A".repeat(513)))
    }
}
