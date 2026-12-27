package com.vela.browser.tabs

import android.app.Activity
import android.os.Bundle
import android.os.Parcel
import com.vela.browser.data.TabSnapshot
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicLong

class BrowserTab(
    val activity: Activity,
    val host: BrowserHost,
    val incognito: Boolean,
    private var pending: TabSnapshot? = null
) {
    companion object {
        private val seq = AtomicLong(1)
        fun decodeJsString(raw: String?): String {
            if (raw == null || raw == "null") return ""
            return try {
                val v = JSONTokener(raw).nextValue()
                if (v is String) v else raw
            } catch (_: Exception) { raw }
        }
    }

    val id: Long = seq.getAndIncrement()
    private val history = mutableListOf<HistoryEntry>()
    private var index = 0
    internal val page get() = history.getOrNull(index)?.page
    private val live get() = checkNotNull(page)
    internal val hasPrevious get() = index > 0
    internal val hasNext get() = index < history.lastIndex
    private var stateFile = pending?.stateFile.orEmpty()
    private var dirty = pending == null
    private var lastActive = pending?.lastActive ?: System.currentTimeMillis()
    var destroyed = false
        private set

    // Metadata reads never activate a restored tab.
    val title get() = page?.title ?: pending?.title.orEmpty()
    val url get() = page?.url ?: pending?.url.orEmpty()
    val isHome get() = page?.isHome ?: (url.isEmpty())
    val favicon get() = page?.favicon
    val webView get() = live.webView
    val progress get() = live.progress
    val loading get() = page?.loading == true
    val isErrorPage get() = page?.isErrorPage == true
    val errorUrl get() = live.errorUrl
    val originalUrl get() = live.originalUrl
    val internalPage get() = page?.internalPage == true
    val readerMode get() = page?.readerMode == true
    val editableFocused get() = page?.editableFocused == true
    val injectedStart get() = live.injectedStart
    val injectedEnd get() = live.injectedEnd
    val canGoBack get() = hasPrevious || live.canGoBack
    val canGoForward get() = hasNext || live.canGoForward

    fun updateNavigation() = live.updateNavigation()
    fun applySettings(url: String?) = live.applySettings(url)
    fun applyCookiePolicy() = live.applyCookiePolicy()
    fun applyPrivacyScripts() = live.applyPrivacyScripts()
    fun applyPageCss() = live.applyPageCss()
    fun applyNight() = page?.applyNight()
    fun applyNight(night: Boolean) = live.applyNight(night)
    fun effectiveNight() = live.effectiveNight()
    fun effectiveImages(url: String? = null) = live.effectiveImages(url)
    fun effectiveDesktop() = live.effectiveDesktop()
    fun effectiveUa(url: String) = live.effectiveUa(url)
    fun effectiveAdblock(url: String) = live.effectiveAdblock(url)
    fun evaluate(js: String) = page?.evaluate(js)
    fun evaluate(js: String, callback: (String?) -> Unit) = page?.evaluate(js, callback)
    fun requestPageInfo(callback: (org.json.JSONObject) -> Unit) = live.requestPageInfo(callback)
    fun extractText(callback: (String) -> Unit) = live.extractText(callback)
    fun viewSource() = live.viewSource()
    fun enterReader() = live.enterReader()
    fun showHtml(title: String, url: String, html: String) = live.showHtml(title, url, html)
    fun reload() = live.reload()
    fun stopLoading() = live.stopLoading()
    fun loadUrl(url: String) {
        if (destroyed) return
        changed()
        live.loadUrl(url)
    }

    internal fun changed() { dirty = true }

    private var stoppedInBackground = false

    internal fun pauseNewBackgroundTab() {
        stoppedInBackground = !isHome
        if (stoppedInBackground) stopLoading()
        webView.onPause()
    }

    internal fun activate(store: TabSessionStore, emptyWindow: Boolean = false) {
        if (history.isEmpty()) {
            val saved = pending?.let { store.read(it) }
            if (saved != null) {
                history.addAll(saved.entries)
                index = saved.index
            } else {
                history.add(HistoryEntry(url, title))
            }
            pending = null
        }
        visit()
        if (emptyWindow) live.isHome = false
        if (stoppedInBackground) {
            stoppedInBackground = false
            loadUrl(url)
        }
    }

    private fun visit() {
        lastActive = System.currentTimeMillis()
        val entry = history[index]
        entry.visited = lastActive
        changed()
        if (entry.page == null) {
            val created = BrowserPage(this)
            entry.page = created
            entry.restore(created)
        } else {
            live.applySettings(url)
        }
        live.updateNavigation()
    }

    internal fun leave() {
        val entry = history.getOrNull(index) ?: return
        entry.visited = System.currentTimeMillis()
        lastActive = entry.visited
        changed()
        entry.page?.webView?.onPause()
        trim()
    }

    internal fun resetHome() {
        history.forEach { it.page?.destroy() }
        history.clear()
        index = 0
        history.add(HistoryEntry("", ""))
        visit()
    }

    // Only explicit browser navigation creates a separate WebView history position.
    fun navigate(target: String) {
        if (destroyed) return
        if (!isHome && url.isNotBlank()) {
            discardForward()
            history.add(HistoryEntry(target, ""))
            move(1)
        } else loadUrl(target)
    }

    internal fun discardForward() {
        if (!hasNext) return
        while (hasNext) history.removeAt(history.lastIndex).page?.destroy()
        changed()
    }

    fun goBack() = live.goBack() || move(-1)
    fun goForward() = live.goForward() || move(1)

    private fun move(delta: Int): Boolean {
        if (index + delta !in history.indices) return false
        live.webView.onPause()
        history[index].visited = System.currentTimeMillis()
        index += delta
        visit()
        host.onHistoryChanged(this)
        trim()
        return true
    }

    internal fun trim(pressure: IntRange? = null) {
        val now = System.currentTimeMillis()
        history.forEachIndexed { i, entry ->
            if (entry.page != null && HistoryPolicy.release(i - index, now - entry.visited, pressure)) {
                entry.release()
            }
        }
    }

    internal fun snapshot(store: TabSessionStore, selected: Boolean): TabSnapshot {
        if (dirty && history.isNotEmpty()) {
            if (isHome) {
                stateFile = ""
                dirty = false
            } else {
                val range = HistoryPolicy.savedRange(index, history.lastIndex)
                val saved = SavedHistory(index - range.first, history.slice(range))
                val file = store.write(stateFile, saved)
                stateFile = file.orEmpty()
                dirty = file == null
            }
        }
        return TabSnapshot(url, title, selected, lastActive, stateFile)
    }

    fun destroy() {
        destroyed = true
        history.forEach { it.page?.destroy() }
        history.clear()
        pending = null
    }
}

internal data class SavedHistory(val index: Int, val entries: List<HistoryEntry>)

internal class HistoryEntry(
    var url: String, var title: String,
    var visited: Long = System.currentTimeMillis(),
    var x: Int = 0, var y: Int = 0,
    private var state: ByteArray? = null
) {
    var page: BrowserPage? = null

    fun capture(): ByteArray? {
        val live = page ?: return state
        val view = live.webView
        url = live.url
        title = live.title
        x = view.scrollX
        y = view.scrollY
        if (live.isErrorPage || live.readerMode || live.internalPage) return null
        val parcel = Parcel.obtain()
        return try {
            val bundle = Bundle()
            val item = view.saveState(bundle)?.currentItem ?: return null
            if (item.url != url || url == "about:blank") return null
            parcel.writeBundle(bundle)
            parcel.marshall()
        } catch (_: Exception) { null } finally { parcel.recycle() }
    }

    fun release() {
        state = capture()
        page?.destroy()
        page = null
    }

    fun restore(live: BrowserPage) {
        if (url.isEmpty()) return
        val view = live.webView
        live.isHome = false
        live.url = url
        live.title = title
        val bytes = state
        state = null
        val restored = bytes != null && run {
            live.applySettings(url)
            val parcel = Parcel.obtain()
            try {
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                val bundle = parcel.readBundle(BrowserPage::class.java.classLoader) ?: return@run false
                val current = view.restoreState(bundle)?.currentItem?.url
                current == url && current != "about:blank"
            } catch (_: Exception) { false } finally { parcel.recycle() }
        }
        if (!restored) {
            live.loadUrl(url)
            if (title.isNotBlank()) live.title = title
        }
        if (x != 0 || y != 0) live.restoreScroll(x, y)
    }
}
