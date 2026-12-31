package com.vela.browser

import android.app.Activity
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.SiteConfig

internal fun Activity.showLayoutZoomDialog(
    host: String,
    initial: Int,
    confirmEnable: Boolean = false,
    preview: (Int) -> Unit = {},
    save: (Int) -> Unit
) {
    val (dialog, root, pal) = buildAppDialog()
    val levels = SiteConfig.LAYOUT_ZOOM_RANGE
    root.isFocusableInTouchMode = true
    root.requestFocus()
    root.addView(TextView(this).apply {
        text = "布局缩放"
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(pal.text)
        setPadding(dp(16), dp(6), dp(16), dp(6))
    })
    root.addView(TextView(this).apply {
        text = host
        textSize = 14f
        setTextColor(pal.muted)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.MIDDLE
        setPadding(dp(16), 0, dp(16), dp(12))
    })
    val controls = LinearLayout(this).apply { gravity = Gravity.CENTER }
    root.addView(controls)
    val input = EditText(this).apply {
        contentDescription = "布局缩放百分比"
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_NUMBER
        imeOptions = EditorInfo.IME_ACTION_DONE
        gravity = Gravity.CENTER
        textSize = 20f
        setTextColor(pal.text)
        setBackgroundResource(R.drawable.ui_underline)
        setSelectAllOnFocus(true)
        filters = arrayOf(InputFilter { source, start, end, dest, from, to ->
            if ((start until end).all { source[it] in '0'..'9' }) null else dest.subSequence(from, to)
        })
    }
    val hint = TextView(this).apply {
        text = "请输入 50～200 的整数"
        gravity = Gravity.CENTER
        textSize = 13f
        setTextColor(pal.muted)
        setPadding(0, dp(8), 0, dp(8))
    }
    root.addView(hint)
    fun render(value: Int) {
        input.setText(value.toString())
        input.selectAll()
    }
    fun validValue() = input.text.toString().toIntOrNull()?.takeIf { it in levels }
    fun readValue(): Int? {
        validValue()?.let { return it }
        hint.setTextColor(pal.accent)
        input.requestFocus()
        input.selectAll()
        input.error = hint.text
        return null
    }
    fun stepButton(label: String, description: String, delta: Int) {
        controls.addView(textButton(label, pal.accent) {
            readValue()?.let { render((it + delta).coerceIn(levels)) }
        }.apply {
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 22f
        }, dp(56), dp(52))
    }
    stepButton("−", "缩小布局", -5)
    controls.addView(input, dp(76), dp(52))
    controls.addView(TextView(this).apply {
        text = "%"
        textSize = 18f
        setTextColor(pal.text)
        gravity = Gravity.CENTER
        setOnClickListener {
            input.requestFocus()
            input.selectAll()
            getSystemService(InputMethodManager::class.java)?.showSoftInput(input, 0)
        }
    }, dp(32), dp(52))
    stepButton("+", "放大布局", 5)
    render(initial)

    // Incomplete input leaves the last valid preview in effect.
    var current = initial
    fun savePreview() {
        if (current == initial) return
        if (confirmEnable) {
            appAlert(
                title = "启用网站设定",
                message = "调整布局缩放会同时启用 $host 已停用的其他网站设定。",
                positive = "启用", negative = "取消",
                onPositive = { save(current) },
                onNegative = { preview(initial) },
                onDismiss = { preview(initial) }
            )
        } else save(current)
    }
    dialog.setOnCancelListener { savePreview() }
    fun submit() {
        if (readValue() == null) return
        dialog.dismiss()
        savePreview()
    }
    input.setOnEditorActionListener { _, action, _ ->
        if (action != EditorInfo.IME_ACTION_DONE) false else {
            submit()
            true
        }
    }
    val actions = LinearLayout(this).apply { setPadding(dp(4), 0, dp(4), 0) }
    fun action(label: String, click: () -> Unit) =
        textButton(label, pal.accent, click).apply {
            gravity = Gravity.CENTER
            minHeight = dp(56)
            actions.addView(this)
        }
    action("恢复默认") { render(100) }
    actions.addView(Space(this), LinearLayout.LayoutParams(0, 0, 1f))
    val restore = action("还原") { render(initial) }
    restore.visibility = View.GONE
    action("确定") { submit() }
    root.addView(actions)
    input.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            val value = validValue() ?: return
            hint.setTextColor(pal.muted)
            input.error = null
            if (value == current) return
            current = value
            restore.visibility = if (value == initial) View.GONE else View.VISIBLE
            preview(value)
        }
    })
}
