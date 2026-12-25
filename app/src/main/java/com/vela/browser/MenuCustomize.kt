package com.vela.browser

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView

class MenuLayout(
    val displayed: MutableList<Int> = ArrayList(),
    val hidden: MutableList<Int> = ArrayList()
)

object AppMenuRules {

    // ------------------------------------------------------------------------------------
        
    // ------------------------------------------------------------------------------------

    fun load(store: MenuConfigStore): MenuLayout {
        val layout = MenuLayout()
        val remaining: MutableSet<Int> = AppMenuCatalog.ALL_IDS.toMutableSet()
        for (id in store.displayedMenus()) {
            if (remaining.remove(id)) layout.displayed.add(id)
        }
        for (id in store.hiddenMenus()) {
            if (remaining.remove(id)) layout.hidden.add(id)
        }
        if (remaining.isNotEmpty()) {
            val rest = remaining.toIntArray()
            rest.sort()
            for (id in rest) layout.hidden.add(id)
        }
        ensureSettingsDisplayed(layout)
        return layout
    }

    fun ensureSettingsDisplayed(layout: MenuLayout) {
        val i = layout.hidden.indexOf(AppMenuCatalog.SETTINGS_ID)
        if (i >= 0) {
            layout.hidden.removeAt(i)
            layout.displayed.add(AppMenuCatalog.SETTINGS_ID)
            return
        }
        if (AppMenuCatalog.SETTINGS_ID in layout.displayed) return
        layout.displayed.add(AppMenuCatalog.SETTINGS_ID)
    }

    fun toggle(layout: MenuLayout, id: Int): Boolean {
        if (id == AppMenuCatalog.SETTINGS_ID) return false
        val di = layout.displayed.indexOf(id)
        if (di >= 0) {
            layout.displayed.removeAt(di)
            layout.hidden.add(0, id)
            return true
        }
        val hi = layout.hidden.indexOf(id)
        if (hi >= 0) {
            layout.hidden.removeAt(hi)
            layout.displayed.add(id)
            return true
        }
        return false
    }

    fun move(layout: MenuLayout, id: Int, targetFlat: Int): Boolean {
        val displayedSize = layout.displayed.size
        val hiddenSize = layout.hidden.size
        val t3 = displayedSize + 1
        val total = displayedSize + hiddenSize + 2
        if (targetFlat <= 0 || targetFlat >= total) return false
        if (id == AppMenuCatalog.SETTINGS_ID && targetFlat >= t3) return false
        val fromDisplayed = layout.displayed.remove(id)
        val fromHidden = if (!fromDisplayed) layout.hidden.remove(id) else false
        if (!fromDisplayed && !fromHidden) return false
        when {
            targetFlat == t3 -> {
                if (fromDisplayed) layout.displayed.add(id)
                else layout.hidden.add(0, id)
            }
            targetFlat < t3 -> {
                val idx = (targetFlat - 1).coerceIn(0, layout.displayed.size)
                layout.displayed.add(idx, id)
            }
            else -> {
                val idx = (targetFlat - t3 - 1).coerceIn(0, layout.hidden.size)
                layout.hidden.add(idx, id)
            }
        }
        return true
    }

    /** Non-mutating preview of [move]'s guard, used only to decide whether to paint a drop target. */
    fun canDrop(layout: MenuLayout, id: Int, targetFlat: Int): Boolean {
        val t3 = layout.displayed.size + 1
        val total = layout.displayed.size + layout.hidden.size + 2
        if (targetFlat <= 0 || targetFlat >= total) return false
        if (id == AppMenuCatalog.SETTINGS_ID && targetFlat >= t3) return false
        return true
    }

    // ------------------------------------------------------------------------------------
        
    // ------------------------------------------------------------------------------------

    val CONTEXT_BASELINE_HIDDEN: IntArray = intArrayOf(0, 6, 22, 29, 39)

    /** Editor/live hidden list: explicit pref when customised, otherwise the legacy baseline. */
    fun contextHidden(store: MenuConfigStore): MutableList<Int> {
        val values = if (store.contextMenusCustomized()) store.hiddenContextMenus()
        else CONTEXT_BASELINE_HIDDEN
        return values.toMutableList()
    }

    fun contextEditorItems(): List<AppContextMenuItem> =
        AppMenuCatalog.ctxItems.filter { it.id in AppMenuCatalog.SUPPORTED_CTX_IDS }

    fun visibleContextItems(store: MenuConfigStore, target: Int): List<AppContextMenuItem> {
        val hidden = contextHidden(store).toSet()
        return contextEditorItems().filter { (it.targets and target) != 0 && it.id !in hidden }
    }

    fun contextCounts(store: MenuConfigStore): Pair<Int, Int> {
        val hidden = contextHidden(store).toSet()
        val items = contextEditorItems()
        val hiddenCount = items.count { it.id in hidden }
        return (items.size - hiddenCount) to hiddenCount
    }
}

/**
 * Entry points used by [SettingsActivity] for the two real customiser pages.  Everything is
 * built with plain Android views (no AndroidX / RecyclerView).
 */
object MenuCustomize {

    fun addResetAction(activity: Activity, toolbar: LinearLayout, confirmMessage: String, onReset: () -> Unit) {
        val bar = toolbar.getChildAt(0) as? LinearLayout ?: return
        val pal = activity.palette()
        val reset = TextView(activity).apply {
            text = "重置"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.accent)
            isAllCaps = true
            gravity = Gravity.CENTER
            maxLines = 1
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(activity.dp(16), 0, activity.dp(16), 0)
            isClickable = true
            isFocusable = true
            foreground = activity.ripple(false)
            contentDescription = "重置"
            setOnClickListener {
                activity.appAlert(
                    title = "重置",
                    message = confirmMessage,
                    positive = "重置",
                    negative = "取消",
                    onPositive = { onReset() }
                )
            }
        }
        bar.addView(
            reset,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    fun renderMainEditor(activity: Activity, content: LinearLayout) {
        content.addView(
            MainMenuEditorBoard(activity, MenuConfigStore(activity)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    fun renderContextEditor(activity: Activity, content: LinearLayout) {
        val store = MenuConfigStore(activity)
        val pal = activity.palette()
        val hidden = AppMenuRules.contextHidden(store)
        for (item in AppMenuRules.contextEditorItems()) {
            val check = CheckBox(activity).apply {
                                
                isClickable = false
                isFocusable = false
                isChecked = item.id !in hidden
                buttonTintList = ColorStateList.valueOf(pal.accent)
            }
            val label = TextView(activity).apply {
                text = item.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.text)
                maxLines = 1
                setLines(1)
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                val d = activity.tintedDrawable(item.icon, pal.text, 20)
                setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null)
                compoundDrawablePadding = activity.dp(12)
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(activity.dp(16), activity.dp(20), activity.dp(16), activity.dp(20))
                foreground = activity.ripple(false)
                isClickable = true
                isFocusable = true
                contentDescription = item.title
                setOnClickListener {
                    val checked = !check.isChecked
                    check.isChecked = checked
                    if (checked) hidden.remove(item.id) else if (item.id !in hidden) hidden.add(item.id)
                    store.saveHiddenContextMenus(hidden.toIntArray())
                }
            }
            row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(
                check,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, activity.dp(20)).apply {
                    marginStart = activity.dp(12)
                }
            )
            content.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
    }
}

internal class MainMenuEditorBoard(
    context: Context,
    private val store: MenuConfigStore
) : ViewGroup(context) {

    private val pal = context.palette()
    private val layout = AppMenuRules.load(store)

    private lateinit var displayedHeader: TextView
    private lateinit var hiddenHeader: TextView
    private val displayedTiles = ArrayList<TextView>()
    private val hiddenTiles = ArrayList<TextView>()
    private val displayedRowTops = ArrayList<Int>()
    private val hiddenRowTops = ArrayList<Int>()
    private var measuredWidthValue = 0
    private var hiddenHeaderTop = 0

    // ---- touch / drag state ----
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downTile: TextView? = null
    private var downTileId = -1
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var dragging = false
    private var dragSourceView: TextView? = null
    private var dragId = -1
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var hoverFlat: Int? = null
    private var hoverView: View? = null
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val longPressRunnable = Runnable { beginDrag() }

    init {
        clipChildren = true
        rebuild()
    }

    // ------------------------------------------------------------------------------------
    // View construction
    // ------------------------------------------------------------------------------------

    private fun makeHeader(text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(pal.muted)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, AppDims.SETTING_TITLE_SP)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
                
        setPadding(0, context.dp(16), 0, context.dp(16))
        isFocusable = false
    }

    private fun makeTile(entry: AppMenuEntry): TextView = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(pal.text)
        setLines(2)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        // ns / qs: 15dp vertical, 5dp horizontal, 2dp drawable gap, 26dp icon bounds.
        setPadding(context.dp(5), context.dp(15), context.dp(5), context.dp(15))
        compoundDrawablePadding = context.dp(2)
        text = entry.title
        contentDescription = entry.title
        val d = context.tintedDrawable(entry.icon, pal.icon, AppDims.MENU_TILE_ICON_DP)
        setCompoundDrawables(null, d, null, null)
        foreground = context.ripple(false)
        isFocusable = false
    }

    private fun rebuild() {
        removeCallbacks(longPressRunnable)
        downTile = null
        downTileId = -1
        dragging = false
        dragSourceView = null
        dragId = -1
        hoverFlat = null
        hoverView = null
        removeAllViews()
        displayedTiles.clear()
        hiddenTiles.clear()

        displayedHeader = makeHeader("按住并拖动即可重新排列条目") 
        addView(displayedHeader)
        for (id in layout.displayed) {
            val entry = AppMenuCatalog.find(id) ?: continue
            val tile = makeTile(entry)
            displayedTiles.add(tile)
            addView(tile)
        }
        hiddenHeader = makeHeader("按住并拖动或点击来添加条目") 
        addView(hiddenHeader)
        for (id in layout.hidden) {
            val entry = AppMenuCatalog.find(id) ?: continue
            val tile = makeTile(entry)
            hiddenTiles.add(tile)
            addView(tile)
        }
        requestLayout()
        invalidate()
    }

    // ------------------------------------------------------------------------------------
    // Measure / layout: 5 equal columns, full-width headers
    // ------------------------------------------------------------------------------------

    private fun columnLeft(col: Int): Int = measuredWidthValue * col / 5
    private fun columnWidth(col: Int): Int = columnLeft(col + 1) - columnLeft(col)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        measuredWidthValue = width
        val exactWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val unspecHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        displayedHeader.measure(exactWidth, unspecHeight)
        hiddenHeader.measure(exactWidth, unspecHeight)

        displayedRowTops.clear()
        var top = displayedHeader.measuredHeight
        top = measureSection(displayedTiles, top, displayedRowTops)
        hiddenHeaderTop = top
        top += hiddenHeader.measuredHeight
        hiddenRowTops.clear()
        top = measureSection(hiddenTiles, top, hiddenRowTops)
        setMeasuredDimension(width, top)
    }

    private fun measureSection(tiles: MutableList<TextView>, startTop: Int, rowTops: MutableList<Int>): Int {
        var top = startTop
        var i = 0
        while (i < tiles.size) {
            val end = minOf(i + 5, tiles.size)
            var rowHeight = 0
            for (j in i until end) {
                val view = tiles[j]
                view.measure(
                    MeasureSpec.makeMeasureSpec(columnWidth(j % 5), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                )
                if (view.measuredHeight > rowHeight) rowHeight = view.measuredHeight
            }
            rowTops.add(top)
            top += rowHeight
            i = end
        }
        return top
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        displayedHeader.layout(0, 0, width, displayedHeader.measuredHeight)
        layoutSection(displayedTiles, displayedRowTops)
        hiddenHeader.layout(0, hiddenHeaderTop, width, hiddenHeaderTop + hiddenHeader.measuredHeight)
        layoutSection(hiddenTiles, hiddenRowTops)
    }

    private fun layoutSection(tiles: MutableList<TextView>, rowTops: MutableList<Int>) {
        for (i in tiles.indices) {
            val row = i / 5
            if (row >= rowTops.size) continue
            val col = i % 5
            val left = columnLeft(col)
            val v = tiles[i]
            v.layout(left, rowTops[row], left + columnWidth(col), rowTops[row] + v.measuredHeight)
        }
    }

    // ------------------------------------------------------------------------------------
        
    // ------------------------------------------------------------------------------------

    private fun columnAt(x: Float): Int {
        if (measuredWidthValue <= 0) return 0
        return ((x / measuredWidthValue) * 5).toInt().coerceIn(0, 4)
    }

    private fun targetAt(x: Float, y: Float): Pair<Int, View?> {
        if (measuredWidthValue <= 0) return -1 to null
        if (y < 0f) return -1 to null
        if (y < displayedHeader.measuredHeight) return 0 to displayedHeader
        for (r in displayedRowTops.indices) {
            val top = displayedRowTops[r]
            val bottom = if (r + 1 < displayedRowTops.size) displayedRowTops[r + 1] else hiddenHeaderTop
            if (y >= top && y < bottom) {
                val idx = r * 5 + columnAt(x)
                if (idx < displayedTiles.size) return (1 + idx) to displayedTiles[idx]
                return -1 to null
            }
        }
        val hb = hiddenHeaderTop + hiddenHeader.measuredHeight
        if (y >= hiddenHeaderTop && y < hb) return (1 + displayedTiles.size) to hiddenHeader
        for (r in hiddenRowTops.indices) {
            val top = hiddenRowTops[r]
            val bottom = if (r + 1 < hiddenRowTops.size) hiddenRowTops[r + 1] else measuredHeight
            if (y >= top && y < bottom) {
                val idx = r * 5 + columnAt(x)
                if (idx < hiddenTiles.size) return (1 + displayedTiles.size + 1 + idx) to hiddenTiles[idx]
                return -1 to null
            }
        }
        return -1 to null
    }

    private fun isTile(view: View?): Boolean =
        view != null && view !== displayedHeader && view !== hiddenHeader

    // ------------------------------------------------------------------------------------
    // Touch: tap toggles, long-press starts drag, move/up handled on this board
    // ------------------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(longPressRunnable)
                downX = event.x
                downY = event.y
                moved = false
                val (flat, view) = targetAt(downX, downY)
                if (isTile(view)) {
                    downTile = view as TextView
                    downTileId = flatToId(flat)
                    postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    return true
                }
                downTile = null
                downTileId = -1
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (downTile == null && !dragging) return false
                if (!dragging) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        // The finger is scrolling the page, not holding a tile.
                        moved = true
                        removeCallbacks(longPressRunnable)
                    }
                    return true
                }
                val source = dragSourceView
                if (source != null) {
                    source.translationX = event.x - dragOffsetX - source.left
                    source.translationY = event.y - dragOffsetY - source.top
                }
                updateHover(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                if (dragging) {
                    val id = dragId
                    val target = hoverFlat
                    finishDrag()
                    if (id >= 0 && target != null) applyMove(id, target)
                    return true
                }
                val tile = downTile
                val id = downTileId
                downTile = null
                downTileId = -1
                if (tile != null && !moved) {
                    performClick()
                    onTileTap(id)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                if (dragging) finishDrag()
                downTile = null
                downTileId = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun flatToId(flat: Int): Int {
        val ny = layout.displayed.size
        val t3 = ny + 1
        return when {
            flat in 1..ny -> layout.displayed[flat - 1]
            flat > t3 && flat < t3 + 1 + layout.hidden.size -> layout.hidden.getOrNull(flat - t3 - 1) ?: -1
            else -> -1
        }
    }

    private fun onTileTap(id: Int) {
        if (id < 0) return
        if (id == AppMenuCatalog.SETTINGS_ID) return 
        if (AppMenuRules.toggle(layout, id)) commitAndRebuild()
    }

    private fun applyMove(id: Int, targetFlat: Int) {
        if (AppMenuRules.move(layout, id, targetFlat)) commitAndRebuild()
    }

    private fun commitAndRebuild() {
        store.saveMenus(layout.displayed.toIntArray(), layout.hidden.toIntArray())
        rebuild()
    }

    // ------------------------------------------------------------------------------------
    // Drag visuals
    // ------------------------------------------------------------------------------------

    private fun beginDrag() {
        val tile = downTile ?: return
        val id = downTileId
        if (id < 0) return
        dragging = true
        dragSourceView = tile
        dragId = id
        dragOffsetX = downX - tile.left
        dragOffsetY = downY - tile.top
        tile.alpha = 0.9f
        tile.translationZ = context.dp(6).toFloat()
        (parent as? ViewGroup)?.requestDisallowInterceptTouchEvent(true)
        tile.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        updateHover(downX, downY)
        invalidate()
    }

    private fun updateHover(x: Float, y: Float) {
        val (flat, view) = targetAt(x, y)
        val valid = view != null && view !== dragSourceView &&
            AppMenuRules.canDrop(layout, dragId, flat)
        if (valid) {
            hoverFlat = flat
            hoverView = view
        } else {
            hoverFlat = null
            hoverView = null
        }
    }

    private fun finishDrag() {
        removeCallbacks(longPressRunnable)
        dragSourceView?.let {
            it.alpha = 1f
            it.translationX = 0f
            it.translationY = 0f
            it.translationZ = 0f
        }
        dragging = false
        dragSourceView = null
        dragId = -1
        hoverFlat = null
        hoverView = null
        (parent as? ViewGroup)?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!dragging) return
        val target = hoverView ?: return
        val isHeader = target === displayedHeader || target === hiddenHeader
        val left = if (isHeader) 0f else target.left.toFloat()
        val right = if (isHeader) width.toFloat() else target.right.toFloat()
        val top = target.top.toFloat()
        val bottom = target.bottom.toFloat()
        highlightPaint.color = withAlpha(pal.accent, 0.20f)
        val radius = context.dp(12).toFloat()
        val inset = context.dp(2).toFloat()
        canvas.drawRoundRect(left + inset, top + inset, right - inset, bottom - inset, radius, radius, highlightPaint)
    }
}
