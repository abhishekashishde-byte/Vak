package com.ana.keyboard

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Local search keys avoid trying to open an IME from inside the active IME. */
class DrawerSearchView(context: Context, hint: String, private val changed: (String) -> Unit) : LinearLayout(context) {
    var query: String = ""; private set
    private val prompt = hint
    private val label = TextView(context)
    private val keys = LinearLayout(context)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    init {
        orientation = VERTICAL
        label.apply {
            text = prompt; textSize = 14f; setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(8), 0)
            contentDescription = prompt
            setOnClickListener { keys.visibility = if (keys.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        }
        val header = LinearLayout(context)
        header.addView(label, LayoutParams(0, dp(40), 1f))
        header.addView(key("Clear") { update("") }, LayoutParams(dp(62), dp(40)))
        addView(header)
        keys.orientation = VERTICAL; keys.visibility = View.GONE
        listOf("qwertyuiop", "asdfghjkl", "zxcvbnm", "0123456789").forEach { letters ->
            val row = LinearLayout(context)
            letters.forEach { letter -> row.addView(key(letter.toString()) { update(query + letter) }, LayoutParams(0, dp(30), 1f)) }
            keys.addView(row)
        }
        val row = LinearLayout(context)
        row.addView(key("Space") { update(query + " ") }, LayoutParams(0, dp(32), 1f))
        row.addView(key("⌫") { update(query.dropLast(1)) }, LayoutParams(0, dp(32), 1f))
        row.addView(key("Done") { keys.visibility = View.GONE }, LayoutParams(0, dp(32), 1f))
        keys.addView(row); addView(keys)
    }
    fun update(value: String) {
        query = value.take(80); label.text = query.ifEmpty { prompt }; changed(query)
    }
    private fun key(value: String, click: () -> Unit) = Button(context).apply {
        text = value; isAllCaps = false; textSize = 12f
        minWidth = 0; minimumWidth = 0; minimumHeight = 0; minHeight = 0
        setPadding(0, 0, 0, 0); setTextColor(Color.WHITE); setBackgroundColor(Color.rgb(48, 48, 52))
        contentDescription = "Search $value"; setOnClickListener { click() }
    }
}
