package com.shaun.wakeup

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

object Pal {
    const val BG = 0xFF0F1115.toInt()
    const val CARD = 0xFF1B1E26.toInt()
    const val CARD2 = 0xFF262A34.toInt()
    const val ACCENT = 0xFFFF7A45.toInt()
    const val GREEN = 0xFF1ED760.toInt()
    const val TEXT = 0xFFF3F4F7.toInt()
    const val MUTED = 0xFF9BA1AD.toInt()
    const val DANGER = 0xFFFF5A5F.toInt()
    const val DARK_TEXT = 0xFF111111.toInt()
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
    setColor(color); cornerRadius = radius
}

fun Context.vbox(pad: Int = 0, block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
    block()
}

fun Context.hbox(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    block()
}

fun Context.label(text: CharSequence, size: Float = 16f, color: Int = Pal.TEXT, bold: Boolean = false) =
    TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

fun Context.btn(
    text: String,
    color: Int = Pal.ACCENT,
    textColor: Int = Pal.DARK_TEXT,
    onClick: () -> Unit
) = Button(this).apply {
    this.text = text
    isAllCaps = false
    textSize = 16f
    stateListAnimator = null
    setTextColor(textColor)
    background = rounded(color, dp(14).toFloat())
    setPadding(dp(16), dp(12), dp(16), dp(12))
    setOnClickListener { onClick() }
}

fun Context.card(block: LinearLayout.() -> Unit) = vbox(16) {
    background = rounded(Pal.CARD, dp(18).toFloat())
    block()
}

fun Context.check(text: String, checked: Boolean, onChange: (Boolean) -> Unit) = CheckBox(this).apply {
    this.text = text
    textSize = 16f
    isChecked = checked
    setTextColor(Pal.TEXT)
    buttonTintList = ColorStateList.valueOf(Pal.ACCENT)
    setOnCheckedChangeListener { _, b -> onChange(b) }
}

fun <T : View> LinearLayout.add(
    v: T,
    w: Int = MATCH,
    h: Int = WRAP,
    top: Int = 0,
    weight: Float = 0f
): T {
    addView(v, LinearLayout.LayoutParams(w, h, weight).apply { topMargin = context.dp(top) })
    return v
}

fun Context.seekRow(
    title: String,
    min: Int,
    max: Int,
    value: Int,
    fmt: (Int) -> String = { it.toString() },
    onChange: (Int) -> Unit
): LinearLayout {
    val tv = label("$title: ${fmt(value)}", 15f, Pal.MUTED)
    val sb = SeekBar(this).apply {
        this.max = max - min
        progress = (value - min).coerceIn(0, max - min)
        progressTintList = ColorStateList.valueOf(Pal.ACCENT)
        thumbTintList = ColorStateList.valueOf(Pal.ACCENT)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = p + min
                tv.text = "$title: ${fmt(v)}"
                onChange(v)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }
    return vbox {
        add(tv)
        add(sb, top = 4)
    }
}

fun formatTime(hour: Int, minute: Int): String {
    val h12 = if (hour % 12 == 0) 12 else hour % 12
    val ampm = if (hour < 12) "AM" else "PM"
    return "%d:%02d %s".format(h12, minute, ampm)
}

fun formatUntil(ms: Long): String {
    val mins = ((ms + 59_999) / 60_000).coerceAtLeast(1)
    val h = mins / 60
    val m = mins % 60
    return when {
        h == 0L -> "$m min"
        m == 0L -> "${h}h"
        else -> "${h}h ${m}m"
    }
}
