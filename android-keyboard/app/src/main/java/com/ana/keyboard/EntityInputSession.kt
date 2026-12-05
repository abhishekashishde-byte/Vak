package com.ana.keyboard

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/** Retains the old field's connection/snapshot until finish, including clipboard-driven edits. */
class EntityInputSession(private val context: Context) {
    private var connection: InputConnection? = null
    private var info: EditorInfo? = null
    private var baseline: String? = null
    private var changed = false
    private var protected = true
    private var latest: EntityPolicy.Candidate? = null

    fun start(info: EditorInfo?, connection: InputConnection?, protectedInput: Boolean) {
        this.info = info; this.connection = connection; protected = protectedInput
        baseline = if (protectedInput || KeyboardPrefs.incognitoEnabled(context) || !KeyboardPrefs.entitySuggestionsEnabled(context)) null else connection?.let(EntityEditor::readField)
        changed = false; latest = null
    }
    fun boundTo(connection: InputConnection?): Boolean = this.connection === connection && this.info != null
    fun noteEdit() { changed = true }
    fun refresh(protectedInput: Boolean): EntityPolicy.Candidate? {
        if (protected || protectedInput || KeyboardPrefs.incognitoEnabled(context) || !KeyboardPrefs.entitySuggestionsEnabled(context)) {
            latest = null; return null
        }
        val editor = connection ?: return null
        val field = EntityEditor.readField(editor)
        if (field != null && field != baseline) changed = true
        if (!changed) return null
        val category = FormMemory.category(info)
        val value = if (category == null) EntityEditor.emailAtCursor(editor) else field
        if (field == null && value == null) return latest
        val type = category ?: "email"
        if (!FormMemory.categoryAllowed(context, type)) { latest = null; return null }
        latest = value?.let { EntityPolicy.normalize(type, it) }?.let { EntityPolicy.Candidate(type, it) }
        return latest
    }
    fun finish(protectedInput: Boolean): EntityPolicy.Candidate? {
        val candidate = refresh(protectedInput)
        if (candidate != null) {
            if (candidate.category == "email") KeyboardPrefs.rememberEmail(context, candidate.value)
            else FormMemory.remember(context, candidate.category, candidate.value)
        }
        connection = null; info = null; baseline = null; latest = null
        return candidate
    }
}
