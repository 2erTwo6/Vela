package com.vela.browser

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

fun Activity.appSheetHeader(
    sheet: AppSheet,
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null
) {
    val pal = sheet.pal
    sheet.body.setPadding(0, 0, 0, dp(10))
    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(16), dp(8), dp(8))
    }
    header.addView(TextView(this).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(pal.text)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    if (action != null && onAction != null) {
        header.addView(textButton(action, pal.accent) { onAction() })
    }
    sheet.body.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

fun AppSheet.settingRow(title: String, summary: String? = null, onClick: (() -> Unit)? = null) {
    val ctx = body.context
    body.addView(
        ctx.appSettingRow(title, summary, onClick = onClick),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    )
}

fun Activity.appSettingNote(text: String): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    setTextColor(palette().muted)
    setLineSpacing(0f, 1.25f)
    setPadding(dp(16), dp(18), dp(16), dp(8))
}

fun Activity.appChoiceSheet(
    title: String,
    items: List<Pair<String, String?>>,
    current: Int = -1,
    onPick: (Int) -> Unit
): AppSheet {
    val pal = palette()
    val sheet = showAppSheet(surface = pal.dialog)
    appSheetHeader(sheet, title)
    val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    items.forEachIndexed { index, (label, sub) ->
        val row = appSettingRow(label, sub, onClick = {
            sheet.dismiss()
            onPick(index)
        })
        if (index == current) {
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_check)
                setColorFilter(pal.accent)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "已选择"
            }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(8) })
        }
        rows.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    if (items.size > 7) {
        val maxHeight = (resources.displayMetrics.heightPixels * 0.66f).toInt().coerceAtLeast(dp(200))
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            addView(rows, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        sheet.body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight))
    } else {
        sheet.body.addView(rows, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    return sheet
}
