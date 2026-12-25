package com.vela.browser

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

fun Context.appSwitchSettingRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
): LinearLayout {
    val pal = palette()
    val row = appSettingRow(title, summary, enabled = enabled)
    val sw = makeSwitch(checked, pal) { value -> if (enabled) onChange(value) }
    sw.isEnabled = enabled
    sw.alpha = if (enabled) 1f else 0.5f
    row.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        marginStart = dp(8)
    })
    if (enabled) {
        row.isClickable = true
        row.isFocusable = true
        row.setOnClickListener { sw.isChecked = !sw.isChecked }
    }
    return row
}

fun Context.appGestureSectionLabel(text: String): TextView {
    val pal = palette()
    return TextView(this).apply {
        this.text = text
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(pal.accent)
        setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = false
        setPadding(dp(16), dp(12), dp(16), dp(4))
    }
}

fun Context.appShortcutRow(keys: String, label: String): LinearLayout {
    val pal = palette()
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        foreground = ripple(false)
        addView(TextView(this@appShortcutRow).apply {
            text = keys
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.text)
            setTypeface(typeface, Typeface.BOLD)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(TextView(this@appShortcutRow).apply {
            text = label
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.text)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            includeFontPadding = false
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
}
