package com.vela.browser

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView

object AppDims {
        
    // at 144..145 (1dp), total 101px below the 24dp status bar. Use 53dp + 1dp = 54dp.
    const val TOOLBAR_HEIGHT_DP = 53
    const val TOOLBAR_DIVIDER_DP = 1
    const val ICON_BUTTON_DP = 48          
    const val ICON_PADDING_DP = 13         
    const val SHEET_RADIUS_DP = 24         
    const val DIALOG_MAX_WIDTH_DP = 384    
    const val DIALOG_EDGE_DP = 72          
    const val DIMMED_LIGHT = 0.20f         
    const val DIMMED_DARK = 0.32f
    const val SETTING_ROW_PAD_H = 16       
    const val SETTING_ROW_PAD_V = 20       
    const val SETTING_TITLE_SP = 14f       
    const val SETTING_SUMMARY_SP = 12f     
    const val MENU_TILE_ICON_DP = 26       
    const val MENU_TILE_TEXT_SP = 11f      
    const val MENU_TILE_PAD_H = 5          // ns: .M(5dp)
    const val MENU_TILE_PAD_V = 15         // ns: .S(15dp)
    const val MENU_DOT_RADIUS_DP = 2       
    const val MENU_DOT_GAP_DP = 4          
    const val TAB_ROW_HEIGHT_DP = 48       
    const val TAB_HANDLE_HEIGHT_DP = 48    
    const val TAB_TITLE_SP = 14f           
    const val SUGGESTION_ROW_DP = 56       
    const val URL_PANEL_RADIUS_DP = 16     
}

fun appMenuSurface(pal: Palette): Int = if (pal.dark) 0xFF1C1B1D.toInt() else 0xFFF5F5F5.toInt()

class AppPanelDrawable(
    color: Int,
    private val radiusPx: Float,
    private val bottomRadiusPx: Float = radiusPx,
    private val strokeColor: Int? = null,
    private val strokeWidthPx: Float = 0f
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var alphaValue = 255

    init {
        paint.color = color
        if (strokeColor != null && strokeWidthPx > 0f) {
            paint.style = Paint.Style.STROKE
            paint.color = strokeColor
            paint.strokeWidth = strokeWidthPx
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(path, paint)
    }

    override fun getOutline(outline: android.graphics.Outline) {
        val b = bounds
        if (b.isEmpty) { outline.setEmpty(); return }
                
        // for shadows/invalidation.  The path itself is what is drawn.
        outline.setRoundRect(b, minOf(maxOf(radiusPx, bottomRadiusPx), minOf(b.width(), b.height()) / 3f))
        outline.alpha = if (paint.style == Paint.Style.STROKE) 0f else alphaValue / 255f
    }

    override fun onBoundsChange(bounds: Rect) {
        path.rewind()
        if (bounds.isEmpty) return
        val sw = if (paint.style == Paint.Style.STROKE) strokeWidthPx else 0f
        val inset = sw / 2f
        val w = bounds.width() - 2 * inset
        val h = bounds.height() - 2 * inset
        if (w <= 0 || h <= 0) return
        val cap = minOf(w, h) / 3f
        val rt = minOf(maxOf(0f, radiusPx - inset), cap)
        val rb = minOf(maxOf(0f, bottomRadiusPx - inset), cap)
        path.addRoundRect(
            bounds.left + inset, bounds.top + inset,
            bounds.left + inset + w, bounds.top + inset + h,
            floatArrayOf(rt, rt, rt, rt, rb, rb, rb, rb), Path.Direction.CW
        )
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = alphaValue

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Handle returned by [showAppSheet]. */
class AppSheet(val dialog: Dialog, val root: LinearLayout, val body: LinearLayout, val pal: Palette) {
    fun dismiss() {
        try { dialog.dismiss() } catch (_: Exception) { }
    }
}

fun Activity.showAppSheet(
    surface: Int = palette().dialog,
    cancelable: Boolean = true,
    dimAmount: Float = if (palette().dark) AppDims.DIMMED_DARK else AppDims.DIMMED_LIGHT,

    top: Boolean = false,
     
    widthPx: Int? = null
): AppSheet {
    val pal = palette()
    val dialog = Dialog(this)
    dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = AppPanelDrawable(surface, dp(AppDims.SHEET_RADIUS_DP).toFloat())
        clipToOutline = false
        setPadding(0, 0, 0, 0)
    }
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    dialog.setContentView(root)
    dialog.setCanceledOnTouchOutside(cancelable)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setDimAmount(dimAmount)
        setLayout(widthPx ?: ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                
        setGravity((if (top) Gravity.TOP else Gravity.BOTTOM) or Gravity.END)
        attributes = attributes.apply {
            windowAnimations = if (top) R.style.AppTopSheetAnimation else R.style.AppSheetAnimation
        }
    }
    dialog.show()
    dialog.window?.setLayout(widthPx ?: ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    return AppSheet(dialog, root, body, pal)
}

class AppDialogBox(val dialog: Dialog, val content: LinearLayout, val pal: Palette) {
    fun dismiss() { try { dialog.dismiss() } catch (_: Exception) { } }
}

internal fun Activity.buildAppDialog(): Triple<Dialog, LinearLayout, Palette> {
    val pal = palette()
    val dialog = Dialog(this)
    dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = AppPanelDrawable(appMenuSurface(pal), dp(AppDims.SHEET_RADIUS_DP).toFloat())
        setPadding(0, 0, 0, 0)
    }
    val top = Space(this)
    root.addView(top, LinearLayout.LayoutParams(0, dp(12)))
    dialog.setContentView(root)
    dialog.setCanceledOnTouchOutside(true)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setDimAmount(if (pal.dark) AppDims.DIMMED_DARK else AppDims.DIMMED_LIGHT)
        attributes = attributes.apply { windowAnimations = R.style.AppDialogAnimation }
    }
    dialog.show()
    val width = minOf(dp(AppDims.DIALOG_MAX_WIDTH_DP), resources.displayMetrics.widthPixels - dp(AppDims.DIALOG_EDGE_DP))
    dialog.window?.setLayout(width.coerceAtLeast(dp(200)), ViewGroup.LayoutParams.WRAP_CONTENT)
    dialog.window?.setGravity(Gravity.CENTER)
    return Triple(dialog, root, pal)
}

fun Activity.appAlert(
    title: String? = null,
    message: CharSequence? = null,
    positive: String? = null,
    negative: String? = null,
    cancelable: Boolean = true,
    onPositive: (() -> Unit)? = null,
    onNegative: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    neutral: String? = null,
    extraView: View? = null,
    onNeutral: (() -> Unit)? = null
): AppDialogBox {
    val (dialog, root, pal) = buildAppDialog()
    dialog.setCancelable(cancelable)
    dialog.setCanceledOnTouchOutside(cancelable)
    if (onDismiss != null) {
        dialog.setOnCancelListener { onDismiss() }
    }
    if (!title.isNullOrEmpty()) {
        root.addView(TextView(this).apply {
            text = title
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(pal.text)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            setLineSpacing(0f, 1.0f)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    if (message != null) {
        val messageView = TextView(this).apply {
            text = message
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.text)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setTextIsSelectable(true)
            setLineSpacing(0f, 1.1f)
            minHeight = dp(76)
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(messageView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    if (extraView != null) root.addView(extraView)
    val bottomSpace = Space(this)
    root.addView(bottomSpace, LinearLayout.LayoutParams(0, dp(12)))
    val buttons = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(0, 0, dp(8), 0)
    }
    fun addButton(label: String?, action: (() -> Unit)?) {
        if (label.isNullOrEmpty()) return
        buttons.addView(TextView(this).apply {
            text = label.uppercase()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.accent)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            isAllCaps = true
            isSingleLine = true
            minHeight = dp(56)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            setOnClickListener {
                dialog.dismiss()
                action?.invoke()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
        
    addButton(neutral) { onNeutral?.invoke() }
    if (!neutral.isNullOrEmpty()) {
        buttons.addView(Space(this), LinearLayout.LayoutParams(0, dp(1), 1f))
    }
    addButton(negative) { onNegative?.invoke() }
    addButton(positive) { onPositive?.invoke() }
    root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return AppDialogBox(dialog, root, pal)
}

fun Activity.appInputDialog(
    title: String,
    initial: String = "",
    hint: String = "",
    positive: String = "确定",
    negative: String = "取消",
    multiline: Boolean = false,
    password: Boolean = false,
    extraView: View? = null,
    onOk: (String) -> Unit
): AppDialogBox {
    val (dialog, root, pal) = buildAppDialog()
    dialog.setCancelable(true)
    root.addView(TextView(this).apply {
        text = title
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(pal.text)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 2
        setPadding(dp(16), dp(8), dp(16), dp(8))
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    val edit = EditText(this).apply {
        setText(initial)
        setHint(hint)
        setTextColor(pal.text)
        setHintTextColor(pal.muted)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = roundBg(if (pal.dark) 0xFF252528.toInt() else 0xFFF2F2F2.toInt(), dp(4f))
        if (multiline) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
        } else {
            inputType = InputType.TYPE_CLASS_TEXT or (if (password) InputType.TYPE_TEXT_VARIATION_PASSWORD else 0)
            if (password) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                isSaveEnabled = false
            }
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
    }
    root.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(4); bottomMargin = dp(4)
    })
    if (extraView != null) root.addView(extraView)
    val bottomSpace = Space(this)
    root.addView(bottomSpace, LinearLayout.LayoutParams(0, dp(12)))
    val buttons = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(0, 0, dp(8), 0)
    }
    fun button(label: String, action: () -> Unit) {
        buttons.addView(TextView(this).apply {
            text = label.uppercase()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.accent)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            isAllCaps = true
            isSingleLine = true
            minHeight = dp(56)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    button(negative) { dialog.dismiss() }
    button(positive) {
        val text = edit.text.toString().trim()
        dialog.dismiss()
        onOk(text)
    }
    root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return AppDialogBox(dialog, root, pal)
}

fun Activity.buildAppToolbar(title: String, onBack: (() -> Unit)? = { finish() }): LinearLayout {
    val pal = palette()
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(pal.bar)
        clipChildren = false
    }
    if (onBack != null) {
        val back = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            contentDescription = "返回"
            setOnClickListener { onBack() }
        }
        back.addView(ImageView(this).apply {
                        
            setImageResource(R.drawable.ic_ui_toolbar_back)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        bar.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            marginStart = dp(1); marginEnd = dp(1); topMargin = dp(1); bottomMargin = dp(1)
        })
    }
    bar.addView(TextView(this).apply {
        text = title
        tag = "ui_toolbar_title"
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(pal.text)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        includeFontPadding = false
        setPadding(dp(4), 0, dp(4), 0)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 24f)
    })
    bar.addView(Space(this), LinearLayout.LayoutParams(0, dp(1), 1f))
    // Bottom rule: 1dp (2px at this density), matching settings.png rows 144..145.
    val wrap = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(pal.bar)
    }
    wrap.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(AppDims.TOOLBAR_HEIGHT_DP)))
    wrap.addView(View(this).apply { setBackgroundColor(pal.divider) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(AppDims.TOOLBAR_DIVIDER_DP)))
    return wrap
}

fun Context.appSettingRow(
    title: String,
    summary: String? = null,
    icon: Int? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null
): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(20), dp(16), dp(20))
        foreground = ripple(false)
        isClickable = onClick != null
        isFocusable = onClick != null
        alpha = if (enabled) 1f else 0.5f
        if (selected) setBackgroundColor(if (pal.dark) 0xFF252528.toInt() else 0xFFF2F2F2.toInt())
        if (onClick != null) setOnClickListener { onClick() }
    }
    if (icon != null) {
        row.addView(ImageView(this).apply {
            setImageResource(icon)
            setColorFilter(pal.text)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) })
    }
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.addView(TextView(this).apply {
        text = title
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, AppDims.SETTING_TITLE_SP)
        setTextColor(pal.text)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    if (!summary.isNullOrEmpty()) {
        column.addView(TextView(this).apply {
            text = summary
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, AppDims.SETTING_SUMMARY_SP)
            setTextColor(pal.muted)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(0, dp(2), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return row
}

fun Context.appIconButton(iconRes: Int, description: String, onClick: () -> Unit): FrameLayout {
    val pal = palette()
    return FrameLayout(this).apply {
        isClickable = true
        isFocusable = true
        foreground = ripple(true)
        contentDescription = description
        setOnClickListener { onClick() }
        addView(ImageView(this@appIconButton).apply {
            setImageResource(iconRes)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
}

object AppToast {
    private var current: View? = null
    private var hide = Runnable { }

    fun showDownload(activity: Activity, status: String, fileName: String, onView: () -> Unit) {
        show(activity, "$status：", 3500L, "查看", fileName, onView)
    }

    fun show(
        activity: Activity,
        message: String,
        durationMs: Long = 1600L,
        action: String? = null,
        fileName: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        dismissNow()
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val pal = activity.palette()
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = activity.roundBg(0xCC1E1E1E.toInt(), activity.dp(30f))
            setPadding(activity.dp(18), activity.dp(10), activity.dp(if (action == null) 18 else 8), activity.dp(10))
            elevation = activity.dp(6).toFloat()
            isClickable = action != null
            if (action == null) importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        fun label(value: String) = TextView(activity).apply {
            text = value
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(0xFFDEDEDE.toInt())
            includeFontPadding = false
        }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        if (fileName != null) {
            // Only the filename shrinks, leaving the status and action intact.
            bar.addView(label(message).apply { setSingleLine() }, wrap, wrap)
            bar.addView(label(fileName).apply {
                setSingleLine()
                maxWidth = activity.dp(320)
                ellipsize = TextUtils.TruncateAt.MIDDLE
            }, LinearLayout.LayoutParams(wrap, wrap, 1f))
        } else {
            bar.addView(label(message).apply {
                maxLines = 3
                maxWidth = activity.dp(320)
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(if (action == null) wrap else 0, wrap, if (action == null) 0f else 1f))
        }
        if (action != null) {
            bar.addView(TextView(activity).apply {
                text = action.uppercase()
                setSingleLine()
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.accent)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(activity.dp(16), activity.dp(8), activity.dp(12), activity.dp(8))
                isClickable = true
                isFocusable = true
                foreground = activity.ripple(true)
                setOnClickListener {
                    dismiss()
                    onAction?.invoke()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            bar.setOnClickListener {
                dismiss()
                onAction?.invoke()
            }
        }
        content.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = activity.dp(120)
            leftMargin = activity.dp(24)
            rightMargin = activity.dp(24)
        })
        current = bar
        val runnable = Runnable { if (current === bar) dismiss() }
        hide = runnable
        bar.postDelayed(runnable, durationMs)
                
        bar.alpha = 0f
        bar.translationY = 20f
        bar.animate().alpha(1f).translationY(0f).setDuration(180L)
            .setInterpolator(android.view.animation.PathInterpolator(0f, 0f, 0.2f, 1f))
            .start()
    }

    fun dismiss() {
        val v = current ?: return
        current = null
        try { v.removeCallbacks(hide) } catch (_: Exception) { }
                
        v.animate().cancel()
        v.animate().alpha(0f).translationY(20f).setDuration(180L)
            .setInterpolator(android.view.animation.PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction { (v.parent as? ViewGroup)?.removeView(v) }
            .start()
    }

    private fun dismissNow() {
        val v = current ?: return
        current = null
        try { v.removeCallbacks(hide) } catch (_: Exception) { }
        v.animate().cancel()
        (v.parent as? ViewGroup)?.removeView(v)
    }
}

private val appBackCallbacks = java.util.WeakHashMap<Activity, android.window.OnBackInvokedCallback>()

fun Activity.installAppBackHandler(onBack: () -> Unit) {
    if (Build.VERSION.SDK_INT >= 33) {
        val cb = android.window.OnBackInvokedCallback { onBack() }
        appBackCallbacks[this] = cb
        onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
    }
}

fun Activity.removeAppBackHandler() {
    if (Build.VERSION.SDK_INT >= 33) {
        appBackCallbacks.remove(this)?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
    }
}
