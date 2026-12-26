package com.vela.browser.tabs

import com.vela.browser.data.Library
import com.vela.browser.data.TabSnapshot
import com.vela.browser.data.UrlTools

/**
 * Persists and restores the normal-mode tab session. Incognito tabs are never written to disk
 * and an incognito session must not overwrite the saved normal-mode tabs.
 */
class TabSessionStore(private val library: Library) {

    fun snapshots(tabs: List<BrowserTab>): List<TabSnapshot> =
        tabs.filter { !it.incognito && !it.isHome && UrlTools.isHttp(it.url) }
            .map { TabSnapshot(it.url, it.title) }

    /** Restores at most 20 web pages as on a fresh launch. */
    fun restoreSnapshots(): List<TabSnapshot> =
        library.loadTabs().filter { UrlTools.isHttp(it.url) }.take(20)

    /** All saved web pages, used when returning from an incognito session. */
    fun loadSnapshots(): List<TabSnapshot> =
        library.loadTabs().filter { UrlTools.isHttp(it.url) }

    fun persist(tabs: List<BrowserTab>, incognitoSession: Boolean) {
        if (incognitoSession) return
        library.saveTabs(snapshots(tabs))
    }

    fun saveNormalTabs(tabs: List<BrowserTab>) {
        library.saveTabs(snapshots(tabs))
    }
}
