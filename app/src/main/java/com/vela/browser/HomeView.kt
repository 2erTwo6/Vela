package com.vela.browser

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

@SuppressLint("SetJavaScriptEnabled")
class HomeView(
    private val host: MainActivity,
    private val onSearch: (String) -> Unit,
    private val onOpenSearch: () -> Unit,
    private val onOpenUrl: (String) -> Unit,
    private val onBookmarks: () -> Unit,
    private val onInternalUrl: (String) -> Unit,
    private val onLongPressFavorite: (String) -> Unit
) : WebView(host) {
    private var loadedDark: Boolean? = null
    var lastContentHeight: Int = 0
        private set

    init {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            databaseEnabled = false
            loadsImagesAutomatically = true
            allowFileAccess = true
            allowContentAccess = false
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = true
        }
        overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isVerticalScrollBarEnabled = false
        setBackgroundColor(host.palette().bg)
        addJavascriptInterface(HomeBridge(), "VelaHome")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return route(request?.url?.toString() ?: return true)
            }

            @Deprecated("deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                return route(url ?: return true)
            }

            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                isStale = true
                // Keep the activity alive if the WebView renderer is killed by the system.
                // Do NOT reload the same WebView: once its renderer is gone the instance is
                // unusable and reloading only triggers another crash loop. The chrome/menus stay
                // fully interactive; a fresh process (or a tab reload) gets a new renderer.
                return true
            }
        }
    }

    private fun route(raw: String): Boolean {
        val uri = Uri.parse(raw)
        val scheme = uri.scheme?.lowercase() ?: ""
        if (scheme == "vela") {
            val hostPart = uri.host?.lowercase() ?: ""
            if (hostPart == "search") {
                val q = uri.getQueryParameter("q")
                if (!q.isNullOrBlank()) onSearch(q) else onOpenSearch()
            } else if (hostPart == "bookmarks") {
                onBookmarks()
            } else {
                onInternalUrl(raw)
            }
            return true
        }
        if (scheme == "http" || scheme == "https") {
            onOpenUrl(raw)
            return true
        }
        if (scheme == "javascript") return false
        onInternalUrl(raw)
        return true
    }

    /** Rebuilds the page HTML (favorites / theme may have changed). */
    fun refresh(force: Boolean = false) {
        val dark = host.palette().dark
        loadedDark = dark
        isStale = false
        setBackgroundColor(host.palette().bg)
        val html = VelaHomePage.build(host, host.library, host.prefs, dark)
        try {
                        
            java.io.File(host.filesDir, "homepage_light.css").writeText(VelaHomePage.css(host, false))
            java.io.File(host.filesDir, "homepage_night.css").writeText(VelaHomePage.css(host, true))
            val page = java.io.File(host.filesDir, "homepage.html")
            page.writeText(html)
            loadUrl("file://" + page.absolutePath)
        } catch (_: Exception) {
            loadDataWithBaseURL("file://" + host.filesDir.absolutePath + "/", html, "text/html", "utf-8", null)
        }
    }

    fun markStale() { isStale = true }
    private var isStale = true

    private inner class HomeBridge {
        @JavascriptInterface
        fun onOpenSearch() {
            // Must call HomeView's callback, not this bridge method recursively: the unqualified
            // onOpenSearch() resolves to HomeBridge.onOpenSearch and reposted itself forever.
            post { this@HomeView.onOpenSearch.invoke() }
        }

        @JavascriptInterface
        fun onSearch(q: String?) {
            val query = q?.trim().orEmpty()
            if (query.isNotEmpty()) post { this@HomeView.onSearch(query) }
        }

        @JavascriptInterface
        fun onLongPress(url: String?) {
            if (url.isNullOrBlank()) return
            post { onLongPressFavorite(url) }
        }
    }
}
