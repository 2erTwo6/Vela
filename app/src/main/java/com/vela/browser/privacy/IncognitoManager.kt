package com.vela.browser.privacy

import android.webkit.CookieManager
import android.webkit.WebView
import com.vela.browser.*
import com.vela.browser.data.TabSnapshot

/**
 * Entering and leaving incognito mode is a session-level operation: normal tabs are saved,
 * incognito tabs are destroyed, and only the shared HTTP cache is dropped on the way in/out.
 * Cookies, WebStorage, form data and HTTP auth credentials belong to normal mode and stay.
 */
class IncognitoManager(private val activity: MainActivity) {

    fun enterIncognito() {
        if (activity.prefs.incognito) return
        // Save the normal-mode session before replacing the tab list.
        activity.tabSessionStore.saveNormalTabs(activity.tabs)
        activity.tabManager.destroyAllTabs()
        activity.prefs.incognito = true
        // Persist normal-mode cookies before entering incognito. The shared WebView cookie
        // jar is kept intact; incognito tabs merely refuse to read or write cookies.
        try { CookieManager.getInstance().flush() } catch (_: Exception) { }
        clearIncognitoCache()
        activity.tabManager.newTab(null, incognito = true, select = true)
        activity.bounceTabsButton()
        activity.toast("已进入隐身模式，不会保存历史、搜索记录和 Cookies")
    }

    fun exitIncognito() {
        if (!activity.prefs.incognito) return
        activity.appAlert(
            "退出隐身浏览",
            "退出后将关闭所有隐身标签页，并清除隐身期间的缓存。",
            positive = "退出",
            negative = "取消",
            onPositive = {
                activity.tabManager.destroyAllTabs()
                activity.prefs.incognito = false
                clearIncognitoCache()
                val snaps: List<TabSnapshot> = activity.tabSessionStore.loadSnapshots()
                if (snaps.isEmpty()) {
                    activity.tabManager.newTab(null, incognito = false, select = true)
                } else {
                    for (sn in snaps) activity.tabManager.newTab(sn.url, incognito = false, select = false)
                    activity.tabManager.selectTab(activity.tabs[0])
                }
                activity.toast("已退出隐身模式")
            }
        )
    }

    /**
     * Drops only the shared HTTP cache. Incognito tabs neither send nor store cookies, and
     * have DOM storage disabled in BrowserTab.
     */
    fun clearIncognitoCache() {
        try {
            // A bare WebView keeps the default WebViewClient (which would abort the process
            // if the shared renderer died), so install a safe client and destroy it at once.
            val wv = WebView(activity).apply {
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean = true
                }
            }
            wv.clearCache(true)
            wv.destroy()
        } catch (_: Exception) { }
    }
}
