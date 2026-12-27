package com.vela.browser

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.vela.browser.tabs.BrowserWebView
import kotlin.math.abs
import kotlin.math.max

class WebSwipeGesture(
    private val webView: BrowserWebView,
    private val enabled: () -> Boolean,
    private val canGoBack: () -> Boolean,
    private val canGoForward: () -> Boolean,
    private val onBack: () -> Unit,
    private val onForward: () -> Unit,
    private val onTakeOver: (MotionEvent) -> Unit
) {
    private companion object {
        const val STATE_IDLE = 0
        const val STATE_DETECTING = 1
        const val STATE_DRAGGING = 2
        const val STATE_ANIMATING = 3
        const val DIR_BACK = 1
        const val DIR_FORWARD = 2
    }

    private val density = webView.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(webView.context).scaledTouchSlop.toFloat()
    private val fourDp = 4f * density
    private val indicatorW = 72f * density          
    private val indicatorH = 60f * density          
    private val indicatorRadius = 24f * density     
    private val edgeOffset = 10f                    // "-10" / "+ 10" raw px in GestureTouchEvent.m()
    private val triggerAt = indicatorW * 4f / 5f    // r = max * 4 / 5

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE64E4E4E.toInt() }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = 0x40808080
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val pillRect = RectF()
    private val arrowPath = Path()

    private var state = STATE_IDLE
    private var direction = 0
    private var allowedMask = 0
    private var downRawX = 0f
    private var downRawY = 0f
    private var downTime = 0L
    private var lastRawX = 0f
    /** Indicator drag offset in px; +[0..triggerAt] for back, -[0..triggerAt] for forward. */
    private var offset = 0f
    private var alpha = 0f
    private var animator: ValueAnimator? = null

    /**
     * Called from BrowserWebView.dispatchTouchEvent before normal WebView handling.
     * @return true when this event belongs to the back/forward gesture and must not reach WebView.
     */
    fun onWebTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelAnimator()
                direction = 0
                offset = 0f
                alpha = 0f
                downRawX = ev.rawX
                downRawY = ev.rawY
                downTime = ev.eventTime
                lastRawX = ev.rawX
                allowedMask = 0
                if (enabled() && webView.width > 0) {
                    if (canGoBack()) allowedMask = allowedMask or DIR_BACK
                    if (canGoForward()) allowedMask = allowedMask or DIR_FORWARD
                }
                state = if (allowedMask != 0) STATE_DETECTING else STATE_IDLE
                return false
            }
            MotionEvent.ACTION_MOVE -> when (state) {
                STATE_DETECTING -> return detect(ev)
                STATE_DRAGGING -> {
                    val dx = ev.rawX - lastRawX
                    lastRawX = ev.rawX
                    val next = offset + dx * 0.8f
                    offset = if (direction == DIR_BACK) next.coerceIn(0f, triggerAt)
                    else next.coerceIn(-triggerAt, 0f)
                    webView.invalidate()
                    return true
                }
                else -> return false
            }
            MotionEvent.ACTION_UP -> {
                if (state == STATE_DRAGGING) {
                    finishDrag(abs(offset) >= triggerAt - 0.01f)
                    return true
                }
                if (state == STATE_DETECTING) state = STATE_IDLE
                return false
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                if (state == STATE_DRAGGING) {
                    cancelDrag()
                    return true
                }
                state = STATE_IDLE
                return false
            }
        }
        return false
    }

    private fun detect(ev: MotionEvent): Boolean {
        val dx = ev.rawX - downRawX
        val dy = ev.rawY - downRawY
        val adx = abs(dx)
        val ady = abs(dy)
        if (adx < fourDp && ady < fourDp) return false
        // GestureTouchEvent.b(): a mostly-vertical move never becomes a back/forward drag.
        // Vela has no pull-to-refresh gesture, so the touch is abandoned for good.
        if (ady > adx) {
            if (ady > slop) state = STATE_IDLE
            return false
        }
        val dir = if (dx > 0f) DIR_BACK else DIR_FORWARD
        if ((allowedMask and dir) == 0) {
            state = STATE_IDLE
            return false
        }
                
        if (dir == DIR_BACK && webView.canScrollHorizontally(-1)) {
            state = STATE_IDLE
            return false
        }
        if (dir == DIR_FORWARD && webView.canScrollHorizontally(1)) {
            state = STATE_IDLE
            return false
        }
        val dt = max(1L, ev.eventTime - downTime)
        val vx = adx / dt.toFloat()
        val vy = ady / dt.toFloat()
        if (adx > slop && adx > ady + fourDp && vx > vy && vx > 0.5f) {
            beginDrag(ev, dir)
            return true
        }
        if (adx > slop) state = STATE_IDLE
        return false
    }

    private fun beginDrag(ev: MotionEvent, dir: Int) {
        direction = dir
        lastRawX = ev.rawX
        offset = 0f
        alpha = 1f
        state = STATE_DRAGGING
        webView.parent?.requestDisallowInterceptTouchEvent(true)
        // Cancel the WebView's in-flight tap/long-press/scroll so it cannot also fire.
        onTakeOver(ev)
        webView.invalidate()
    }

    private fun finishDrag(trigger: Boolean) {
        if (trigger) {
            state = STATE_ANIMATING
            val wasBack = direction == DIR_BACK
            webView.parent?.requestDisallowInterceptTouchEvent(false)
            val a = ValueAnimator.ofFloat(alpha, 0f)
            a.duration = 300L
            a.addUpdateListener {
                alpha = it.animatedValue as Float
                webView.invalidate()
            }
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (state == STATE_ANIMATING) {
                        state = STATE_IDLE
                        offset = 0f
                        alpha = 0f
                        webView.invalidate()
                    }
                }
            })
            animator = a
            a.start()
            if (wasBack) onBack() else onForward()
        } else {
            val from = offset
            val duration = max(1L, (abs(from) / triggerAt * 300f).toLong())
            state = STATE_ANIMATING
            val a = ValueAnimator.ofFloat(from, 0f)
            a.duration = duration
            a.addUpdateListener {
                offset = it.animatedValue as Float
                webView.invalidate()
            }
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (state == STATE_ANIMATING) {
                        state = STATE_IDLE
                        offset = 0f
                        alpha = 0f
                        webView.invalidate()
                        webView.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
            })
            animator = a
            a.start()
        }
    }

    private fun cancelDrag() {
        cancelAnimator()
        state = STATE_IDLE
        offset = 0f
        alpha = 0f
        webView.parent?.requestDisallowInterceptTouchEvent(false)
        webView.invalidate()
    }

    private fun cancelAnimator() {
        animator?.cancel()
        animator = null
    }

    /** Releases animation state on tab destroy / page switch. */
    fun release() {
        cancelAnimator()
        state = STATE_IDLE
        offset = 0f
        alpha = 0f
        webView.parent?.requestDisallowInterceptTouchEvent(false)
    }

    /** Draws the arrow indicator over the WebView content (after super.dispatchDraw). */
    fun draw(canvas: Canvas) {
        if (alpha <= 0f || state == STATE_IDLE || state == STATE_DETECTING) return
        if (direction == 0 || webView.width <= 0) return
        // Drag offsets are in screen pixels even when the page is zoomed.
        val scale = webView.scaleX
        val save = canvas.save()
        canvas.scale(1f / scale, 1f / scale)
        val left = if (direction == DIR_BACK) {
            // Indicator is 72dp wide; at offset=-10dp it peeks 46dp in from the left, and it
            // moves right by 0.8 * finger movement (same 0.8 factor as GestureTouchEvent.o()).
            offset - edgeOffset - indicatorW
        } else {
            // Mirrored: starts 10px past the right edge and slides in from the right.
            webView.width * scale + edgeOffset + offset
        }
        val top = (webView.height * scale - indicatorH) / 2f
        pillRect.set(left, top, left + indicatorW, top + indicatorH)
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        pillPaint.alpha = a
        strokePaint.alpha = a
        arrowPaint.alpha = a
        canvas.drawRoundRect(pillRect, indicatorRadius, indicatorRadius, pillPaint)
        canvas.drawRoundRect(pillRect, indicatorRadius, indicatorRadius, strokePaint)
        val cx = left + indicatorW / 2f
        val cy = top + indicatorH / 2f
        val half = 7f * density
        val wing = 5f * density
        arrowPath.reset()
        if (direction == DIR_BACK) {
            arrowPath.moveTo(cx + wing, cy - half)
            arrowPath.lineTo(cx - wing, cy)
            arrowPath.lineTo(cx + wing, cy + half)
        } else {
            arrowPath.moveTo(cx - wing, cy - half)
            arrowPath.lineTo(cx + wing, cy)
            arrowPath.lineTo(cx - wing, cy + half)
        }
        canvas.drawPath(arrowPath, arrowPaint)
        canvas.restoreToCount(save)
    }
}
