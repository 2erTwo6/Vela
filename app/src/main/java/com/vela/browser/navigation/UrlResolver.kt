package com.vela.browser.navigation

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import com.vela.browser.LibraryActivity
import com.vela.browser.MainActivity
import com.vela.browser.ScriptsActivity
import com.vela.browser.SettingsActivity
import com.vela.browser.data.SearchEngine
import com.vela.browser.data.SearchEngines
import com.vela.browser.data.UrlTools
import com.vela.browser.tabs.BrowserTab

/**
 * Resolves user input / external intents to URLs and opens them in the right tab. Also owns
 * the small set of internal `vela://` routes and library/settings intents.
 */
class UrlResolver(private val activity: MainActivity) {

    fun searchEngineForHome(): SearchEngine = currentSearchEngine()

    fun currentSearchEngine(): SearchEngine {
        if (activity.prefs.searchEngine == "custom" && activity.prefs.customSearch.isNotBlank()) {
            return SearchEngine("custom", "自定义", activity.prefs.customSearch)
        }
        return SearchEngines.byId(activity.prefs.searchEngine)
    }

    private fun addSearchHistory(q: String) {
        if (activity.prefs.incognito || activity.current?.incognito == true) return
        val text = q.trim(); if (text.isEmpty()) return
        val list = activity.prefs.searchHistory.toMutableList()
        list.remove(text); list.add(0, text)
        activity.prefs.searchHistory = list
    }

    fun openInput(input: String, engineOverride: SearchEngine? = null) {
        val tab = activity.current ?: return
        val text = input.trim()
        if (text.isEmpty()) return
        val engine = engineOverride ?: currentSearchEngine()
        val resolved = UrlTools.resolveInput(text, engine)
        if (resolved.isEmpty()) return
        if (resolved.startsWith("vela://", true)) { routeInternalUrl(tab, resolved); return }
        if (!UrlTools.looksLikeUrl(text) && !text.startsWith("vela://", true)) addSearchHistory(text)
        tab.loadUrl(resolved)
        if (tab === activity.current) activity.showWeb(tab)
        activity.updateChrome()
    }

    /** External VIEW/SEND/WEB_SEARCH intents open a new tab unless the current tab is the home page. */
    fun openFromIntent(input: String) {
        val tab = activity.current
        if (tab == null || tab.isHome) { openInput(input); return }
        val resolved = UrlTools.resolveInput(input.trim(), currentSearchEngine())
        if (resolved.isEmpty()) return
        if (resolved.startsWith("vela://", true)) { routeInternalUrl(tab, resolved); return }
        if (!UrlTools.looksLikeUrl(input) && !input.startsWith("vela://", true)) addSearchHistory(input)
        activity.tabManager.newTab(resolved)
    }

    fun routeInternalUrl(tab: BrowserTab, url: String): Boolean {
        val lower = url.lowercase()
        when {
            lower.startsWith("vela://home") || lower == "vela://newtab" || lower == "vela://" -> {
                if (tab === activity.current) activity.tabManager.goHome()
                else { tab.isHome = true; tab.url = ""; tab.title = "" }
                return true
            }
            lower.startsWith("vela://search") -> {
                val q = Uri.parse(url).getQueryParameter("q")
                if (!q.isNullOrBlank()) openInput(q)
                else if (tab.isHome) activity.suggestions.openUrlInput("", selectAll = false)
                else { activity.tabManager.newTab(null); activity.suggestions.openUrlInput("", selectAll = false) }
                return true
            }
            lower.startsWith("vela://bookmarks") -> { openLibrary("bookmarks"); return true }
            lower.startsWith("vela://history") -> { openLibrary("history"); return true }
            lower.startsWith("vela://downloads") -> { openLibrary("downloads"); return true }
            lower.startsWith("vela://settings") -> { activity.startActivity(Intent(activity, SettingsActivity::class.java)); return true }
            lower.startsWith("vela://scripts") -> { activity.startActivity(Intent(activity, ScriptsActivity::class.java)); return true }
            lower.startsWith("vela://exit") -> { activity.finish(); return true }
        }
        return false
    }

    fun openLibrary(mode: String, query: String? = null) {
        val intent = Intent(activity, LibraryActivity::class.java).putExtra("mode", mode)
        if (!query.isNullOrBlank()) intent.putExtra("query", query)
        activity.startActivity(intent)
    }

    fun intentInput(intent: Intent?, firstLaunch: Boolean): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.isNotBlank() }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
                extractUrlOrText(text)
            }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }
            Intent.ACTION_PROCESS_TEXT -> {
                val t = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                t?.takeIf { it.isNotBlank() }
            }
            else -> null
        }
    }

    private fun extractUrlOrText(text: String): String {
        val m = Regex("https?://[^\\s]+").find(text)
        return if (m != null) m.value else text
    }
}
