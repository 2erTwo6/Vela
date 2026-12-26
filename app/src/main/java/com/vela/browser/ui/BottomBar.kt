package com.vela.browser.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vela.browser.*
import com.vela.browser.data.UrlTools
import com.vela.browser.tabs.BrowserTab
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

internal object AppInterpolators {
    val LinearOutSlowIn: TimeInterpolator = PathInterpolator(0f, 0f, 0.2f, 1f)
    val FastOutLinearIn: TimeInterpolator = PathInterpolator(0.4f, 0f, 1f, 1f)
    val Emphasized: TimeInterpolator = PathInterpolator(0.2f, 0.2f, 0.8f, 0.8f)
     
    val Standard: TimeInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    /** Android's FastOutSlowInInterpolator — TransitionManager's default ChangeBounds curve. */
    val FastOutSlowIn: TimeInterpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    /** Symmetric sine-like ease-in-out for soft, unhurried page settles. */
    val GentleSettle: TimeInterpolator = PathInterpolator(0.37f, 0f, 0.63f, 1f)
     
    val AccelerateDecelerate: TimeInterpolator = android.view.animation.AccelerateDecelerateInterpolator()
    val OverScroller: TimeInterpolator = TimeInterpolator { t ->
        val u = t - 1f
        u * u * u * u * u + 1f
    }
}

@SuppressLint("ClickableViewAccessibility")
class AppBottomBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    interface DragListener {
        fun canStartSwipe(): Boolean
        fun onDragStart()
        fun onDragMove(rawDx: Float)
        fun onDragRelease(rawDx: Float, canceled: Boolean)
    }

    var dragListener: DragListener? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastRawDx = 0f
    private var activePointerId = -1
    private var dragging = false

    private fun resetTracking() {
        activePointerId = -1
        dragging = false
        lastRawDx = 0f
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val listener = dragListener
        if (listener == null || !listener.canStartSwipe()) {
            if (dragging && ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                resetTracking()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return super.onInterceptTouchEvent(ev)
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetTracking()
                activePointerId = ev.getPointerId(0)
                downX = ev.rawX
                downY = ev.rawY
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == -1) return false
                if (!dragging) {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                        dragging = true
                        lastRawDx = dx
                        parent?.requestDisallowInterceptTouchEvent(true)
                        listener.onDragStart()
                        return true
                    }
                }
                return dragging
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                resetTracking()
                return false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val listener = dragListener ?: return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!listener.canStartSwipe()) return false
                resetTracking()
                activePointerId = ev.getPointerId(0)
                downX = ev.rawX
                downY = ev.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == -1 || !listener.canStartSwipe()) return true
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (!dragging) {
                    if (abs(dx) <= touchSlop || abs(dx) <= abs(dy) * 1.15f) return true
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    listener.onDragStart()
                }
                lastRawDx = dx
                listener.onDragMove(dx)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragging
                val dx = lastRawDx
                val canceled = ev.actionMasked == MotionEvent.ACTION_CANCEL
                resetTracking()
                parent?.requestDisallowInterceptTouchEvent(false)
                if (wasDragging) listener.onDragRelease(dx, canceled)
                return true
            }
        }
        return true
    }
}

class AppTabPreviewPill(
    private val activity: Activity,
    private val root: FrameLayout,
    private val pal: Palette
) {
    private val rtl = activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    private val container = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setPadding(dp(20), dp(14), dp(20), dp(14))
        background = GradientDrawable().apply {
            setColor(0xCC1E1E1E.toInt())
            cornerRadius = dp(30).toFloat()
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val rowsHost = FrameLayout(activity).apply {
        layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    private class Row(val view: LinearLayout, val icon: ImageView, val title: TextView) {
        var bound: BrowserTab? = null
    }

    private fun makeRow(): Row {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)))
        val title = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.onAccent)
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setSingleLine(true)
        }
        row.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        return Row(row, icon, title)
    }

    private val row0 = makeRow()
    private val row1 = makeRow().apply { view.visibility = View.INVISIBLE }

    private val counter = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(pal.onAccent)
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        setSingleLine(true)
        ellipsize = android.text.TextUtils.TruncateAt.END
        textDirection = View.TEXT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
    }

    private var popAnimator: AnimatorSet? = null
    private var hideAnimator: AnimatorSet? = null
    private var rowAnimator: AnimatorSet? = null
    private var rowAnimationTarget: BrowserTab? = null
    private var measuredRowsWidth = 0
    private var wasZ4 = false

    val isActive: Boolean get() = container.parent != null

    private val hideRunnable = Runnable { hideAfterDelay() }

    init {
        rowsHost.addView(row0.view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL
        ))
        rowsHost.addView(row1.view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL
        ))
        container.addView(rowsHost, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(12)
        })
        container.addView(counter, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    private fun haptic() {
        container.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun bindRow(row: Row, tab: BrowserTab, force: Boolean = false) {
        if (!force && row.bound === tab) return
        row.bound = tab
        val favicon = tab.favicon
        if (favicon != null) {
            row.icon.clearColorFilter()
            row.icon.setImageBitmap(favicon)
        } else {
            row.icon.setImageResource(R.drawable.ic_ui_tab_default)
            row.icon.setColorFilter(pal.onAccent)
        }
        val label = tab.title.ifBlank {
            if (tab.isHome) "主页" else UrlTools.displayName("", tab.url)
        }.ifBlank { tab.url }.ifBlank { "无标题" }
        row.title.text = label
    }

    private fun ensureAdded(currentIndex: Int, tabs: List<BrowserTab>) {
        if (container.parent != null) return
        val contentW = root.width - root.paddingLeft - root.paddingRight
        if (contentW <= 0 || tabs.size < 2) return
        val visible = Rect()
        root.getWindowVisibleDisplayFrame(visible)
        val frameW = if (visible.width() > 0) min(contentW, visible.width()) else contentW
        val width = min(dp(300), frameW - dp(96)).coerceAtLeast(dp(120))
        val contentH = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(1)
        container.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(contentH, View.MeasureSpec.AT_MOST)
        )
        val height = container.measuredHeight
        val bottomGap = if (root.paddingBottom > 0) root.paddingBottom + dp(32) else dp(120)
        val topMargin = max(0, contentH - bottomGap - height)
        val lp = FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { this.topMargin = topMargin }
        root.addView(container, lp)
        // Measure/layout immediately so row translations use the real width on the first move.
        val left = root.paddingLeft + (contentW - width) / 2
        container.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        container.layout(left, root.paddingTop + topMargin, left + width, root.paddingTop + topMargin + height)
        measuredRowsWidth = rowsHost.width
        container.alpha = 0f
        container.translationY = 20f
        popAnimator?.cancel()
        val pop = AnimatorSet()
        pop.playTogether(
            ObjectAnimator.ofFloat(container, View.ALPHA, 0f, 1f),
            ObjectAnimator.ofFloat(container, View.TRANSLATION_Y, 20f, 0f)
        )
        pop.duration = 180L
        pop.interpolator = AppInterpolators.LinearOutSlowIn
        pop.start()
        popAnimator = pop
    }

    /** Called once when a bottom-bar horizontal drag begins; reuses a pill still fading out. */
    fun beginSwipe() {
        root.removeCallbacks(hideRunnable)
        hideAnimator?.cancel()
        hideAnimator = null
        popAnimator?.cancel()
        popAnimator = null
        cancelRowAnimator()
        if (container.parent != null) {
            container.alpha = 1f
            container.translationY = 0f
        }
        wasZ4 = false
        row0.bound = null
        row1.bound = null
    }

    private fun cancelRowAnimator(): Boolean {
        val a = rowAnimator ?: return false
        rowAnimator = null
        rowAnimationTarget = null
        a.removeAllListeners()
        a.cancel()
        return true
    }

    private fun rowsWidthPx(): Float =
        (if (rowsHost.width > 0) rowsHost.width else measuredRowsWidth).toFloat()

    fun dragUpdate(currentIndex: Int, direction: Int, f: Float, tabs: List<BrowserTab>) {
        if (tabs.size < 2) return
        val wasActive = isActive
        ensureAdded(currentIndex, tabs)
        if (container.parent == null) return
        root.removeCallbacks(hideRunnable)
        hideAnimator?.cancel()
        hideAnimator = null

        val n = tabs.size
        val cur = currentIndex.coerceIn(0, n - 1)
        val target = if (direction == 0) cur else ((cur + direction) % n + n) % n
        val absF = abs(f)
        val beyond = direction != 0 && absF > 1.0f
        val counterText = "${(if (beyond) target else cur) + 1}/$n"
        val z2 = beyond && !(isActive && counterText == counter.text.toString())
        if (counterText != counter.text.toString()) counter.text = counterText
        bindRow(row0, tabs[cur])
        bindRow(row1, tabs[target])

        val translationBefore = if (wasActive) row0.view.translationX else 0f
        val signum = f.sign * (if (rtl) -1f else 1f)
        val min2 = if (direction == 0 || (!beyond && translationBefore * signum < 0f)) {
            0f
        } else {
            ((absF - 0.15f) / 0.85f).coerceIn(0f, 1f)
        }
        val z4 = z2 || (translationBefore != 0f && min2 == 0f)
        if (z4 && !wasZ4) haptic()
        wasZ4 = z4
                
        // boundary specially: 24dp wobble below the threshold, and a 90+150ms flip above it.
        val z5 = direction != 0 && (currentIndex + direction < 0 || currentIndex + direction >= n)
        val width = rowsWidthPx() + dp(24)
        val child0 = row0.view
        val child1 = row1.view
        if (!z5 || !beyond) {
            // Live drag branch: cancel an in-flight flip, then track the finger.
            cancelRowAnimator()
            child0.alpha = 1f
            child1.alpha = 1f
            child1.visibility = View.INVISIBLE
            child0.translationX = signum * min2 * (if (z5) dp(24).toFloat() else width)
            child0.alpha = if (z5) 1f else 1f - min2
            child1.alpha = min2
            child1.translationX = signum * (min2 - 1f) * width
            child1.visibility = if (z5 || min2 == 0f) View.INVISIBLE else View.VISIBLE
        } else if (z4 || rowAnimator == null) {
                        
            // enters from -24dp in 150ms (DecelerateInterpolator, sequential AnimatorSets).
            cancelRowAnimator()
            child0.alpha = 1f
            child1.alpha = 1f
            if (!wasActive) {
                child0.translationX = signum * dp(24)
                child0.alpha = 1f
            }
            child1.visibility = View.VISIBLE
            child1.alpha = 0f
            child1.translationX = -signum * dp(24)
            val decelerate = DecelerateInterpolator()
            val exitSet = AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(child0, View.TRANSLATION_X, signum * dp(40)),
                    ObjectAnimator.ofFloat(child0, View.ALPHA, 0f)
                )
                duration = 90L
                interpolator = decelerate
            }
            val enterSet = AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(child1, View.TRANSLATION_X, 0f),
                    ObjectAnimator.ofFloat(child1, View.ALPHA, 1f)
                )
                duration = 150L
                interpolator = decelerate
            }
            val swap = AnimatorSet().apply {
                playSequentially(exitSet, enterSet)
                interpolator = decelerate
            }
            rowAnimator = swap
            rowAnimationTarget = tabs[target]
            swap.start()
        }
                
    }

    fun settle(currentIndex: Int, tabs: List<BrowserTab>, committed: Boolean) {
        if (container.parent == null || tabs.isEmpty()) return
        root.removeCallbacks(hideRunnable)
        hideAnimator?.cancel()
        hideAnimator = null
        val n = tabs.size
        val cur = currentIndex.coerceIn(0, n - 1)
        wasZ4 = false
        val child0 = row0.view
        val child1 = row1.view
        if (committed) {
                        
            if (rowAnimator != null && rowAnimationTarget === tabs[cur]) {
                counter.text = "${cur + 1}/$n"
                root.postDelayed(hideRunnable, 500L)
                return
            }
            cancelRowAnimator()
            popAnimator?.cancel()
            popAnimator = null
            container.alpha = 1f
            container.translationY = 0f
            bindRow(row0, tabs[cur], force = true)
            bindRow(row1, tabs[cur], force = true)
            child0.translationX = 0f
            child0.alpha = 1f
            child1.translationX = 0f
            child1.alpha = 0f
            child1.visibility = View.INVISIBLE
            counter.text = "${cur + 1}/$n"
            root.postDelayed(hideRunnable, 500L)
            return
        }

        val droppedFlip = cancelRowAnimator()
        if (droppedFlip) {
            child0.alpha = 1f
            child1.alpha = 1f
            child1.visibility = View.INVISIBLE
        }
        counter.text = "${cur + 1}/$n"
        if (row0.bound === tabs[cur] && child0.translationX != 0f) {
                        
            val targetX = -child0.translationX.sign * (rowsWidthPx() + dp(24))
            val snap = AnimatorSet()
            snap.playTogether(
                ObjectAnimator.ofFloat(child0, View.TRANSLATION_X, 0f),
                ObjectAnimator.ofFloat(child0, View.ALPHA, 1f),
                ObjectAnimator.ofFloat(child1, View.TRANSLATION_X, targetX),
                ObjectAnimator.ofFloat(child1, View.ALPHA, 0f)
            )
            snap.duration = 120L
            snap.interpolator = DecelerateInterpolator()
            var canceled = false
            snap.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (rowAnimator === animation) {
                        rowAnimator = null
                        rowAnimationTarget = null
                    }
                    if (!canceled) {
                        child1.visibility = View.INVISIBLE
                        container.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                }
            })
            rowAnimator = snap
            snap.start()
        } else {
                        
            bindRow(row0, tabs[cur], force = true)
            bindRow(row1, tabs[cur], force = true)
            child0.translationX = 0f
            child0.alpha = 1f
            child1.translationX = 0f
            child1.alpha = 0f
            child1.visibility = View.INVISIBLE
        }
        root.postDelayed(hideRunnable, 500L)
    }

    private fun hideAfterDelay() {
        if (container.parent == null) return
        hideAnimator = null
        val anim = AnimatorSet()
        anim.playTogether(
            ObjectAnimator.ofFloat(container, View.ALPHA, container.alpha, 0f),
            ObjectAnimator.ofFloat(container, View.TRANSLATION_Y, container.translationY, 20f)
        )
        anim.duration = 180L
        anim.interpolator = AppInterpolators.FastOutLinearIn
        var canceled = false
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (hideAnimator === animation) hideAnimator = null
                if (!canceled) (container.parent as? android.view.ViewGroup)?.removeView(container)
            }
        })
        hideAnimator = anim
        anim.start()
    }

    /** Removes the pill and all pending callbacks (used when the activity tears down). */
    fun removeNow() {
        root.removeCallbacks(hideRunnable)
        popAnimator?.cancel()
        popAnimator = null
        cancelRowAnimator()
        val h = hideAnimator
        hideAnimator = null
        h?.cancel()
        (container.parent as? android.view.ViewGroup)?.removeView(container)
    }
}

/**
 * Builds the five-button browser bottom bar and coordinates horizontal tab-switch drags
 * with the floating tab preview pill.
 */
class BottomBar(private val activity: MainActivity, private val pal: Palette) {

    val view: AppBottomBar
    val backIcon: ImageView
    val forwardIcon: ImageView
    val homeIcon: ImageView
    val tabsButton: FrameLayout
    val tabsIcon: ImageView
    val menuIcon: ImageView
    val tabCountBadge: TextView

    private var tabPreview: AppTabPreviewPill? = null
    private var tabDragActive = false
    private var tabDragX = 0f
    private var tabDragDirection = 0
    private var barSpringAnimator: ObjectAnimator? = null
    private var tabBounceAnimator: ObjectAnimator? = null

    init {
        view = AppBottomBar(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(pal.bar)
        }
        val back = barButton(R.drawable.ic_ui_back, "网页后退") {
            activity.current?.let { it.updateNavigation(); if (it.canGoBack) it.goBack() }
        }
        backIcon = back.getChildAt(0) as ImageView
        val forward = barButton(R.drawable.ic_ui_forward, "网页前进") {
            activity.current?.let { it.updateNavigation(); if (it.canGoForward) it.goForward() }
        }
        forwardIcon = forward.getChildAt(0) as ImageView
        val home = barButton(R.drawable.ic_ui_home, "主页") { activity.tabManager.goHome() }
        homeIcon = home.getChildAt(0) as ImageView

        val tabBtn = FrameLayout(activity).apply {
            isClickable = true; isFocusable = true
            foreground = activity.ripple(true)
            contentDescription = "标签页"
            setOnClickListener {
                if (activity.tabSwitcher.isShowing) activity.tabSwitcher.dismiss() else activity.tabSwitcher.show()
            }
        }
        tabsIcon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_ui_tabs)
            setColorFilter(pal.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        tabBtn.addView(tabsIcon, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tabCountBadge = TextView(activity).apply {
            text = "1"
            textSize = 11f
            setTextColor(pal.icon)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, activity.dp(1), 0, activity.dp(1))
        }
        tabBtn.addView(tabCountBadge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tabsButton = tabBtn

        val menu = barButton(R.drawable.ic_ui_menu, "菜单") { activity.browserMenu.showMainMenu() }
        menuIcon = menu.getChildAt(0) as ImageView

        for (v in listOf(back, forward, home, tabBtn, menu)) {
            view.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        view.dragListener = object : AppBottomBar.DragListener {
            override fun canStartSwipe(): Boolean = activity.tabs.size > 1
            override fun onDragStart() = beginDrag()
            override fun onDragMove(rawDx: Float) = updateDrag(rawDx)
            override fun onDragRelease(rawDx: Float, canceled: Boolean) = finishDrag(canceled)
        }
    }

    private fun barButton(iconRes: Int, desc: String, onClick: () -> Unit): FrameLayout {
        val p = activity.palette()
        val box = FrameLayout(activity).apply {
            isClickable = true; isFocusable = true
            foreground = activity.ripple(true)
            contentDescription = desc
            setOnClickListener { activity.privacyPolicy.dismissSiteInfo(); onClick() }
        }
        box.addView(ImageView(activity).apply {
            setImageResource(iconRes)
            setColorFilter(p.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return box
    }

    private fun beginDrag() {
        if (activity.tabs.size < 2) return
        tabDragActive = true
        tabDragX = 0f
        tabDragDirection = 0
        barSpringAnimator?.cancel()
        barSpringAnimator = null
        view.translationX = 0f
        tabPreview?.beginSwipe()
    }

    private fun updateDrag(rawDx: Float) {
        if (!tabDragActive || activity.tabs.size < 2) return
        val maxDrag = activity.dp(84).toFloat()
        val tabs = activity.tabs
        val currentIndex = tabs.indexOf(activity.current).let { if (it < 0) 0 else it }
        val edgeBlocked = (rawDx > 0f && currentIndex == 0) ||
            (rawDx < 0f && currentIndex == tabs.lastIndex)
        val effective = rawDx / if (edgeBlocked) 1.6f else 1f
        val x = effective.coerceIn(-maxDrag, maxDrag)
        tabDragX = x
        view.translationX = x
        val f = x / maxDrag / 0.8f
        val direction = when {
            x > 0f -> -1
            x < 0f -> 1
            else -> 0
        }
        tabDragDirection = direction
        val thresholdReached = kotlin.math.abs(f) >= 0.2f
        val pill = tabPreview ?: if (thresholdReached) {
            AppTabPreviewPill(activity, activity.root, activity.palette()).also { tabPreview = it }
        } else null
        if (pill != null && (thresholdReached || pill.isActive)) {
            pill.dragUpdate(currentIndex, direction, f, tabs)
        }
    }

    private fun finishDrag(canceled: Boolean) {
        if (!tabDragActive) {
            view.translationX = 0f
            return
        }
        tabDragActive = false
        val maxDrag = activity.dp(84).toFloat()
        val f = tabDragX / maxDrag / 0.8f
        val direction = tabDragDirection
        val tabs = activity.tabs
        val currentIndex = tabs.indexOf(activity.current).let { if (it < 0) 0 else it }
        val pill = tabPreview
        springBack(tabDragX)
        tabDragX = 0f
        tabDragDirection = 0
        if (pill == null || !pill.isActive) return
        val shouldSwitch = !canceled && kotlin.math.abs(f) > 1.0f &&
            direction != 0 && tabs.size > 1
        if (shouldSwitch) {
            val target = ((currentIndex + direction) % tabs.size + tabs.size) % tabs.size
            activity.tabManager.selectTab(tabs[target])
            val now = tabs.indexOf(activity.current).let { if (it < 0) 0 else it }
            pill.settle(now, tabs, committed = true)
        } else {
            pill.settle(currentIndex, tabs, committed = false)
        }
    }

    private fun springBack(from: Float) {
        barSpringAnimator?.cancel()
        if (kotlin.math.abs(from) < 0.5f) {
            view.translationX = 0f
            barSpringAnimator = null
            return
        }
        val anim = ObjectAnimator.ofFloat(view, View.TRANSLATION_X, from, 0f)
        anim.duration = 250L
        anim.interpolator = AppInterpolators.OverScroller
        anim.start()
        barSpringAnimator = anim
    }

    fun bounce() {
        if (tabsButton.height <= 0) return
        tabBounceAnimator?.cancel()
        val anim = ObjectAnimator.ofFloat(
            tabsButton, View.TRANSLATION_Y, 0f, -tabsButton.height * 0.3f, 0f
        )
        anim.duration = 280L
        anim.interpolator = AppInterpolators.Emphasized
        anim.start()
        tabBounceAnimator = anim
    }

    fun updateBadge(count: Int) {
        val p = activity.palette()
        tabCountBadge.setTextColor(p.icon)
        tabCountBadge.text = if (count > 99) ":)" else count.toString()
        tabCountBadge.visibility = if (count == 0) View.GONE else View.VISIBLE
    }

    fun updateChromeIcons(p: Palette, tabCount: Int) {
        backIcon.alpha = 1f
        forwardIcon.alpha = 1f
        homeIcon.setColorFilter(p.icon)
        tabsIcon.setColorFilter(p.icon)
        tabCountBadge.setTextColor(p.icon)
        tabCountBadge.text = if (tabCount > 99) ":)" else tabCount.toString()
        tabCountBadge.visibility = if (tabCount == 0) View.GONE else View.VISIBLE
    }

    fun cancelAnimations() {
        tabPreview?.removeNow()
        tabPreview = null
        barSpringAnimator?.cancel()
        tabBounceAnimator?.cancel()
    }
}
