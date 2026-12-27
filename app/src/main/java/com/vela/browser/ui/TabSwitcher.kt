package com.vela.browser.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.OverScroller
import android.widget.TextView
import com.vela.browser.*
import com.vela.browser.data.UrlTools
import com.vela.browser.tabs.BrowserTab
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

class AppTabsPanel(
    private val activity: Activity,
    private val pal: Palette,

    private val topAnchored: Boolean,
    private val maxListHeight: Int,
    private val tabs: List<BrowserTab>,
    private val currentTab: () -> BrowserTab?,
    private val onSelect: (BrowserTab) -> Unit,
    private val onIconClick: (BrowserTab) -> Unit,
    private val onShowActions: (BrowserTab) -> Unit,
    private val onClose: (BrowserTab) -> Unit,
    private val onNewTab: () -> Unit,
    private val onOrderChanged: (List<BrowserTab>) -> Unit
) {
    private val rowHeight = activity.dp(48)
    private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(activity).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(activity).scaledMaximumFlingVelocity

    val overlay: FrameLayout
    val scrim: View
    val panel: LinearLayout
    private val list: TabList
    private var released = false
    private val rows = mutableListOf<TabRow>()

    init {
        overlay = FrameLayout(activity).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            setOnClickListener { /* handled by MainActivity */ }
        }
        scrim = View(activity).apply {
            setBackgroundColor(0x1F000000)
            isClickable = false
        }
        overlay.addView(scrim, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
                        
            background = if (topAnchored) {
                AppPanelDrawable(pal.sheet, 0f, activity.dp(AppDims.SHEET_RADIUS_DP).toFloat())
            } else {
                AppPanelDrawable(pal.sheet, activity.dp(AppDims.SHEET_RADIUS_DP).toFloat(), 0f)
            }
            setPadding(0, activity.dp(8), 0, activity.dp(8))
            isClickable = true
        }
        list = TabList(activity)
        panel.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight))

        val add = ImageView(activity).apply {
            setImageResource(R.drawable.ic_ui_tab_add)
            setColorFilter(pal.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackground(activity.ripple(false))
            contentDescription = "新建标签"
            setOnClickListener { onNewTab() }
        }
        panel.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(48)))
        overlay.addView(
            panel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                if (topAnchored) Gravity.TOP else Gravity.BOTTOM
            )
        )
        refresh(animate = false)
    }

    /** Wires the scrim/mask click to MainActivity's existing dismiss entry point. */
    fun setDismissRequested(action: () -> Unit) {
        overlay.setOnClickListener { action() }
    }

    /** Number of tabs currently represented by rows (used by tests / MainActivity). */
    fun rowCount(): Int = rows.size

    fun release() {
        released = true
        list.release()
        for (r in rows) {
            r.animate().cancel()
            r.clearAnimation()
        }
    }

    fun refresh(animate: Boolean = true, animateViewport: Boolean = animate) {
        if (released) return
        val desired = tabs.toList()
        // Drop rows whose tab disappeared (the interactive close path already ran its own
        // 100ms collapse before calling onClose, so this is normally a no-op).
        val gone = rows.filter { r -> desired.none { it === r.tab } }
        for (r in gone) {
            r.animate().cancel()
            list.removeView(r)
            rows.remove(r)
        }
        // Create missing rows.  On add, start at zero height and alpha and grow (add 100ms).
        for (tab in desired) {
            if (rows.any { it.tab === tab }) continue
            val row = buildRow(tab)
            val index = desired.indexOf(tab).coerceIn(0, rows.size)
            rows.add(index, row)
            val at = desired.take(index).count { wanted -> rows.any { it.tab === wanted } } // children are synced below
            list.addView(row, at.coerceIn(0, list.childCount), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (animate) 0 else rowHeight))
            if (animate) {
                row.alpha = 0f
                val anim = ValueAnimator.ofInt(0, rowHeight)
                anim.duration = AppMotion.ITEM_ADD_MS
                anim.interpolator = AppInterpolators.FastOutSlowIn
                anim.addUpdateListener { a -> setRowHeight(row, a.animatedValue as Int) }
                anim.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) {
                        if (row.parent != null) setRowHeight(row, rowHeight)
                    }
                })
                row.setTag(R.id.ui_row_height_anim_tag, anim)
                anim.start()
                row.animate().alpha(1f).setDuration(AppMotion.ITEM_ADD_MS).start()
            } else {
                row.alpha = 1f
            }
        }
        // Keep child/row order in sync with the model.
        syncOrder(animate && !list.dragActive())
        bindRows()
        animateViewportHeight(animateViewport)
        list.requestLayout()
    }

    private fun syncOrder(animateMoves: Boolean) {
        val desiredRows = tabs.mapNotNull { t -> rows.firstOrNull { it.tab === t } }
        if (desiredRows.size != rows.size) return
        var reordered = false
        for ((i, r) in desiredRows.withIndex()) {
            if (rows[i] !== r) { rows.clear(); rows.addAll(desiredRows); reordered = true; break }
        }
        val oldTops = HashMap<TabRow, Float>()
        for (r in rows) oldTops[r] = r.top + r.translationY
        var changed = false
        for ((i, r) in desiredRows.withIndex()) {
            if (list.indexOfChild(r) != i) {
                list.removeView(r)
                list.addView(r, i)
                changed = true
            }
        }
        if (changed) list.requestLayout()
        if (changed && animateMoves) {
            list.post {
                for (r in desiredRows) {
                    if (r === list.draggedRow()) continue
                    val old = oldTops[r] ?: continue
                    val dy = old - r.top
                    if (abs(dy) > 0.5f) {
                        r.animate().cancel()
                        r.translationY = dy
                        r.animate().translationY(0f).setDuration(AppMotion.ITEM_MOVE_MS)
                            .setInterpolator(AppInterpolators.FastOutSlowIn).start()
                    }
                }
            }
        }
        if (reordered && !animateMoves) {
            for (r in rows) r.translationY = 0f
        }
    }

    private fun bindRows() {
        val cur = currentTab()
        for (r in rows) {
            val active = r.tab === cur
            r.title.text = tabLabel(r.tab)
            r.title.setTextColor(if (active) pal.accent else pal.text)
            r.title.typeface = Typeface.create("sans-serif", if (active) Typeface.BOLD else Typeface.NORMAL)
            val favicon = r.tab.favicon
            if (favicon != null) {
                r.icon.clearColorFilter()
                r.icon.setImageBitmap(favicon)
            } else {
                r.icon.setImageResource(R.drawable.ic_ui_tab_default)
                r.icon.setColorFilter(pal.icon)
                if (!r.tab.incognito && r.tab.page == null) SiteIcons.bind(r.icon, r.tab.url)
            }
        }
    }

    private fun tabLabel(tab: BrowserTab): String =
        tab.title.ifBlank { if (tab.isHome) "新标签页" else UrlTools.displayName("", tab.url) }.ifBlank { tab.url }

    private fun buildRow(tab: BrowserTab): TabRow {
        val row = TabRow(activity, tab)
        row.isClickable = true
        row.isFocusable = true
        row.foreground = activity.ripple(true)
        row.setOnClickListener { onSelect(tab) }
        row.setOnLongClickListener { onShowActions(tab); true }

        row.icon.apply {
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { onIconClick(tab) }
        }
        row.addView(row.icon, FrameLayout.LayoutParams(rowHeight, rowHeight, Gravity.START or Gravity.CENTER_VERTICAL))

        row.title.apply {
            textSize = 14f
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setFadingEdgeLength(activity.dp(24))
            isHorizontalFadingEdgeEnabled = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(activity.dp(2), 0, activity.dp(2), 0)
        }
        row.addView(row.title, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight).apply {
            leftMargin = rowHeight
            rightMargin = rowHeight
        })
        row.close.apply {
            setImageResource(R.drawable.ic_ui_close_x)
            setColorFilter(pal.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
            setForeground(activity.ripple(true))
            contentDescription = "关闭标签页"
            setOnClickListener { closeRowInteractive(row) }
        }
        row.addView(row.close, FrameLayout.LayoutParams(rowHeight, rowHeight, Gravity.END or Gravity.CENTER_VERTICAL))
        return row
    }

    private fun setRowHeight(row: TabRow, height: Int) {
        val lp = row.layoutParams ?: return
        if (lp.height != height) {
            lp.height = height.coerceAtLeast(0)
            row.layoutParams = lp
        }
    }

    /** Remove animation (DefaultItemAnimator remove: alpha + height collapse in 100ms). */
    private fun closeRowInteractive(row: TabRow) {
        if (released || row.closing || row.parent == null) return
        row.closing = true
        (row.getTag(R.id.ui_row_height_anim_tag) as? ValueAnimator)?.let {
            it.removeAllListeners()
            it.cancel()
        }
        row.animate().cancel()
        val start = row.height.coerceAtLeast(0)
        val anim = ValueAnimator.ofInt(start, 0)
        anim.duration = AppMotion.ITEM_REMOVE_MS
        anim.interpolator = AppInterpolators.FastOutSlowIn
        anim.addUpdateListener { a -> setRowHeight(row, a.animatedValue as Int) }
        anim.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false
            override fun onAnimationCancel(animation: Animator) { canceled = true }
            override fun onAnimationEnd(animation: Animator) {
                if (released || canceled) return
                list.removeView(row)
                rows.remove(row)
                resetRowAfterRemoval(row)
                onClose(row.tab)
                refresh(animate = false, animateViewport = true)
            }
        })
        row.setTag(R.id.ui_row_height_anim_tag, anim)
        anim.start()
        row.animate().alpha(0f).setDuration(AppMotion.ITEM_REMOVE_MS).start()
    }

    private fun resetRowAfterRemoval(row: TabRow) {
        row.alpha = 1f
        row.translationX = 0f
        row.translationY = 0f
        setRowHeight(row, rowHeight)
    }

    private fun animateViewportHeight(animate: Boolean) {
        val target = min(tabs.size * rowHeight, maxListHeight).coerceAtLeast(rowHeight)
        val lp = list.layoutParams
        val from = if (list.height > 0) list.height else lp.height
        if (from == target) {
            if (lp.height != target) { lp.height = target; list.layoutParams = lp }
            return
        }
        if (!animate) {
            cancelViewHeightAnimation(list)
            lp.height = target
            list.layoutParams = lp
            list.requestLayout()
        } else {
            animateViewHeight(
                list, from, target, AppMotion.ITEM_REMOVE_MS, AppInterpolators.FastOutSlowIn,
                startDelay = AppMotion.ITEM_ADD_MS
            )
        }
    }

    private fun dp(v: Int): Int = activity.dp(v)

    private class TabRow(context: Context, val tab: BrowserTab) : FrameLayout(context) {
        val icon = ImageView(context)
        val title = TextView(context)
        val close = ImageView(context)
        var closing = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private inner class TabList(context: Context) : ViewGroup(context) {
        private val scroller = OverScroller(context)
        private var velocity: VelocityTracker? = null

        // Pending gesture recognised on DOWN before interception.
        private var downRow: TabRow? = null
        private var downX = 0f
        private var downY = 0f
        private var downKind = DOWN_NONE
        private var scrollStartY = 0
        private var scrolling = false

        // Item drag state.
        private var dragRow: TabRow? = null
        private var dragVisualTop = 0f
        private var dragLastY = 0f
        private var dragOriginOrder: List<BrowserTab> = emptyList()

        // Swipe state.
        private var swipeRow: TabRow? = null
        private var swipeStartX = 0f

        fun dragActive(): Boolean = dragRow != null
        fun draggedRow(): TabRow? = dragRow

        private val contentHeight: Int
            get() {
                var h = 0
                for (i in 0 until childCount) h += getChildAt(i).measuredHeight
                return h
            }

        private fun maxScroll(): Int = (contentHeight - height).coerceAtLeast(0)

        private fun rowAt(contentY: Float): TabRow? {
            val y = contentY + scrollY
            for (i in 0 until childCount) {
                val c = getChildAt(i) as? TabRow ?: continue
                if (y >= c.top && y < c.bottom) return c
            }
            return null
        }

        private fun iconHit(row: TabRow, x: Float): Boolean =
            x >= row.left + row.icon.left && x < row.left + row.icon.right

        private fun closeHit(row: TabRow, x: Float): Boolean =
            x >= row.left + row.close.left && x < row.left + row.close.right

        private fun canScroll(): Boolean = maxScroll() > 0

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            setMeasuredDimension(w, h)
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val lp = c.layoutParams
                val ch = if (lp.height >= 0) lp.height else rowHeight
                c.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY)
                )
            }
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            var y = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                c.layout(0, y, r - l, y + c.measuredHeight)
                y += c.measuredHeight
            }
            // Clamp scroll if the content shrank (e.g. after a close animation).
            val max = maxScroll()
            if (scrollY > max) scrollTo(0, max)
        }

        override fun scrollTo(x: Int, y: Int) {
            super.scrollTo(x, y.coerceIn(0, maxScroll()))
        }

        override fun computeScroll() {
            if (scroller.computeScrollOffset()) {
                scrollTo(0, scroller.currY)
                postInvalidateOnAnimation()
            }
        }

        fun cancelRowGestures() {
            dragRow?.let { r ->
                r.animate().cancel()
                r.translationY = 0f
                clearDragVisual(r)
            }
            dragRow = null
            swipeRow?.let { r ->
                r.animate().cancel()
                r.translationX = 0f
            }
            swipeRow = null
            scrolling = false
            recycleVelocity()
        }

        private fun clearDragVisual(r: TabRow) {
            r.background = null
            r.elevation = 0f
        }

        private fun recycleVelocity() {
            velocity?.recycle()
            velocity = null
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (dragRow != null || swipeRow != null || scrolling) return true
                    downX = ev.x
                    downY = ev.y
                    downRow = rowAt(ev.y)
                    downKind = when {
                        downRow == null -> DOWN_NONE
                        // The close button keeps its own click and never starts a gesture.
                        closeHit(downRow!!, ev.x) -> DOWN_CLOSE
                                                
                        iconHit(downRow!!, ev.x) -> DOWN_ICON
                        else -> DOWN_ROW
                    }
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    val row = downRow ?: return false
                    if (dragRow != null || swipeRow != null || scrolling) return true
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    when (downKind) {
                        DOWN_ICON -> {
                            // ItemTouchHelper drag flags UP|DOWN: only vertical travel starts the
                                                        
                            if (abs(dy) > touchSlop && abs(dy) >= abs(dx) && rows.size > 1) {
                                beginDrag(row, ev.y)
                                return true
                            }
                        }
                        DOWN_ROW -> {
                            if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f) {
                                beginSwipe(row, ev.x)
                                return true
                            }
                            if (abs(dy) > touchSlop && abs(dy) > abs(dx) && canScroll()) {
                                beginScroll()
                                return true
                            }
                        }
                    }
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    downRow = null
                    downKind = DOWN_NONE
                    return false
                }
            }
            return false
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when {
                dragRow != null -> return handleDragTouch(ev)
                swipeRow != null -> return handleSwipeTouch(ev)
                scrolling -> return handleScrollTouch(ev)
            }
            return super.onTouchEvent(ev)
        }

        // ---------------------------------------------------------------- scrolling
        private fun beginScroll() {
            scrolling = true
            scrollStartY = scrollY
            scroller.forceFinished(true)
            parent?.requestDisallowInterceptTouchEvent(true)
            recycleVelocity()
            velocity = VelocityTracker.obtain()
            downRow = null
            downKind = DOWN_NONE
        }

        private fun handleScrollTouch(ev: MotionEvent): Boolean {
            if (velocity == null) velocity = VelocityTracker.obtain()
            velocity?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dy = (ev.y - downY).toInt()
                    scrollTo(0, scrollStartY - dy)
                }
                MotionEvent.ACTION_UP -> {
                    val v = velocity
                    if (v != null) {
                        v.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                        val vy = v.yVelocity
                        if (abs(vy) > minFlingVelocity) {
                            scroller.fling(0, scrollY, 0, (-vy).toInt(), 0, 0, 0, maxScroll())
                            postInvalidateOnAnimation()
                        }
                    }
                    endScroll()
                }
                MotionEvent.ACTION_CANCEL -> endScroll()
            }
            return true
        }

        private fun endScroll() {
            scrolling = false
            downRow = null
            downKind = DOWN_NONE
            parent?.requestDisallowInterceptTouchEvent(false)
            recycleVelocity()
        }

        private fun beginDrag(row: TabRow, y: Float) {
            dragRow = row
            dragOriginOrder = rows.map { it.tab }
            dragVisualTop = row.top + row.translationY
            dragLastY = y
            downRow = null
            downKind = DOWN_NONE
            scroller.forceFinished(true)
            row.animate().cancel()
            row.translationX = 0f
                        
            row.background = ColorDrawable(0x30808080)
            row.elevation = dp(6).toFloat()
            parent?.requestDisallowInterceptTouchEvent(true)
            row.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }

        private fun handleDragTouch(ev: MotionEvent): Boolean {
            val row = dragRow ?: return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - dragLastY
                    dragLastY = ev.y
                    dragVisualTop += dy
                    autoScrollDuringDrag(ev.y)
                    updateDragTarget()
                    applyDragTranslation()
                }
                MotionEvent.ACTION_UP -> finishDrag(row, canceled = false)
                MotionEvent.ACTION_CANCEL -> finishDrag(row, canceled = true)
            }
            return true
        }

        private fun applyDragTranslation() {
            val row = dragRow ?: return
            val slot = rows.indexOf(row) * rowHeight
            row.translationY = dragVisualTop - slot
        }

        private fun autoScrollDuringDrag(viewY: Float) {
            val edge = dp(24).toFloat()
            val step = dp(8)
            val delta = when {
                viewY < edge && scrollY > 0 -> -min(step, scrollY)
                viewY > height - edge && scrollY < maxScroll() -> min(step, maxScroll() - scrollY)
                else -> 0
            }
            if (delta != 0) {
                scrollBy(0, delta)
                dragVisualTop += delta
            }
        }

        /** ItemTouchHelper.onMove: crossing the neighbouring row's midpoint swaps the two rows;
         *  the displaced row animates to its new slot with the 180ms move duration. */
        private fun updateDragTarget() {
            val row = dragRow ?: return
            val center = dragVisualTop + rowHeight / 2f
            val target = (center / rowHeight).toInt().coerceIn(0, rows.lastIndex)
            val from = rows.indexOf(row)
            if (target == from) return
            val oldVisual = HashMap<TabRow, Float>()
            for (r in rows) oldVisual[r] = r.top + r.translationY
            rows.removeAt(from)
            rows.add(target, row)
            for ((i, r) in rows.withIndex()) {
                if (indexOfChild(r) != i) {
                    removeView(r)
                    addView(r, i)
                }
            }
            for (r in rows) {
                if (r === row) continue
                val newSlot = rows.indexOf(r) * rowHeight.toFloat()
                val delta = (oldVisual[r] ?: newSlot) - newSlot
                r.animate().cancel()
                r.translationY = delta
                if (abs(delta) > 0.5f) {
                    r.animate().translationY(0f).setDuration(AppMotion.ITEM_MOVE_MS)
                        .setInterpolator(AppInterpolators.FastOutSlowIn).start()
                }
            }
            requestLayout()
        }

        private fun finishDrag(row: TabRow, canceled: Boolean) {
            val finalOrder = rows.map { it.tab }
            val changed = finalOrder != dragOriginOrder
            row.animate().cancel()
            if (canceled && changed) {
                // Restore the model order and the row stack.
                val byTab = rows.associateBy { it.tab }
                rows.clear()
                for (t in dragOriginOrder) byTab[t]?.let { rows.add(it) }
                for ((i, r) in rows.withIndex()) {
                    if (indexOfChild(r) != i) {
                        removeView(r)
                        addView(r, i)
                    }
                }
                for (r in rows) r.translationY = 0f
                requestLayout()
            }
            clearDragVisual(row)
            dragRow = null
            parent?.requestDisallowInterceptTouchEvent(false)
            if (!canceled && changed) {
                // Commit before the settle animation; the host updates the shared tab list.
                onOrderChanged(finalOrder)
            }
            val home = (rows.indexOf(row) * rowHeight).toFloat()
            val offset = dragVisualTop - home
            row.translationY = offset
            if (abs(offset) > 0.5f) {
                row.animate().translationY(0f).setDuration(AppMotion.ITEM_MOVE_MS)
                    .setInterpolator(AppInterpolators.FastOutSlowIn).start()
            } else {
                row.translationY = 0f
            }
        }

        // ---------------------------------------------------------------- swipe to close
        private fun beginSwipe(row: TabRow, x: Float) {
            swipeRow = row
            swipeStartX = x
            downRow = null
            downKind = DOWN_NONE
            scroller.forceFinished(true)
            parent?.requestDisallowInterceptTouchEvent(true)
            if (velocity == null) velocity = VelocityTracker.obtain()
        }

        private fun handleSwipeTouch(ev: MotionEvent): Boolean {
            val row = swipeRow ?: return false
            if (velocity == null) velocity = VelocityTracker.obtain()
            velocity?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - swipeStartX
                    row.translationX = dx
                }
                MotionEvent.ACTION_UP -> finishSwipe(row, canceled = false)
                MotionEvent.ACTION_CANCEL -> finishSwipe(row, canceled = true)
            }
            return true
        }

        private fun finishSwipe(row: TabRow, canceled: Boolean) {
            val dx = row.translationX
            var vx = 0f
            velocity?.let {
                it.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                vx = it.xVelocity
            }
            recycleVelocity()
            swipeRow = null
            parent?.requestDisallowInterceptTouchEvent(false)
            val escapeVelocity = 0.5f * maxFlingVelocity
            val commit = !canceled && (abs(dx) > width * 0.5f ||
                (abs(vx) > escapeVelocity && sign(vx) == sign(dx) && abs(dx) > touchSlop))
            val target = if (commit) (if (dx >= 0f) width else -width).toFloat() else 0f
            row.animate().cancel()
            row.animate().translationX(target).setDuration(200L)
                .setInterpolator(if (commit) AppInterpolators.FastOutLinearIn else DecelerateInterpolator())
                .withEndAction {
                    if (commit && !released) {
                        // onSwiped -> session close: the panel stays open, the row is removed
                        // with the 100ms remove animation while still off-screen.
                        closeRowInteractive(row)
                    } else {
                        row.translationX = 0f
                    }
                }.start()
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            // Reset scroll-velocity tracking when a new gesture begins.
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) recycleVelocity()
            return super.dispatchTouchEvent(ev)
        }

        fun release() {
            cancelRowGestures()
            scroller.forceFinished(true)
            for (i in 0 until childCount) {
                (getChildAt(i) as? TabRow)?.let { r ->
                    (r.getTag(R.id.ui_row_height_anim_tag) as? ValueAnimator)?.cancel()
                }
            }
        }

    }

    private companion object {
        const val DOWN_NONE = 0
        const val DOWN_ICON = 1
        const val DOWN_ROW = 2
        const val DOWN_CLOSE = 3
    }
}

/**
 * Shows/dismisses the tab switcher overlay and owns the per-tab action sheet.
 */
class TabSwitcher(private val activity: MainActivity) {

    private var tabsOverlay: View? = null
    private var tabsPanel: View? = null
    private var tabsPanelController: AppTabsPanel? = null
    private var tabsPanelAtTop = false

    val isShowing: Boolean get() = tabsOverlay != null

    fun show() {
        activity.privacyPolicy.dismissSiteInfo(immediate = true)
        if (activity.suggestions.editing) activity.suggestions.endEditing()
        if (activity.tabs.isEmpty()) return
        dismiss(immediate = true)
        val pal = activity.palette()

        // The tab sheet is anchored to the opposite side from the toolbar.
        val topAnchored = !activity.prefs.toolbarBottom
        val browserHeight = if (activity.contentHost.height > 0) activity.contentHost.height
        else activity.resources.displayMetrics.heightPixels - activity.dp(48) - activity.dp(96)
        // The panel itself is the content host minus 16dp (the old d.java max_height).
        val maxListHeight = (browserHeight - activity.dp(16) - activity.dp(48) - activity.dp(16)).coerceAtLeast(activity.dp(48))

        val controller = AppTabsPanel(
            activity = activity,
            pal = pal,
            topAnchored = topAnchored,
            maxListHeight = maxListHeight,
            tabs = activity.tabs,
            currentTab = { activity.current },
            onSelect = { tab -> dismiss(); activity.tabManager.selectTab(tab) },
            onIconClick = { tab -> dismiss(); showTabActions(tab) },
            onShowActions = { tab -> showTabActions(tab) },
            onClose = { tab -> activity.tabManager.closeTab(tab) },
            onNewTab = { dismiss(); activity.tabManager.newTab(null, select = true) },
            onOrderChanged = { order -> activity.tabManager.reorderTabs(order) }
        )
        controller.setDismissRequested { dismiss() }
        val overlay = controller.overlay
        val panel = controller.panel
        activity.contentHost.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        tabsOverlay = overlay
        tabsPanel = panel
        tabsPanelController = controller
        tabsPanelAtTop = topAnchored

        val from = if (topAnchored) -120f else 120f
        panel.alpha = 0f
        panel.translationY = from
        panel.animate().alpha(1f).translationY(0f).setDuration(160L)
            .setInterpolator(AppInterpolators.LinearOutSlowIn).start()
        val scrim = controller.scrim
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(160L)
            .setInterpolator(AppInterpolators.LinearOutSlowIn).start()
    }

    fun dismiss(immediate: Boolean = false) {
        val v = tabsOverlay ?: return
        val controller = tabsPanelController
        val p = tabsPanel
        tabsOverlay = null
        tabsPanel = null
        tabsPanelController = null
        v.isClickable = false
        v.setOnClickListener(null)
        if (controller != null && (immediate || p == null)) {
            controller.release()
        }
        if (p == null || immediate) {
            (v.parent as? ViewGroup)?.removeView(v)
            return
        }
        disableViewTreeForOverlayExit(p)
        val scrim = (v as? ViewGroup)?.getChildAt(0)
        scrim?.animate()?.cancel()
        scrim?.animate()?.alpha(0f)?.setDuration(160L)
            ?.setInterpolator(AppInterpolators.FastOutLinearIn)?.start()
        p.animate().cancel()
        val to = if (tabsPanelAtTop) -120f else 120f
        p.animate().alpha(0f).translationY(to).setDuration(160L)
            .setInterpolator(AppInterpolators.FastOutLinearIn)
            .withEndAction {
                controller?.release()
                (v.parent as? ViewGroup)?.removeView(v)
            }
            .start()
    }

    private fun disableViewTreeForOverlayExit(view: View) {
        view.isEnabled = false
        view.isClickable = false
        view.isLongClickable = false
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) disableViewTreeForOverlayExit(view.getChildAt(i))
        }
    }

    fun showTabActions(tab: BrowserTab) {
        val s = activity.showSheet(tab.title.ifBlank { "新标签页" })
        val pal = s.pal
        fun add(icon: Int, label: String, action: () -> Unit) {
            s.body.addView(activity.rowView(activity.iconCircle(icon, 36, pal.text, pal.chip, 19), label, null, null, RowOpts(onClick = { s.dismiss(); action() })),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        add(R.drawable.ic_add, "复制标签页") {
            activity.tabManager.selectTab(tab)
            activity.tabManager.newTab(if (tab.isHome) null else tab.url)
        }
        add(R.drawable.ic_close, "关闭标签页") { activity.tabManager.closeTab(tab) }
        add(R.drawable.ic_tabs, "关闭其它标签页") { activity.tabManager.closeOtherTabs(tab) }
        add(R.drawable.ic_delete, "关闭所有标签页") { activity.tabManager.closeAllTabs() }
    }
}
