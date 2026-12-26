package com.vela.browser.tabs

import com.vela.browser.AppToast
import com.vela.browser.MainActivity

/**
 * Owns the browser tab list and the active tab. UI presentation and chrome updates stay in
 * MainActivity through its internal helpers.
 */
class TabManager(private val activity: MainActivity) {

    private val _tabs = mutableListOf<BrowserTab>()
    val tabs: MutableList<BrowserTab> get() = _tabs
    var current: BrowserTab? = null

    fun newTab(
        url: String? = null,
        incognito: Boolean = activity.prefs.incognito,
        select: Boolean = true
    ): BrowserTab {
        val tab = BrowserTab(activity, activity, incognito)
        tabs.add(tab)
        if (select) selectTab(tab)
        val target = url ?: activity.prefs.homepage.ifBlank { null }
        if (target != null) {
            tab.loadUrl(target)
            if (select && tab === current) activity.showWeb(tab)
        }
        activity.updateTabsBadge()
        activity.updateChrome()
        activity.persistTabs()
        return tab
    }

    fun addTab(tab: BrowserTab, select: Boolean = true) {
        tabs.add(tab)
        if (select) selectTab(tab) else activity.updateTabsBadge()
    }

    fun selectTab(tab: BrowserTab) {
        if (tab.destroyed) return
        activity.privacyPolicy.dismissSiteInfo()
        val old = current
        if (old != null && old !== tab) { try { old.webView.onPause() } catch (_: Exception) { } }
        activity.suggestions.cancelEditingState()
        current = tab
        if (tab.isHome) activity.attachHome(tab) else activity.showWeb(tab)
        try { tab.applyCookiePolicy() } catch (_: Exception) { }
        activity.updateChrome()
        activity.updateTabsBadge()
        // d.A(): every tab selection while more than one tab exists bounces the tab cell.
        if (tabs.size > 1) activity.bounceTabsButton()
    }

    fun closeTab(tab: BrowserTab) {
        activity.privacyPolicy.dismissSiteInfo()
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        val closedUrl = tab.url
        val closedTitle = tab.title
        val closedIncognito = tab.incognito
        val closedHome = tab.isHome
        tabs.removeAt(idx)
        val wasCurrent = tab === current
        if (wasCurrent) current = null
        if (wasCurrent) {
            if (tabs.isEmpty()) {
                newTab(null, incognito = tab.incognito, select = true)
            } else {
                selectTab(tabs[idx.coerceAtMost(tabs.lastIndex)])
            }
        }
        (tab.webView.parent as? android.view.ViewGroup)?.removeView(tab.webView)
        if (tab === current) current = null
        tab.destroy()
        if (tabs.isNotEmpty() && current == null) selectTab(tabs.last())
        activity.updateTabsBadge()
        activity.updateChrome()
        activity.persistTabs()

        val showUndo = activity.getSharedPreferences("vela_settings", android.content.Context.MODE_PRIVATE)
            .getBoolean("undo_close_toast", true)
        if (showUndo && !closedHome && closedUrl.isNotBlank() && !activity.prefs.incognito) {
            showUndoBar(closedUrl, closedTitle, closedIncognito)
        }
    }

    private fun showUndoBar(url: String, title: String, incognito: Boolean) {
        AppToast.show(activity, "已关闭标签页", 3500L, "撤销") {
            newTab(url, incognito = incognito, select = true)
        }
    }

    fun goHome() {
        activity.privacyPolicy.dismissSiteInfo()
        val tab = current ?: return
        if (activity.prefs.homepage.isNotBlank()) {
            if (tab.url == activity.prefs.homepage && !tab.isHome) { tab.reload(); return }
            tab.loadUrl(activity.prefs.homepage)
            activity.showWeb(tab)
            return
        }
        if (tab.isHome) { activity.homeView.refresh(); return }

        tab.isHome = true
        tab.isErrorPage = false
        tab.readerMode = false
        tab.internalPage = false
        tab.url = ""
        tab.title = ""
        tab.progress = 0
        tab.loading = false
        try { tab.webView.stopLoading(); tab.webView.loadUrl("about:blank") } catch (_: Exception) { }
        activity.attachHome(tab)
        activity.updateChrome()
        activity.updateTabsBadge()
    }

    fun onNewWindowTab(source: BrowserTab): BrowserTab {
        val tab = BrowserTab(activity, activity, source.incognito || activity.prefs.incognito)
        tab.isHome = false
        tabs.add(tab)
        selectTab(tab)
        activity.updateTabsBadge()
        return tab
    }

    fun switchTabBy(delta: Int) {
        if (tabs.size <= 1) return
        val index = tabs.indexOf(current)
        if (index < 0) return
        val next = ((index + delta) % tabs.size + tabs.size) % tabs.size
        selectTab(tabs[next])
    }

    fun reorderTabs(order: List<BrowserTab>) {
        tabs.clear()
        tabs.addAll(order)
        activity.persistTabs()
        activity.updateTabsBadge()
        if (current != null) activity.updateChrome()
    }

    /** Destroys every tab and detaches its WebView; callers decide what to open next. */
    fun destroyAllTabs() {
        val old = tabs.toList()
        tabs.clear()
        current = null
        activity.browserContainer.removeAllViews()
        for (t in old) t.destroy()
    }

    fun closeAllTabs() {
        if (tabs.isEmpty()) return
        val incog = activity.prefs.incognito || tabs.first().incognito
        destroyAllTabs()
        newTab(null, incognito = incog, select = true)
        activity.updateTabsBadge()
        activity.updateChrome()
        activity.persistTabs()
    }

    fun closeOtherTabs(tab: BrowserTab) {
        for (t in tabs.toList()) {
            if (t !== tab) {
                (t.webView.parent as? android.view.ViewGroup)?.removeView(t.webView)
                t.destroy()
            }
        }
        tabs.clear()
        tabs.add(tab)
        selectTab(tab)
        activity.updateTabsBadge()
        activity.persistTabs()
    }

    fun hasTab(tab: BrowserTab): Boolean = tabs.any { it === tab }
}
