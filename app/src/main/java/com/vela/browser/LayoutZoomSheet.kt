package com.vela.browser

import android.app.Activity
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.vela.browser.data.SiteConfig

internal fun Activity.showLayoutZoomSheet(
    host: String,
    initial: Int,
    confirmEnable: Boolean = false,
    preview: (Int) -> Unit = {},
    save: (Int) -> Unit
) {
    val sheet = showSheet("布局缩放", "完成") {}
    val levels = SiteConfig.LAYOUT_ZOOM_RANGE
    var saved = initial
    var needsConfirmation = confirmEnable
    val controls = LinearLayout(this)
    fun button(label: String, width: Int, description: String) = TextView(this).apply {
        text = label
        contentDescription = description
        gravity = Gravity.CENTER
        textSize = if (label.isEmpty()) 15f else 22f
        setTextColor(sheet.pal.accent)
        background = ripple()
        controls.addView(this, LinearLayout.LayoutParams(dp(width), dp(48)))
    }
    val minus = button("−", 48, "缩小布局")
    val reset = button("", 64, "恢复默认缩放")
    val plus = button("+", 48, "放大布局")
    sheet.body.addView(rowView(null, host, "点百分比恢复默认", controls).apply {
        isClickable = false
        isFocusable = false
        contentDescription = null
    })
    val slider = SeekBar(this).apply {
        max = (levels.last - levels.first) / levels.step
        thumbTintList = ColorStateList.valueOf(sheet.pal.accent)
        progressTintList = thumbTintList
        setPadding(dp(24), 0, dp(24), 0)
    }
    sheet.body.addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

    fun render(value: Int) {
        slider.progress = (value - levels.first) / levels.step
        slider.contentDescription = "布局缩放 $value%"
        reset.text = String.format(java.util.Locale.ROOT, "%d%%", value)
        reset.contentDescription = "布局缩放 $value%，点击恢复 100%"
        minus.isEnabled = value > levels.first
        plus.isEnabled = value < levels.last
        minus.alpha = if (minus.isEnabled) 1f else 0.35f
        plus.alpha = if (plus.isEnabled) 1f else 0.35f
    }

    fun change(value: Int) {
        if (value == saved || value !in levels) return
        fun commit() {
            needsConfirmation = false
            saved = value
            save(value)
            render(value)
        }
        if (needsConfirmation) {
            render(saved)
            preview(saved)
            confirm("启用网站设定", "调整布局缩放会同时启用 $host 已停用的其他网站设定。", "启用") { commit() }
        } else commit()
    }

    minus.setOnClickListener { change(saved - levels.step) }
    plus.setOnClickListener { change(saved + levels.step) }
    reset.setOnClickListener { change(100) }
    render(saved)
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        private var dragging = false
        override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
        override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
            if (!fromUser) return
            val value = levels.first + progress * levels.step
            // Preview the current tab while dragging. Persist once on release.
            if (dragging) {
                render(value)
                preview(value)
            } else change(value)
        }
        override fun onStopTrackingTouch(bar: SeekBar) {
            dragging = false
            change(levels.first + bar.progress * levels.step)
        }
    })
}
