package com.vela.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

fun Context.dp(n: Int): Int = (n * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(n: Float): Int = (n * resources.displayMetrics.density + 0.5f).toInt()

fun Context.toast(message: String) {
        
    // same custom overlay for Activities; fall back to the platform toast elsewhere.
    if (this is Activity && !isFinishing && !isDestroyed) AppToast.show(this, message)
    else Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

fun Context.ripple(borderless: Boolean = false): Drawable? {
    val tv = TypedValue()
    val attr = if (borderless) android.R.attr.selectableItemBackgroundBorderless else android.R.attr.selectableItemBackground
    return if (theme.resolveAttribute(attr, tv, true)) getDrawable(tv.resourceId) else null
}

fun Context.roundBg(color: Int, radius: Int, strokeColor: Int? = null, strokeWidth: Int = 0): GradientDrawable {
    val g = GradientDrawable()
    g.shape = GradientDrawable.RECTANGLE
    g.cornerRadius = radius.toFloat()
    g.setColor(color)
    if (strokeColor != null && strokeWidth > 0) g.setStroke(strokeWidth, strokeColor)
    return g
}

fun Context.topRoundBg(color: Int, radius: Int): GradientDrawable {
    val g = GradientDrawable()
    g.shape = GradientDrawable.RECTANGLE
    g.setColor(color)
    val r = radius.toFloat()
    g.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    return g
}

fun Activity.ime(): InputMethodManager = getSystemService(InputMethodManager::class.java)

fun View.hideKeyboard() = (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?)?.hideSoftInputFromWindow(windowToken, 0)

fun Activity.hideKeyboard() = (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?)?.hideSoftInputFromWindow(window.decorView.windowToken, 0)

/** Shared bottom-sheet dialog style. */
class Sheet(val dialog: android.app.Dialog, val body: LinearLayout, val pal: Palette) {
    fun dismiss() { try { dialog.dismiss() } catch (_: Exception) { } }
    fun addDivider() { body.addView(dividerView(dialog.context, pal)) }
}

fun Activity.showSheet(title: String? = null, action: String? = null, cancelable: Boolean = true, onAction: (() -> Unit)? = null): Sheet {
    val pal = palette()
        
    val appSheet = showAppSheet(surface = pal.sheet, cancelable = cancelable)
    val dialog = appSheet.dialog
    val body = appSheet.body
    body.setPadding(dp(0), dp(0), dp(0), dp(10))
    if (title != null) {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(8), dp(10))
        }
        header.addView(TextView(this).apply {
            text = title; textSize = 16f; setTextColor(pal.text)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (action != null && onAction != null) {
            header.addView(textButton(action, pal.accent) { dialog.dismiss(); onAction() })
        }
        body.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    // The body is already attached to the sheet's root (showAppSheet); returning it directly
    // keeps pickSheet/tool panels working. (An earlier leftover ScrollView.addView(body) threw
    // "The specified child already has a parent" the first time any such sheet was opened.)
    return Sheet(dialog, body, pal)
}

fun dividerView(context: Context, pal: Palette): View = View(context).apply {
    setBackgroundColor(pal.divider)
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
        leftMargin = context.dp(16); rightMargin = context.dp(16); topMargin = context.dp(2); bottomMargin = context.dp(2)
    }
}

fun Context.textButton(text: String, color: Int, onClick: () -> Unit): TextView = TextView(this).apply {
    this.text = text
    textSize = 14f
    setTextColor(color)
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    setPadding(dp(12), dp(8), dp(12), dp(8))
    isClickable = true
    isFocusable = true
    foreground = ripple(true)
    setOnClickListener { onClick() }
}

fun Context.iconCircle(res: Int, size: Int, tint: Int, bg: Int? = null, iconSize: Int = 22): FrameLayout {
    val box = FrameLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        background = roundBg(bg ?: Color.TRANSPARENT, dp(size / 2f))
    }
    box.addView(ImageView(this).apply {
        setImageResource(res)
        setColorFilter(tint)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }, FrameLayout.LayoutParams(dp(iconSize), dp(iconSize), Gravity.CENTER))
    return box
}

private val badgeColors = intArrayOf(
    0xFF4285F4.toInt(), 0xFF34A853.toInt(), 0xFFEA4335.toInt(), 0xFFFBBC05.toInt(),
    0xFF8E44AD.toInt(), 0xFF16A085.toInt(), 0xFFE67E22.toInt(), 0xFF2C3E50.toInt(),
    0xFF00A5F6.toInt(), 0xFFD81B60.toInt()
)

fun badgeColor(text: String): Int {
    var h = 0
    for (c in text) h = h * 31 + c.code
    return badgeColors[abs(h) % badgeColors.size]
}

fun Context.badgeCircle(text: String, size: Int, textSize: Float = 15f): FrameLayout {
    val box = FrameLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        background = roundBg(badgeColor(text), dp(size / 2f))
    }
    box.addView(TextView(this).apply {
        this.text = text.ifBlank { "·" }.substring(0, 1).uppercase()
        setTextColor(Color.WHITE)
        this.textSize = textSize
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
    }, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
    return box
}

class RowOpts(
    var selected: Boolean = false,
    var onClick: (() -> Unit)? = null,
    var paddingV: Int = 10
)

fun Context.rowView(
    leading: View?, title: String, subtitle: String? = null, trailing: View? = null,
    opts: RowOpts = RowOpts()
): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(opts.paddingV), dp(10), dp(opts.paddingV))
        isClickable = true
        isFocusable = true
        foreground = ripple(false)
        background = if (opts.selected) roundBg(pal.accentSoft, dp(12f)) else null
        contentDescription = title
    }
    if (leading != null) {
        row.addView(leading, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) })
    }
    val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    textCol.addView(TextView(this).apply {
        text = title
        textSize = 15f
        setTextColor(pal.text)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    if (!subtitle.isNullOrEmpty()) {
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(pal.muted)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(0, dp(3), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    if (trailing != null) {
        row.addView(trailing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(8)
        })
    }
    opts.onClick?.let { c -> row.setOnClickListener { c() } }
    return row
}

fun Context.chevron(pal: Palette = palette(), size: Int = 20): ImageView = ImageView(this).apply {
    setImageResource(R.drawable.ic_chevron)
    setColorFilter(pal.muted)
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
}

fun Context.makeSwitch(checked: Boolean, pal: Palette, onChange: (Boolean) -> Unit): Switch {
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    val thumb = ColorStateList(states, intArrayOf(pal.accent, 0xFFB0B0B5.toInt()))
    val track = ColorStateList(states, intArrayOf(withAlpha(pal.accent, 0.45f), 0xFFD5D5DA.toInt()))
    return Switch(this).apply {
        isChecked = checked
        thumbTintList = thumb
        trackTintList = track
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }
}

fun withAlpha(color: Int, alpha: Float): Int {
    val a = (Color.alpha(color) * alpha).toInt().coerceIn(0, 255)
    return (a shl 24) or (color and 0x00FFFFFF)
}

/** Menu grid tile: circular icon + label. */
fun Activity.tile(icon: Int, label: String, active: Boolean = false, tint: Int? = null, onClick: () -> Unit): LinearLayout {
    val pal = palette()
    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(2), dp(7), dp(2), dp(7))
        isClickable = true; isFocusable = true
        foreground = ripple(true)
        contentDescription = label
    }
    val color = tint ?: if (active) pal.accent else pal.text
    container.addView(iconCircle(icon, 46, color, if (active) pal.accentSoft else pal.chip, 24))
    container.addView(TextView(this).apply {
        text = label
        textSize = 11f
        setTextColor(if (active) pal.accent else pal.muted)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(4)
    })
    container.setOnClickListener { onClick() }
    return container
}

fun Context.sectionLabel(text: String): TextView = TextView(this).apply {
    this.text = text
    textSize = 12f
    setTextColor(palette().muted)
    setPadding(dp(13), dp(10), dp(13), dp(4))
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

fun Context.rowDivider(): View = dividerView(this, palette())

class InputResult(val text: String)

fun Activity.inputDialog(
    title: String, initial: String = "", hint: String = "", multiline: Boolean = false,
    positive: String = "确定", onOk: (String) -> Unit
) {
    appInputDialog(title, initial, hint, positive, multiline = multiline, onOk = onOk)
}

fun Activity.confirm(title: String, message: String, positive: String = "确定", negative: String = "取消", onOk: () -> Unit) {
    appAlert(title = title, message = message, positive = positive, negative = negative, onPositive = onOk)
}

fun Activity.pickSheet(title: String, items: List<Pair<String, String?>>, current: Int = -1, onPick: (Int) -> Unit) {
    val s = showSheet(title)
    items.forEachIndexed { i, (label, sub) ->
        val row = rowView(null, label, sub, if (i == current) ImageView(this).apply {
            setImageResource(R.drawable.ic_check); setColorFilter(s.pal.accent)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        } else null, RowOpts(selected = false, paddingV = 14, onClick = { s.dismiss(); onPick(i) }))
        s.body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}

fun Activity.showPlainSheet(
    cancelable: Boolean = true,
    radiusDp: Int = 50,
    surface: Int = palette().dialog,
    top: Boolean = false,
    widthPx: Int? = null
): Sheet {
    val appSheet = showAppSheet(surface = surface, cancelable = cancelable, top = top, widthPx = widthPx)
    return Sheet(appSheet.dialog, appSheet.body, appSheet.pal)
}

fun Context.tintedDrawable(res: Int, tint: Int, size: Int): Drawable? {
    val d = getDrawable(res)?.mutate() ?: return null
    d.setTint(tint)
    d.setBounds(0, 0, dp(size), dp(size))
    return d
}
