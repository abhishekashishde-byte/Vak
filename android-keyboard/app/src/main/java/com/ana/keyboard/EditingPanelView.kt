package com.ana.keyboard

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class EditingPanelView(context: Context, private val action: (String) -> Unit) : LinearLayout(context) {
    private var selectButton: Button? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    init {
        orientation = VERTICAL; setBackgroundColor(Color.rgb(26, 26, 28))
        addView(TextView(context).apply {
            text = "Editing • commands depend on the receiving app"; textSize = 12f
            setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        listOf(listOf("ABC", "Up", "Select"), listOf("Left", "Down", "Right"),
            listOf("Select all", "Cut", "Copy"), listOf("Paste", "Undo", "Redo")).forEach { labels ->
            val row = LinearLayout(context)
            labels.forEach { label ->
                val button = Button(context).apply {
                    text = label; isAllCaps = false; minWidth = 0; minimumWidth = 0
                    textSize = 13f; setTextColor(Color.WHITE)
                    setOnClickListener { action(label) }
                }
                if (label == "Select") selectButton = button
                row.addView(button, LayoutParams(0, 0, 1f).apply { height = dp(48) })
            }
            addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }
    fun setSelecting(selecting: Boolean) { selectButton?.text = if (selecting) "Select ✓" else "Select" }
}
