package com.vela.browser

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import com.vela.browser.ui.AppInterpolators
import kotlin.math.hypot
import kotlin.math.min

internal object AppMotion {
    const val ITEM_ADD_MS = 100L
    const val ITEM_REMOVE_MS = 100L
    const val ITEM_MOVE_MS = 180L
    const val ITEM_CHANGE_MS = 100L
    const val SHEET_MS = 160L
    const val PAGE_MS = 220L
    const val CHANGE_BOUNDS_EXPAND_MS = 220L
    const val CHANGE_BOUNDS_COLLAPSE_MS = 180L

    fun pageOffsetPx(hostWidth: Int, pushed: Boolean): Float =
        hostWidth * (if (pushed) 0.017f else 0.01f)

    fun menuSheetWidth(activity: Activity, topVariant: Boolean): Int? {
        if (!topVariant) return null
        val dm = activity.resources.displayMetrics
        val real = Point()
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = activity.windowManager.currentWindowMetrics.bounds
            real.set(bounds.width(), bounds.height())
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay.getRealSize(real)
        }
        val diagonalInches = if (dm.xdpi > 0f && dm.ydpi > 0f) {
            hypot(real.x / dm.xdpi.toDouble(), real.y / dm.ydpi.toDouble())
        } else 0.0
        val size = activity.resources.configuration.screenLayout and
            Configuration.SCREENLAYOUT_SIZE_MASK
        val large = (size == Configuration.SCREENLAYOUT_SIZE_LARGE ||
            size == Configuration.SCREENLAYOUT_SIZE_XLARGE) && diagonalInches >= 7.0
        if (!large) return null
        val base = min(dm.widthPixels, dm.heightPixels)
        return min(base - activity.dp(96), activity.dp(384)).coerceAtLeast(activity.dp(120))
    }
}

internal fun animateViewHeight(
    view: View,
    fromHeight: Int,
    toHeight: Int,
    duration: Long,
    interpolator: android.animation.TimeInterpolator = AppInterpolators.Standard,
    startDelay: Long = 0L,
    onEnd: (() -> Unit)? = null
): ValueAnimator? {
    if (fromHeight == toHeight || duration <= 0L) {
        setViewHeight(view, toHeight)
        onEnd?.invoke()
        return null
    }
    (view.getTag(R.id.ui_height_animator_tag) as? ValueAnimator)?.let {
        it.removeAllListeners()
        it.cancel()
    }
    val animator = ValueAnimator.ofInt(fromHeight, toHeight)
    animator.duration = duration
    animator.startDelay = startDelay
    animator.interpolator = interpolator
    animator.addUpdateListener { a ->
        setViewHeight(view, a.animatedValue as Int)
    }
    animator.addListener(object : AnimatorListenerAdapter() {
        private var canceled = false
        override fun onAnimationCancel(animation: Animator) { canceled = true }
        override fun onAnimationEnd(animation: Animator) {
            if (view.getTag(R.id.ui_height_animator_tag) === animation) {
                view.setTag(R.id.ui_height_animator_tag, null)
            }
            if (!canceled) onEnd?.invoke()
        }
    })
    view.setTag(R.id.ui_height_animator_tag, animator)
    animator.start()
    return animator
}

/** Sets an exact pixel height on the view's LayoutParams and triggers a re-layout. */
internal fun setViewHeight(view: View, height: Int) {
    val lp = view.layoutParams ?: return
    val h = height.coerceAtLeast(0)
    if (lp.height != h) {
        lp.height = h
        view.layoutParams = lp
    }
}

/** Cancels a running [animateViewHeight] on [view]. */
internal fun cancelViewHeightAnimation(view: View) {
    (view.getTag(R.id.ui_height_animator_tag) as? ValueAnimator)?.let {
        it.removeAllListeners()
        it.cancel()
        view.setTag(R.id.ui_height_animator_tag, null)
    }
}
