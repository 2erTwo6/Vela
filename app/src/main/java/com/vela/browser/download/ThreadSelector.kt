package com.vela.browser.download

import android.app.Activity
import android.view.Gravity
import android.widget.TextView
import com.vela.browser.R
import com.vela.browser.appChoiceSheet
import com.vela.browser.dp
import com.vela.browser.palette
import com.vela.browser.ripple

internal class ThreadSelector(activity: Activity) : TextView(activity) {
    private val choices = listOf(DEFAULT_THREADS, 16, 32, 48, MAX_THREADS)
    var count = DEFAULT_THREADS
        private set

    init {
        gravity = Gravity.CENTER_VERTICAL
        minHeight = activity.dp(48)
        setPadding(activity.dp(16), 0, activity.dp(16), 0)
        textSize = 14f
        setTextColor(activity.palette().accent)
        background = activity.ripple()
        isFocusable = true
        fun select(value: Int) {
            count = value
            text = activity.getString(R.string.download_threads, value)
        }
        select(count)
        setOnClickListener {
            activity.appChoiceSheet("下载线程数", choices.map { "$it 线程" to null }, choices.indexOf(count)) {
                select(choices[it])
            }
        }
    }
}
