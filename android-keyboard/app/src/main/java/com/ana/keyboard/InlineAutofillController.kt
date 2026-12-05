package com.ana.keyboard

import android.annotation.TargetApi
import android.content.Context
import android.os.Bundle
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.LinearLayout
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import java.util.IdentityHashMap

/** Hosts provider-owned views without reading their credentials or copying them into memory. */
@TargetApi(30)
class InlineAutofillController(private val context: Context) {
    interface Item {
        val key: Any
        fun inflate(callback: (View?) -> Unit)
    }
    private var generation = 0L
    private var requestGeneration = -1L
    private var host: LinearLayout? = null
    private var visibility: (Boolean) -> Unit = {}
    private var current = emptyList<Item>()
    private val cache = IdentityHashMap<Any, View?>()
    private val inFlight = java.util.Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun newSession() {
        generation++; requestGeneration = -1
        current = emptyList(); cache.clear(); inFlight.clear()
        host?.removeAllViews(); visibility(false)
    }
    fun bind(host: LinearLayout, visibility: (Boolean) -> Unit) {
        this.host?.removeAllViews()
        this.host = host; this.visibility = visibility
        refreshHost()
    }
    fun request(uiExtras: Bundle): InlineSuggestionsRequest? {
        newSession()
        if (!KeyboardPrefs.inlineAutofillEnabled(context) || UiVersions.INLINE_UI_VERSION_1 !in UiVersions.getVersions(uiExtras)) return null
        requestGeneration = generation
        val styles = UiVersions.newStylesBuilder().addStyle(InlineSuggestionUi.newStyleBuilder().build()).build()
        val width = (context.resources.displayMetrics.widthPixels - dp(16)).coerceAtLeast(dp(60))
        val spec = InlinePresentationSpec.Builder(Size(dp(60), dp(40)), Size(minOf(width, dp(320)), dp(40))).setStyle(styles).build()
        return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(3).build()
    }
    fun receive(suggestions: List<InlineSuggestion>): Boolean = receiveItems(suggestions.take(3).map { suggestion ->
        object : Item {
            override val key: Any = suggestion
            override fun inflate(callback: (View?) -> Unit) {
                suggestion.inflate(context, Size(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)), context.mainExecutor) { callback(it) }
            }
        }
    })
    internal fun receiveItems(items: List<Item>): Boolean {
        if (requestGeneration != generation) return false
        current = items.take(3)
        // Keep inflated views for the field session: providers may filter a chip
        // out and then return it again, and Android permits inflation only once.
        refreshHost()
        val session = generation
        for (item in current) {
            if (cache.containsKey(item.key) || !inFlight.add(item.key)) continue
            try {
                item.inflate { view ->
                    if (session != generation) return@inflate
                    inFlight.remove(item.key)
                    if (current.any { it.key === item.key }) cache[item.key] = view
                    refreshHost()
                }
            } catch (_: Exception) {
                inFlight.remove(item.key); cache[item.key] = null
            }
        }
        refreshHost()
        return current.isNotEmpty()
    }
    private fun refreshHost() {
        val target = host ?: return
        target.removeAllViews()
        for (item in current) cache[item.key]?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            target.addView(view)
        }
        visibility(target.childCount > 0)
    }
}
