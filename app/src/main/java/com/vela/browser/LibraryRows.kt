package com.vela.browser

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vela.browser.data.Bookmark
import com.vela.browser.data.HistoryEntry
import com.vela.browser.data.UrlTools
import kotlin.math.abs

class SwipePagerHost(context: Context, private val onSwipe: ((Int) -> Unit)? = null) : FrameLayout(context) {
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var swiping = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val threshold = (48 * resources.displayMetrics.density + 0.5f).toInt()

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (onSwipe == null) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; tracking = true; swiping = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking && !swiping) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (abs(dx) > slop && abs(dx) > abs(dy) * 1.4f) {
                        swiping = true
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false; swiping = false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (onSwipe == null) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; tracking = true; swiping = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking && !swiping) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (abs(dx) > slop && abs(dx) > abs(dy) * 1.4f) swiping = true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (swiping) {
                    val dx = ev.x - downX
                    if (abs(dx) >= threshold) onSwipe(if (dx < 0f) 1 else -1)
                }
                tracking = false; swiping = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                tracking = false; swiping = false
            }
        }
        return true
    }
}

class LibraryTabBar internal constructor(
    val root: LinearLayout,
    private val tabs: List<TextView>,
    private val pal: Palette
) {
    fun select(index: Int) {
        tabs.forEachIndexed { i, tv -> applyLibraryTabStyle(tv, i == index, pal) }
    }
}

private fun applyLibraryTabStyle(tv: TextView, selected: Boolean, pal: Palette) {
    tv.setTextColor(
        when {
            selected -> pal.text
            pal.dark -> pal.muted
            else -> 0x61000000
        }
    )
    tv.typeface = Typeface.create("sans-serif", if (selected) Typeface.BOLD else Typeface.NORMAL)
}

fun Activity.buildLibraryTabBar(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onBack: () -> Unit
): LibraryTabBar {
    val pal = palette()
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(pal.bar)
        clipChildren = false
    }
        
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
        scaleType = ImageView.ScaleType.FIT_CENTER
    }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    bar.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
        marginStart = dp(1); marginEnd = dp(1); topMargin = dp(1); bottomMargin = dp(1)
    })

    val tabsRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val tabs = labels.mapIndexed { index, label ->
        TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isAllCaps = false
            isSingleLine = true
            maxLines = 1
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            setOnClickListener { onSelect(index) }
        }
    }
    tabs.forEach { tv ->
        tabsRow.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    val scroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isFillViewport = false
        addView(tabsRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    bar.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

    val wrap = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(pal.bar)
    }
    wrap.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(AppDims.TOOLBAR_HEIGHT_DP)))
    wrap.addView(View(this).apply { setBackgroundColor(pal.divider) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(AppDims.TOOLBAR_DIVIDER_DP)))
    val result = LibraryTabBar(wrap, tabs, pal)
    result.select(selected)
    return result
}

fun Context.appEmptyView(): TextView = TextView(this).apply {
    text = "¯\\_(ツ)_/¯"
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
    setTextColor(palette().muted)
    gravity = Gravity.CENTER
    contentDescription = "空"
    includeFontPadding = false
}

/** Bottom-bar text action: 16sp default font, 48dp tall, 16dp horizontal inset. */
fun Activity.libraryBarButton(label: String, color: Int, enabled: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    setTextColor(color)
    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    gravity = Gravity.CENTER
    includeFontPadding = false
    isSingleLine = true
    minHeight = dp(48)
    setPadding(dp(16), 0, dp(16), 0)
    isEnabled = enabled
    isClickable = enabled
    isFocusable = enabled
    foreground = if (enabled) ripple(true) else null
    if (enabled) setOnClickListener { onClick() }
}

fun Palette.libraryDisabledColor(): Int = if (dark) 0x61AAAAAA.toInt() else 0x61000000

private fun Context.fadingRowText(text: String, sizeSp: Float, color: Int): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    isSingleLine = true
    maxLines = 1
    includeFontPadding = false
    setFadingEdgeLength(dp(24))
    isHorizontalFadingEdgeEnabled = true
}

private fun Context.rowMoreButton(iconRes: Int, description: String, onClick: () -> Unit): ImageView = ImageView(this).apply {
    setImageResource(iconRes)
    setColorFilter(palette().icon)
    setPadding(dp(15), dp(15), dp(15), dp(15))
    scaleType = ImageView.ScaleType.FIT_CENTER
    foreground = ripple(true)
    contentDescription = description
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
}

/**
 * Circle selection mark used by both bookmark and history rows while "编辑" is active.
 * Unchecked = 18dp ring, checked = 18dp accent disc with a white tick; flat, no ripple of its
 * own (the whole row toggles the selection).
 */
class SelectionCheckView(context: Context, private val checked: Boolean) : View(context) {
    private val pal = context.palette()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = Path()
    private val density = resources.displayMetrics.density

    init {
        contentDescription = if (checked) "已选择" else "未选择"
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val d = density
        val radius = 9f * d
        if (checked) {
            paint.style = Paint.Style.FILL
            paint.color = pal.accent
            canvas.drawCircle(cx, cy, radius, paint)
            tick.rewind()
            tick.moveTo(cx - 4.1f * d, cy + 0.4f * d)
            tick.lineTo(cx - 1.2f * d, cy + 3.2f * d)
            tick.lineTo(cx + 4.2f * d, cy - 3.0f * d)
            paint.style = Paint.Style.STROKE
            paint.color = pal.onAccent
            paint.strokeWidth = 1.8f * d
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            canvas.drawPath(tick, paint)
        } else {
            val stroke = 1.5f * d
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = if (pal.dark) pal.muted else 0x61000000
            canvas.drawCircle(cx, cy, radius - stroke / 2f, paint)
        }
    }
}

fun Context.bookmarkRow(
    bookmark: Bookmark,
    editing: Boolean = false,
    selected: Boolean = false,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit
): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), 0, 0, 0)
        minimumHeight = dp(54)
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        setOnClickListener { onOpen() }
        setOnLongClickListener { onLongPress(); true }
    }
    row.addView(ImageView(this).apply {
                
        setImageResource(R.drawable.ic_ui_menu_bookmark)
        setColorFilter(pal.icon)
        SiteIcons.bind(this, bookmark.url)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(16) })

    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.addView(fadingRowText(bookmark.title.ifBlank { UrlTools.displayName("", bookmark.url) }, 14f, pal.text),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    column.addView(fadingRowText(bookmark.url, 12f, pal.muted),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    if (editing) {
        row.addView(SelectionCheckView(this, selected), LinearLayout.LayoutParams(dp(48), dp(48)))
    } else {
                
        row.addView(rowMoreButton(R.drawable.ic_ui_bookmark_handle, "书签操作") { onMore() }, LinearLayout.LayoutParams(dp(48), dp(48)))
    }
    return row
}

/**
 * Flat folder row for the bookmarks tab (replaces the old chip strip): 22dp folder icon,
 * folder name, "N 个书签" secondary line and a 48dp menu icon (rename / delete).
 */
fun Context.folderRow(
    name: String,
    count: Int,
    onOpen: () -> Unit,
    onMore: () -> Unit
): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), 0, 0, 0)
        minimumHeight = dp(54)
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        setOnClickListener { onOpen() }
        setOnLongClickListener { onMore(); true }
    }
    row.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_folder)
        setColorFilter(pal.icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(16) })
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.addView(fadingRowText(name, 14f, pal.text), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    column.addView(fadingRowText("$count 个书签", 12f, pal.muted),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(rowMoreButton(R.drawable.ic_more, "文件夹操作") { onMore() }, LinearLayout.LayoutParams(dp(48), dp(48)))
    return row
}

/** Top row shown inside a folder: chevron + "返回上级" + "文件夹：<name>". */
fun Context.upFolderRow(folderName: String, onOpen: () -> Unit): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), 0, dp(16), 0)
        minimumHeight = dp(54)
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        setOnClickListener { onOpen() }
    }
    row.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_ui_back)
        setColorFilter(pal.icon)
        setPadding(dp(2), dp(2), dp(2), dp(2))
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(16) })
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.addView(fadingRowText("返回上级", 14f, pal.text), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    column.addView(fadingRowText("文件夹：$folderName", 12f, pal.muted),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return row
}

fun Context.historyRow(
    entry: HistoryEntry,
    editing: Boolean = false,
    selected: Boolean = false,
    onOpen: () -> Unit,
    onLongPress: () -> Unit
): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(10), if (editing) 0 else dp(16), dp(10))
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        setOnClickListener { onOpen() }
        setOnLongClickListener { onLongPress(); true }
    }
    row.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_globe)
        setColorFilter(pal.icon)
        SiteIcons.bind(this, entry.url)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(16) })
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.addView(fadingRowText(entry.title.ifBlank { UrlTools.displayName("", entry.url) }, 14f, pal.text),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    column.addView(fadingRowText(UrlTools.prettyUrl(entry.url), 12f, pal.muted),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    if (editing) {
        row.addView(SelectionCheckView(this, selected), LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
    }
    return row
}

/**
 * Flat download row for the separate Downloads page: 24dp download icon, 14sp file name
 * (middle-ellipsized), 12sp size/time line, right-aligned 12sp status/progress text and a
 * 48dp action icon.  Transparent + ripple, height >= 56dp.  In edit mode the action icon is
 * replaced by [SelectionCheckView] and the row toggles selection.
 */
fun Context.downloadRow(
    fileName: String,
    detail: String,
    statusText: String,
    statusColor: Int,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit,
    editing: Boolean = false,
    selected: Boolean = false
): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(8), if (editing) 0 else dp(4), dp(8))
        minimumHeight = dp(56)
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        setOnClickListener { onOpen() }
        setOnLongClickListener { onLongPress(); true }
    }
    row.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_download)
        setColorFilter(pal.icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) })
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.addView(TextView(this).apply {
        text = fileName
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(pal.text)
        isSingleLine = true
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        includeFontPadding = false
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    column.addView(TextView(this).apply {
        text = detail
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(pal.muted)
        isSingleLine = true
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        includeFontPadding = false
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(TextView(this).apply {
        text = statusText
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(statusColor)
        isSingleLine = true
        maxLines = 1
        gravity = Gravity.CENTER_VERTICAL
        includeFontPadding = false
        setPadding(dp(8), 0, 0, 0)
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    if (editing) {
        row.addView(SelectionCheckView(this, selected), LinearLayout.LayoutParams(dp(48), dp(48)))
    } else {
        row.addView(rowMoreButton(R.drawable.ic_more, "下载操作") { onMore() }, LinearLayout.LayoutParams(dp(48), dp(48)))
    }
    return row
}

fun Activity.addLibraryAction(
    sheet: Sheet,
    iconRes: Int,
    label: String,
    detail: String? = null,
    tint: Int? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val pal = sheet.pal
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        foreground = ripple(false)
        alpha = if (enabled) 1f else 0.5f
        isClickable = enabled
        isFocusable = enabled
        if (enabled) setOnClickListener { sheet.dismiss(); onClick() }
    }
    row.addView(ImageView(this).apply {
        setImageResource(iconRes)
        setColorFilter(tint ?: pal.icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(16) })
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.addView(TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(pal.text)
        isSingleLine = true
        maxLines = 1
        includeFontPadding = false
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    if (!detail.isNullOrEmpty()) {
        column.addView(TextView(this).apply {
            text = detail
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(pal.muted)
            isSingleLine = true
            maxLines = 1
            includeFontPadding = false
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    }
    row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    sheet.body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

@Suppress("DEPRECATION")
fun Activity.showBookmarkFormSheet(
    title: String,
    positive: String,
    initialTitle: String = "",
    initialUrl: String = "",
    onSave: (title: String, url: String) -> Unit
) {
    val pal = palette()
    val sheet = showAppSheet(surface = pal.dialog)
    val body = sheet.body
    body.addView(TextView(this).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(pal.text)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(16), dp(18), dp(16), dp(6))
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    fun field(hintText: String, initial: String, uri: Boolean, ime: Int): EditText = EditText(this).apply {
        hint = hintText
        setHintTextColor(pal.muted)
        setTextColor(pal.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = roundBg(if (pal.dark) 0xFF252528.toInt() else 0xFFF2F2F2.toInt(), dp(4f))
        setPadding(dp(16), dp(10), dp(16), dp(10))
        isSingleLine = true
        inputType = if (uri) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        else InputType.TYPE_CLASS_TEXT
        imeOptions = ime
        setText(initial)
        setSelection(text.length)
    }
    val titleEdit = field("标题（可选）", initialTitle, false, EditorInfo.IME_ACTION_NEXT)
    val urlEdit = field("网址", initialUrl, true, EditorInfo.IME_ACTION_DONE)
    // Keep the sheet above the IME; a new bookmark focuses the required URL field directly and
    // the keyboard's Done action submits the same validation as the 保存 button.
    val win = sheet.dialog.window
    if (win != null) {
        win.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            if (initialUrl.isEmpty() && initialTitle.isEmpty())
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else 0)
    }
    fun submit() {
        val raw = urlEdit.text.toString().trim()
        var url = raw
        if (url.isNotEmpty() && !url.contains("://")) url = "https://$url"
        when {
            url.isEmpty() -> toast("请输入网址")
            !UrlTools.isHttp(url) -> toast("网址无效")
            else -> {
                val t = titleEdit.text.toString().trim()
                sheet.dismiss()
                onSave(t, url)
            }
        }
    }
    urlEdit.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
            submit()
            true
        } else false
    }
    body.addView(titleEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(6); bottomMargin = dp(6)
    })
    body.addView(urlEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(2); bottomMargin = dp(2)
    })
    if (initialUrl.isEmpty() && initialTitle.isEmpty()) {
        urlEdit.requestFocus()
        urlEdit.post {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(urlEdit, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    val buttons = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(10))
    }
    fun button(label: String, action: () -> Unit) {
        buttons.addView(TextView(this).apply {
            text = label.uppercase()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.accent)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            isAllCaps = true
            isSingleLine = true
            minHeight = dp(48)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    button("取消") { sheet.dismiss() }
    button(positive) { submit() }
    body.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

fun Context.libraryFilterRow(query: String, onClear: () -> Unit): LinearLayout {
    val pal = palette()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), 0, dp(4), 0)
        minimumHeight = dp(40)
        setBackgroundColor(pal.bg)
    }
    row.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_search)
        setColorFilter(pal.muted)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
    row.addView(fadingRowText("搜索：$query", 13f, pal.muted), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_close)
        setColorFilter(pal.icon)
        setPadding(dp(11), dp(11), dp(11), dp(11))
        scaleType = ImageView.ScaleType.FIT_CENTER
        foreground = ripple(true)
        contentDescription = "清除搜索"
        isClickable = true
        isFocusable = true
        setOnClickListener { onClear() }
    }, LinearLayout.LayoutParams(dp(40), dp(40)))
    return row
}
