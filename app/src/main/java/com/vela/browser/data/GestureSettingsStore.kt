package com.vela.browser.data

import android.content.Context

class GestureSettingsStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    var videoGesturesEnabled: Boolean
        get() = sp.getBoolean(KEY_ENABLED, true)
        set(value) = sp.edit().putBoolean(KEY_ENABLED, value).apply()

    var disabledVideoGestures: Int
        get() = sp.getInt(KEY_DISABLED, 0)
        set(value) = sp.edit().putInt(KEY_DISABLED, value).apply()

    fun isVideoGestureEnabled(flag: Int): Boolean = (disabledVideoGestures and flag) == 0

    fun setVideoGestureEnabled(flag: Int, enabled: Boolean) {
        val current = disabledVideoGestures
        disabledVideoGestures = if (enabled) current and flag.inv() else current or flag
    }

    companion object {
        const val SP_NAME = "vela_gestures"
        const val KEY_ENABLED = "enablevideogestures"
        const val KEY_DISABLED = "disabledvideogestures"
    }
}

enum class AppVideoGesture(val flag: Int, val label: String) {
    SEEK(1, "滑动快进快退"),
    HOLD(2, "长按倍速"),
    VOLUME(4, "音量调节"),
    BRIGHTNESS(8, "亮度调节")
}
