package com.vela.browser

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.vela.browser.data.GestureSettingsStore
import com.vela.browser.data.AppVideoGesture
import com.vela.browser.tabs.BrowserTab
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Result of the JS state probe for the page's primary <video>. */
data class VideoGestureState(
    val hasVideo: Boolean,
    val durationMs: Long,
    val positionMs: Long,
    val rate: Float,
    val paused: Boolean
)

object VideoGestureScripts {
    private const val PICK_VIDEO =
        "(function(){var out=[];function walk(root,depth){if(!root||depth>4)return;try{" +
        "var vs=root.querySelectorAll('video');for(var i=0;i<vs.length;i++)out.push(vs[i]);" +
        "var all=root.querySelectorAll('*');for(var j=0;j<all.length;j++){var el=all[j];" +
        "if(el.shadowRoot)walk(el.shadowRoot,depth+1);" +
        "if(String(el.tagName||'').toLowerCase()==='iframe'){try{if(el.contentDocument)walk(el.contentDocument,depth+1);}catch(e){}}}}catch(e){}}" +
        "if(document.fullscreenElement)walk(document.fullscreenElement,0);" +
        "if(!out.length)walk(document,0);" +
        "if(!out.length)return null;" +
        "for(var a=0;a<out.length;a++){if(!out[a].paused&&!out[a].ended)return out[a];}" +
        "for(var b=0;b<out.length;b++){if(out[b].readyState>0)return out[b];}" +
        "return out[0];})()"

    val STATE_JS: String =
        "(function(){try{var v=$PICK_VIDEO;if(!v)return JSON.stringify({hasVideo:false});" +
        "var d=isFinite(v.duration)?v.duration:0;" +
        "return JSON.stringify({hasVideo:true,duration:Math.round(d*1000),position:Math.round((v.currentTime||0)*1000)," +
        "rate:(v.playbackRate||1),paused:!!v.paused});}catch(e){return JSON.stringify({hasVideo:false});}})()"

    fun seekByFractionJs(fraction: Float): String {
        val f = String.format(Locale.US, "%.5f", fraction)
        return "(function(){try{var v=$PICK_VIDEO;if(!v)return 'none';" +
            "var d=isFinite(v.duration)?v.duration:0;" +
            "var delta=Math.round(($f)*Math.min(d,300));" +
            "var max=d>0?d:1e9;v.currentTime=Math.max(0,Math.min(max,(v.currentTime||0)+delta));" +
            "return String(delta);}catch(e){return 'error';}})()"
    }

    val SPEED_UP_JS: String =
        "(function(){try{var v=$PICK_VIDEO;if(!v||v.paused)return JSON.stringify({ok:false});" +
        "var prev=(v.playbackRate||1);var next=prev<=2.5?3.0:(prev+0.5);" +
        "v.__velaPrevRate=prev;v.playbackRate=next;" +
        "return JSON.stringify({ok:true,rate:next,prev:prev});}catch(e){return JSON.stringify({ok:false});}})()"

    val REVERT_SPEED_JS: String =
        "(function(){try{var v=$PICK_VIDEO;if(v&&typeof v.__velaPrevRate==='number'){" +
        "v.playbackRate=v.__velaPrevRate;delete v.__velaPrevRate;}}catch(e){}})()"
}

interface VideoGestureControl {
    fun queryState(callback: (VideoGestureState) -> Unit)
    fun seekByFraction(fraction: Float)
    fun speedUp(callback: (Float?) -> Unit)
    fun restoreSpeed()
}

 class TabVideoGestureControl(private val tab: BrowserTab) : VideoGestureControl {
    override fun queryState(callback: (VideoGestureState) -> Unit) {
        tab.evaluate(VideoGestureScripts.STATE_JS) { raw ->
            val text = BrowserTab.decodeJsString(raw)
            val o = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            val state = VideoGestureState(
                o.optBoolean("hasVideo", false),
                o.optLong("duration", 0L),
                o.optLong("position", 0L),
                o.optDouble("rate", 1.0).toFloat(),
                o.optBoolean("paused", true)
            )
            tab.activity.runOnUiThread { callback(state) }
        }
    }

    override fun seekByFraction(fraction: Float) {
        tab.evaluate(VideoGestureScripts.seekByFractionJs(fraction))
    }

    override fun speedUp(callback: (Float?) -> Unit) {
        tab.evaluate(VideoGestureScripts.SPEED_UP_JS) { raw ->
            val text = BrowserTab.decodeJsString(raw)
            val rate = try { JSONObject(text).optDouble("rate", Double.NaN) } catch (_: Exception) { Double.NaN }
            tab.activity.runOnUiThread {
                callback(if (rate.isFinite() && rate > 0.0) rate.toFloat() else null)
            }
        }
    }

    override fun restoreSpeed() {
        tab.evaluate(VideoGestureScripts.REVERT_SPEED_JS)
    }
}

internal fun videoGestureUrlAllowsVolumeBrightness(url: String): Boolean {
    if (url.isEmpty()) return true
    return listOf("youku.com", "youtube.com", "douyin.com", "gaze.run").none { url.contains(it) }
}

internal fun videoGestureUrlAllowsSeekSpeed(url: String): Boolean {
    if (url.isEmpty()) return true
    return listOf("youku.com", "youtube.com", "v.qq.com", "film.qq.com", "mgtv.com", "iqiyi.com", "douyin.com")
        .none { url.contains(it) }
}

class AppVideoGestureView(
    context: Context,
    private val store: GestureSettingsStore,
    private val url: () -> String,
    private val control: VideoGestureControl?
) : FrameLayout(context) {

    private companion object {
        const val MODE_OBSERVE = 0
        const val MODE_PASS = 1
        const val MODE_BRIGHTNESS = 2
        const val MODE_VOLUME = 3
        const val MODE_SEEK = 4
        const val MODE_HOLD = 5
        const val MOVE_THRESHOLD = 12f   
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val feedback: TextView
    private val holdRunnable = Runnable { startHold() }

    private var mode = MODE_OBSERVE
    private var consuming = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var seekFraction = 0f
    private var durationMs = 0L
    private var brightness = 1f
    private var volumeFraction = 0f
    private var maxVolume = 15
    private var holdRequested = false
    private var holdSeq = 0
    private var brightnessTouched = false

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        feedback = TextView(context).apply {
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
            background = context.roundBg(0xB3000000.toInt(), context.dp(18))
            visibility = View.GONE
        }
        addView(feedback, LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply { topMargin = context.dp(64) })
    }

    private fun gestureFlagAllowed(flag: Int): Boolean {
        if (!store.videoGesturesEnabled) return false
        if ((store.disabledVideoGestures and flag) != 0) return false
        val u = url()
        return when (flag) {
            AppVideoGesture.SEEK.flag, AppVideoGesture.HOLD.flag -> videoGestureUrlAllowsSeekSpeed(u)
            else -> videoGestureUrlAllowsVolumeBrightness(u)
        }
    }

    private fun showFeedback(text: String) {
        feedback.text = text
        // The real fullscreen video view is added after this TextView by MainActivity; bring
        // the feedback to the top of the child order so it is drawn over the video surface.
        feedback.bringToFront()
        if (feedback.visibility != View.VISIBLE) feedback.visibility = View.VISIBLE
    }

    private fun hideFeedback() {
        if (feedback.visibility != View.GONE) feedback.visibility = View.GONE
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) onGestureDown(ev)
        if (consuming) {
            handleCaptured(ev)
            return true
        }
        return when (action) {
            MotionEvent.ACTION_MOVE -> {
                if (observeMove(ev)) true else super.dispatchTouchEvent(ev)
            }
            MotionEvent.ACTION_UP -> {
                resetObserve()
                super.dispatchTouchEvent(ev)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                resetObserve()
                super.dispatchTouchEvent(ev)
            }
            else -> super.dispatchTouchEvent(ev)
        }
    }

    private fun onGestureDown(ev: MotionEvent) {
        removeCallbacks(holdRunnable)
        if (holdRequested) {
            control?.restoreSpeed()
            holdRequested = false
        }
        hideFeedback()
        consuming = false
        mode = MODE_OBSERVE
        holdSeq++
        downX = ev.x
        downY = ev.y
        lastX = ev.x
        lastY = ev.y
        seekFraction = 0f
        durationMs = 0L
        val edge = context.dp(24f)
        if (!store.videoGesturesEnabled || ev.y < edge || ev.x < edge || ev.x >= width - edge) {
            mode = MODE_PASS
            return
        }
        if (gestureFlagAllowed(AppVideoGesture.HOLD.flag)) {
            postDelayed(holdRunnable, ViewConfiguration.getLongPressTimeout().toLong())
        }
    }

    private fun resetObserve() {
        removeCallbacks(holdRunnable)
        if (holdRequested) {
            control?.restoreSpeed()
            holdRequested = false
        }
        hideFeedback()
        mode = MODE_PASS
    }

    private fun observeMove(ev: MotionEvent): Boolean {
        if (mode != MODE_OBSERVE) return false
        val dx = ev.x - downX
        val dy = ev.y - downY
        val adx = abs(dx)
        val ady = abs(dy)
        if (adx > MOVE_THRESHOLD || ady > MOVE_THRESHOLD) removeCallbacks(holdRunnable)
        if (ady > adx * 1.4f) {
            val flag = when {
                downX < width / 3f -> AppVideoGesture.BRIGHTNESS.flag
                downX > width * 2f / 3f -> AppVideoGesture.VOLUME.flag
                else -> 0
            }
            if (flag != 0 && gestureFlagAllowed(flag)) {
                startCapture(ev, if (flag == AppVideoGesture.BRIGHTNESS.flag) MODE_BRIGHTNESS else MODE_VOLUME)
                return true
            }
        } else if (adx > ady * 3f && gestureFlagAllowed(AppVideoGesture.SEEK.flag)) {
            startCapture(ev, MODE_SEEK)
            return true
        }
        if (adx > MOVE_THRESHOLD || ady > MOVE_THRESHOLD) mode = MODE_PASS
        return false
    }

    private fun startCapture(ev: MotionEvent, newMode: Int) {
        removeCallbacks(holdRunnable)
        mode = newMode
        consuming = true
        lastX = ev.x
        lastY = ev.y
        when (newMode) {
            MODE_SEEK -> {
                seekFraction = 0f
                durationMs = 0L
                control?.queryState { state ->
                    if (mode == MODE_SEEK && state.hasVideo) {
                        durationMs = state.durationMs
                        updateSeekLabel()
                    }
                }
            }
            MODE_BRIGHTNESS -> {
                val attr = (context as? Activity)?.window?.attributes?.screenBrightness ?: -1f
                brightness = if (attr >= 0f) attr else readSystemBrightness()
            }
            MODE_VOLUME -> {
                maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                volumeFraction = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume
            }
        }
                
        sendCancelToChildren(ev)
    }

    private fun handleCaptured(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> updateDrag(ev)
            MotionEvent.ACTION_UP -> finishCaptured(apply = true)
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> finishCaptured(apply = false)
        }
    }

    private fun updateDrag(ev: MotionEvent) {
        val height = height.coerceAtLeast(1)
        when (mode) {
            MODE_BRIGHTNESS -> {
                val dy = lastY - ev.y
                brightness = (brightness + dy * 2f / height).coerceIn(0.01f, 1.0f)
                applyWindowBrightness(brightness)
                showFeedback("亮度 ${(brightness * 100f).roundToInt()}%")
            }
            MODE_VOLUME -> {
                val dy = lastY - ev.y
                volumeFraction = (volumeFraction + dy * 2f / height).coerceIn(0f, 1f)
                val target = (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                } catch (_: Exception) {
                }
                showFeedback("音量 ${(volumeFraction * 100f).roundToInt()}%")
            }
            MODE_SEEK -> {
                seekFraction += (ev.x - lastX) / width.coerceAtLeast(1).toFloat()
                updateSeekLabel()
            }
        }
        lastX = ev.x
        lastY = ev.y
    }

    private fun updateSeekLabel() {
        val durationSec = durationMs / 1000f
        if (durationSec <= 0f) {
            showFeedback(if (seekFraction >= 0f) "快进" else "快退")
            return
        }
        val delta = (seekFraction * min(durationSec, 300f)).toInt()
        val a = abs(delta)
        showFeedback(String.format(Locale.ROOT, "%s%02d:%02d", if (delta >= 0) "+" else "-", a / 60, a % 60))
    }

    private fun finishCaptured(apply: Boolean) {
        val finishedMode = mode
        consuming = false
        removeCallbacks(holdRunnable)
        when (finishedMode) {
            MODE_SEEK -> if (apply && seekFraction != 0f) control?.seekByFraction(seekFraction)
            MODE_HOLD -> {
                control?.restoreSpeed()
                holdRequested = false
            }
        }
        hideFeedback()
        mode = MODE_PASS
    }

    private fun startHold() {
        if (mode != MODE_OBSERVE || consuming) return
        val ctl = control ?: return
        val seq = holdSeq
        holdRequested = true
        ctl.speedUp { rate ->
            if (seq != holdSeq) return@speedUp
            if (rate == null || rate <= 0f) {
                holdRequested = false
                return@speedUp
            }
            if (mode != MODE_OBSERVE) {
                ctl.restoreSpeed()
                holdRequested = false
                return@speedUp
            }
            mode = MODE_HOLD
            consuming = true
            showFeedback(String.format(Locale.ROOT, "%.1fX", rate))
        }
    }

    private fun sendCancelToChildren(ev: MotionEvent) {
        val cancel = MotionEvent.obtain(ev)
        cancel.action = MotionEvent.ACTION_CANCEL
        try {
            super.dispatchTouchEvent(cancel)
        } catch (_: Exception) {
        } finally {
            cancel.recycle()
        }
    }

    private fun readSystemBrightness(): Float {
        val raw = try {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        } catch (_: Exception) {
            128
        }
        return (raw / 255f).coerceIn(0.01f, 1.0f)
    }

    private fun applyWindowBrightness(value: Float) {
        val activity = context as? Activity ?: return
        val attrs = activity.window?.attributes ?: return
        attrs.screenBrightness = value
        activity.window.attributes = attrs
        brightnessTouched = true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(holdRunnable)
        if (holdRequested) {
            control?.restoreSpeed()
            holdRequested = false
        }
        if (brightnessTouched) {
            val activity = context as? Activity
            val attrs = activity?.window?.attributes
            if (attrs != null) {
                attrs.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                activity.window.attributes = attrs
            }
            brightnessTouched = false
        }
        super.onDetachedFromWindow()
    }
}
