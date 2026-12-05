package com.ana.keyboard

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView

class EmojiPanelView(context: Context) : LinearLayout(context) {
    interface Listener {
        fun onEmoji(emoji: String)
        fun onGifRequested()
        fun onBackToLetters()
        fun onBackspace()
    }
    var listener: Listener? = null
    private val grid = LinearLayout(context).apply { orientation = VERTICAL }
    private var query = ""
    private var category = "Faces"
    private var popup: PopupWindow? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    init {
        orientation = VERTICAL; setBackgroundColor(Color.rgb(26, 26, 26))
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(button("ABC") { listener?.onBackToLetters() }, LayoutParams(dp(64), dp(40)))
        header.addView(TextView(context).apply { text = "Emoji"; setTextColor(Color.WHITE); gravity = Gravity.CENTER }, LayoutParams(0, dp(40), 1f))
        header.addView(button("⌫") { listener?.onBackspace() }.apply { contentDescription = "Delete previous character" }, LayoutParams(dp(56), dp(40)))
        header.addView(button("GIF") { listener?.onGifRequested() }, LayoutParams(dp(56), dp(40)))
        addView(header)
        addView(DrawerSearchView(context, "Search emoji (e.g. happy, hund, chai)") { query = it; render() })
        val tabs = LinearLayout(context)
        EmojiCatalog.categories.forEach { name -> tabs.addView(button(name) { category = name; render() }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))) }
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        addView(ScrollView(context).apply { addView(grid) }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        render()
    }
    fun refresh() { render() }
    private fun choose(value: String) {
        listener?.onEmoji(value)
        // The service records recents only after a successful insertion and privacy check.
        if (category == "Recent") post { render() }
        popup?.dismiss()
    }
    private fun render() {
        grid.removeAllViews()
        val recent = if (KeyboardPrivacySession.protectedInput || KeyboardPrefs.incognitoEnabled(context)) emptyList() else KeyboardPrefs.recentEmoji(context)
        val values = EmojiCatalog.search(query, category, recent)
        if (values.isEmpty()) grid.addView(TextView(context).apply {
            text = if (category == "Recent" && query.isBlank()) "Your recent emoji will appear here" else "No matching emoji"
            setTextColor(Color.LTGRAY); setPadding(dp(8), dp(20), dp(8), dp(16))
        })
        values.chunked(8).forEach { items ->
            val row = LinearLayout(context)
            items.forEach { glyph ->
                row.addView(button(glyph) { choose(glyph) }.apply {
                    textSize = 23f; setPadding(0, 0, 0, 0)
                    val entry = EmojiCatalog.entries.firstOrNull { glyph in EmojiCatalog.variants(it) }
                    contentDescription = entry?.keywords?.substringBefore('|') ?: glyph
                    if (entry?.tones == true) setOnLongClickListener {
                        val anchor = this
                        popup?.dismiss()
                        val variants = LinearLayout(context)
                        EmojiCatalog.variants(entry).forEachIndexed { index, tone ->
                            variants.addView(button(tone) { choose(tone) }.apply {
                                textSize = 23f; contentDescription = "${entry.keywords} skin tone $index"
                            }, LayoutParams(dp(46), dp(48)))
                        }
                        popup = PopupWindow(variants, dp(276), dp(52), true).apply {
                            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.DKGRAY))
                            isOutsideTouchable = true; elevation = dp(8).toFloat(); showAsDropDown(anchor)
                        }
                        true
                    }
                }, LayoutParams(0, dp(46), 1f))
            }
            repeat(8 - items.size) { row.addView(TextView(context), LayoutParams(0, dp(46), 1f)) }
            grid.addView(row)
        }
    }
    override fun onDetachedFromWindow() { popup?.dismiss(); super.onDetachedFromWindow() }
    private fun button(value: String, click: () -> Unit) = Button(context).apply {
        text = value; isAllCaps = false; textSize = 12f; minWidth = 0; minimumWidth = 0
        setTextColor(Color.WHITE); setBackgroundColor(Color.rgb(38, 38, 40)); setOnClickListener { click() }
    }
}
