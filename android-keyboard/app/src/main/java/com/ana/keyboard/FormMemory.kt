package com.ana.keyboard

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.json.JSONArray

/** Encrypted phrase/entity memory, with opt-in automatic address/phone/IBAN capture. */
object FormMemory {
    private fun store(context: Context) = SecurePreferences.open(context, "ana_form_memory")

    fun category(info: EditorInfo?): String? {
        if (info == null) return null
        val hint = listOfNotNull(info.hintText?.toString(), info.label?.toString(), info.fieldName).joinToString(" ")
        val klass = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return EntityPolicy.category(hint,
            email = klass == InputType.TYPE_CLASS_TEXT && variation in setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS),
            postal = klass == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS,
            phone = klass == InputType.TYPE_CLASS_PHONE)
    }

    fun enabled(context: Context): Boolean = store(context).getBoolean("enabled", false)
    fun setEnabled(context: Context, enabled: Boolean) { store(context).edit().putBoolean("enabled", enabled).apply() }
    fun sensitiveEntityEnabled(context: Context, category: String): Boolean = store(context).getBoolean("allow_$category", false)
    fun setSensitiveEntityEnabled(context: Context, category: String, enabled: Boolean) {
        if (category in setOf("phone", "iban")) store(context).edit().putBoolean("allow_$category", enabled).apply()
    }
    fun categoryAllowed(context: Context, category: String): Boolean = when (category) {
        "phone", "iban" -> sensitiveEntityEnabled(context, category)
        else -> category in EntityPolicy.categories
    }
    private fun private(context: Context): Boolean = !KeyboardPrefs.entitySuggestionsEnabled(context) || KeyboardPrefs.incognitoEnabled(context) || KeyboardPrivacySession.protectedInput

    fun clear(context: Context) { store(context).edit().clear().apply() }
    private fun values(context: Context, category: String): List<String> {
        val raw = store(context).getString("values_$category", "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { EntityPolicy.normalize(category, array.optString(it)) }
        } catch (_: Exception) { emptyList() }
    }

    fun suggestions(context: Context, category: String, prefix: String): List<String> {
        if (private(context) || !categoryAllowed(context, category)) return emptyList()
        val key = EntityPolicy.prefixKey(prefix)
        return values(context, category).filter { EntityPolicy.prefixKey(it).startsWith(key) }.take(3)
    }

    fun contains(context: Context, category: String, value: String): Boolean =
        values(context, category).any { EntityPolicy.prefixKey(it) == EntityPolicy.prefixKey(value) }

    fun remember(context: Context, category: String, value: String, explicit: Boolean = false) {
        if (private(context) || !categoryAllowed(context, category)) return
        if (!explicit && !enabled(context) && category !in setOf("phone", "iban")) return
        val clean = EntityPolicy.normalize(category, value) ?: return
        val next = (listOf(clean) + values(context, category)).distinctBy(EntityPolicy::prefixKey).take(24)
        store(context).edit().putString("values_$category", JSONArray(next).toString()).apply()
        if (category == "address") EntityPolicy.addressParts(clean).forEach { (type, part) -> remember(context, type, part, true) }
    }
}
