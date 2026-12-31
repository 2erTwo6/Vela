package com.vela.browser.download

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.vela.browser.R
import com.vela.browser.dp
import com.vela.browser.palette
import com.vela.browser.ripple

internal class ThreadSelector(context: Context) : LinearLayout(context) {
    private val pal = context.palette()
    private val slider = SeekBar(context).apply {
        min = 1
        max = MAX_THREADS
        progress = DEFAULT_THREADS
        thumbTintList = ColorStateList.valueOf(pal.accent)
        progressTintList = thumbTintList
        contentDescription = "下载线程数"
    }
    val count get() = slider.progress

    init {
        orientation = VERTICAL
        setPadding(context.dp(16), context.dp(4), context.dp(16), 0)
        val label = TextView(context).apply {
            textSize = 14f
            setTextColor(pal.text)
        }
        addView(label)
        val row = LinearLayout(context)
        addView(row)
        fun button(symbol: String, description: String, delta: Int) = TextView(context).apply {
            text = symbol
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 22f
            setTextColor(pal.accent)
            background = context.ripple()
            setOnClickListener { slider.progress = count + delta }
            row.addView(this, LayoutParams(context.dp(44), context.dp(48)))
        }
        val minus = button("−", "减少线程", -1)
        row.addView(slider, LayoutParams(0, context.dp(48), 1f))
        val plus = button("+", "增加线程", 1)
        fun render() {
            label.text = context.getString(R.string.download_threads, count, MAX_THREADS)
            minus.isEnabled = count > slider.min
            plus.isEnabled = count < slider.max
            minus.alpha = if (minus.isEnabled) 1f else 0.35f
            plus.alpha = if (plus.isEnabled) 1f else 0.35f
        }
        render()
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) = render()
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }
}
