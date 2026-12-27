package com.vela.browser

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.Library
import com.vela.browser.data.VelaDatabase
import java.lang.ref.WeakReference

class VelaApp : Application(), Application.ActivityLifecycleCallbacks {
    private val database by lazy { VelaDatabase(this) }
    val library by lazy { Library(this, database) }
    val downloads by lazy { DownloadStore(this, database) }

    private var started = 0
    private var browser = WeakReference<MainActivity>(null)

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(this)
    }

    // WebView timers are process-wide. Opening another Vela activity stays in foreground.
    override fun onActivityStarted(activity: Activity) {
        if (activity is MainActivity) browser = WeakReference(activity)
        if (started++ == 0) browser.get()?.setTimersPaused(false)
    }

    override fun onActivityStopped(activity: Activity) {
        if (--started == 0 && !activity.isChangingConfigurations) browser.get()?.setTimersPaused(true)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        if (browser.get() === activity) browser.clear()
    }
}
