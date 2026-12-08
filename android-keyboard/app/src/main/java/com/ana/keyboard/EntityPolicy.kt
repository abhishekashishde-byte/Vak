package com.ana.keyboard

/** Structured values are kept separate from ordinary word learning. */
object EntityPolicy {
    val categories = setOf("email", "street", "postcode", "city", "address", "phone", "iban")
    data class Candidate(val category: String, val value: String)

    fun category(hint: String, email: Boolean = false, postal: Boolean = false, phone: Boolean = false): String? {
        val text = hint.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
            .replace('_', ' ')
            .lowercase()
        fun matches(pattern: String) = Regex(pattern).containsMatchIn(text)
        return when {
            matches("\\biban\\b") -> "iban"
            email || matches("\\b(e[ -]?mail|mail[ -]?address)\\b") -> "email"
            matches("\\b(postleitzahl|plz|postal[ -]?code|zip[ -]?code)\\b") -> "postcode"
            matches("\\b(stadt|city|ort|wohnort|town)\\b") -> "city"
            matches("\\b(straße|strasse|street|address[ -]?line|anschrift)\\b") -> "street"
            phone || matches("\\b(telefon|telephone|phone|mobile[ -]?number|rufnummer)\\b") -> "phone"
            postal || matches("\\b(address|adresse|postal[ -]?address)\\b") -> "address"
            else -> null
        }
    }

    fun normalize(category: String, value: String): String? {
        if (category !in categories || value.length > 512 || value.any { it == '\u0000' }) return null
        val clean = value.trim().replace("\r\n", "\n")
        if (clean.length < 2) return null
        return when (category) {
            "email" -> EmailSuggestionPolicy.normalizeEmail(clean)
            "postcode" -> clean.uppercase().takeIf { it.length in 3..12 && it.any(Char::isDigit) && it.all { c -> c.isLetterOrDigit() || c == ' ' || c == '-' } }
            "city" -> clean.takeIf { it.length <= 120 && it.any(Char::isLetter) && it.all { c -> c.isLetter() || c in " .'-’" } }
            "street", "address" -> clean.takeIf { it.any(Char::isLetter) && it.any(Char::isDigit) && (category == "address" || '\n' !in it) }
            "phone" -> clean.takeIf { it.count(Char::isDigit) in 7..15 && it.all { c -> c.isDigit() || c in "+ ()-/." } }
            "iban" -> clean.replace(" ", "").uppercase().takeIf(::validIban)
            else -> null
        }
    }

    fun prefixKey(value: String): String = value.trim().lowercase().replace(Regex("\\s+"), " ")

    fun addressParts(value: String): Map<String, String> {
        val lines = value.lines().map(String::trim).filter(String::isNotEmpty)
        val parts = linkedMapOf<String, String>()
        lines.firstOrNull { !it.matches(Regex("^\\d{5}\\s+.+$")) && normalize("street", it) != null }
            ?.let { parts["street"] = it }
        lines.forEach { line ->
            Regex("^(\\d{5})\\s+(.+)$").matchEntire(line)?.let { match ->
                parts["postcode"] = match.groupValues[1]
                normalize("city", match.groupValues[2])?.let { parts["city"] = it }
            }
        }
        return parts
    }

    private fun validIban(value: String): Boolean {
        if (!value.matches(Regex("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}"))) return false
        var remainder = 0
        for (c in value.drop(4) + value.take(4)) {
            val digits = if (c in 'A'..'Z') (c - 'A' + 10).toString() else c.toString()
            for (digit in digits) remainder = (remainder * 10 + (digit - '0')) % 97
        }
        return remainder == 1
    }
}
