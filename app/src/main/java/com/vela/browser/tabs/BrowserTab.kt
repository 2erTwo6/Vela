package com.vela.browser.tabs

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.InetAddresses
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.webkit.JsResult
import android.webkit.SslErrorHandler as AndroidSslErrorHandler
import android.net.http.SslError
import com.vela.browser.*
import com.vela.browser.data.AdBlocker
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.Library
import com.vela.browser.data.Net
import com.vela.browser.data.Prefs
import com.vela.browser.data.PrivacySettingsStore
import com.vela.browser.data.ScriptStore
import com.vela.browser.data.SiteProfile
import com.vela.browser.data.UrlTools
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.Collections
import com.vela.browser.tabs.BrowserTab.Companion.decodeJsString

data class UaPreset(val id: Int, val name: String, val ua: String)

object UaPresets {
    const val DEFAULT = 0
    const val WINDOWS_CHROME_ID = 3
    val LIST = listOf(
        UaPreset(0, "默认", ""),
        UaPreset(1, "Android (手机)", "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"),
        UaPreset(2, "Android (平板)", "Mozilla/5.0 (Linux; Android 8.1.0; SM-T837A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Safari/537.36"),
        UaPreset(3, "Windows (Chrome)", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Safari/537.36"),
        UaPreset(4, "Windows (IE 11)", "Mozilla/5.0 (Windows NT 10.0; Trident/7.0; rv:11.0) like Gecko"),
        UaPreset(5, "macOS", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Safari/537.36"),
        UaPreset(6, "iPhone", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1"),
        UaPreset(7, "iPad", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Safari/605.1.15"),
        UaPreset(8, "Symbian", "Mozilla/5.0 (Symbian/3; Series60/5.2 NokiaN8-00/012.002; Profile/MIDP-2.1 Configuration/CLDC-1.1) AppleWebKit/533.4 (KHTML, like Gecko) NokiaBrowser/7.3.0 Mobile Safari/533.4 3gpp-gba")
    )
    fun byId(id: Int): UaPreset = LIST.firstOrNull { it.id == id } ?: LIST[0]
}

/** Implemented by MainActivity so tabs can talk back to the shell. */
interface BrowserHost {
    val prefs: Prefs
    val library: Library
    val adblock: AdBlocker
    val scripts: ScriptStore
    val downloads: DownloadStore
    val userscripts: UserscriptEngine

    fun onNewWindowTab(source: BrowserTab): BrowserTab
    fun onHistoryChanged(tab: BrowserTab)
    fun onTabUpdated(tab: BrowserTab)
    fun onPageStarted(tab: BrowserTab, url: String)
    fun onPageFinished(tab: BrowserTab, url: String)
    fun onRequestCloseTab(tab: BrowserTab)
    fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onHideCustomView()
    fun onDownloadRequest(tab: BrowserTab, url: String, userAgent: String, disposition: String?, mime: String?, length: Long)
    fun onBlobDownload(tab: BrowserTab, mime: String, base64: String, name: String)
    fun onInstallScript(url: String)
    fun onInternalUrl(tab: BrowserTab, url: String): Boolean
    fun onFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams)
    fun onPermissionRequest(tab: BrowserTab, request: PermissionRequest)
    fun requestLocalNetwork(tab: BrowserTab, onResult: (Boolean) -> Unit)
    fun onFindResult(tab: BrowserTab, active: Int, matches: Int)
    fun onRetry(tab: BrowserTab)
    fun onOpenTabFromJs(url: String)
    fun onShowSource(source: String)
    fun onPageInfo(json: JSONObject)
    fun onLongPress(tab: BrowserTab): Boolean
}

class BrowserWebView(context: Activity) : WebView(context) {
    var owner: BrowserTab? = null
    var swipeGesture: WebSwipeGesture? = null

    /** Per-site layout zoom, applied by [BrowserPage] through the page viewport. */
    var layoutZoom = 100

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) owner?.changed()
        val gesture = swipeGesture
        if (gesture != null && gesture.onWebTouch(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        swipeGesture?.draw(canvas)
    }

    /**
     * Lets WebSwipeGesture cancel the WebView's in-flight normal touch handling (tap/long-press/
     * scroll) once it has taken ownership of a horizontal drag, without re-entering our override.
     */
    fun cancelNormalTouch(ev: MotionEvent) {
        val cancel = MotionEvent.obtain(ev)
        cancel.action = MotionEvent.ACTION_CANCEL
        try {
            super.dispatchTouchEvent(cancel)
        } catch (_: Exception) {
        } finally {
            cancel.recycle()
        }
    }
}

internal class BrowserPage(private val tab: BrowserTab) {
    private val activity = tab.activity
    private val host = tab.host
    private val incognito = tab.incognito
    private val active get() = !destroyed && tab.page === this
    val webView: BrowserWebView = BrowserWebView(activity)
    val translation = com.vela.browser.PageTranslation(webView)
    var title: String = ""
    @Volatile var url: String = ""
        set(value) {
            if (favicon != null && SiteIcons.origin(field) != SiteIcons.origin(value)) favicon = null
            field = value
        }
    var favicon: Bitmap? = null
    var progress: Int = 100
    var loading: Boolean = false
    var isHome: Boolean = true
    var isErrorPage: Boolean = false
    var errorUrl: String = ""
    var readerMode: Boolean = false
    var originalUrl: String = ""
    var internalPage: Boolean = false
    var suppressedStart: Boolean = false
    var destroyed: Boolean = false
    /** True while an editable element (input/textarea/contenteditable) owns page focus. */
    var editableFocused: Boolean = false
    var canGoBack: Boolean = false
    var canGoForward: Boolean = false
    @Volatile var media = MediaSniffer()
        private set
    var onMediaChanged: (() -> Unit)? = null
    private val mediaPending = java.util.concurrent.atomic.AtomicBoolean()
    private val notifyMedia = Runnable {
        mediaPending.set(false)
        if (active && media.hasMedia()) {
            if (privacy.autoShowSniffer) host.onTabUpdated(tab)
            onMediaChanged?.invoke()
        }
    }

    private fun mediaChanged() {
        if (mediaPending.compareAndSet(false, true)) handler.postDelayed(notifyMedia, 120)
    }

    fun restartCapture() {
        media = MediaSniffer()
        scanMedia(baseline = true)
        host.onTabUpdated(tab)
    }

    fun scanMedia(baseline: Boolean = false) {
        if (!active || isHome || internalPage || isErrorPage || readerMode || !webView.settings.javaScriptEnabled) return
        val current = media
        evaluate(PageScripts.MEDIA_JS) { raw ->
            if (current !== media || raw == null) return@evaluate
            val rows = try { JSONArray(raw) } catch (_: Exception) { return@evaluate }
            val found = mutableListOf<MediaItem>()
            for (i in 0 until minOf(rows.length(), 400)) {
                val row = rows.optJSONArray(i) ?: continue
                val kind = if (row.optBoolean(0)) MediaKind.VIDEO else MediaKind.IMAGE
                found += MediaItem(row.optString(1).substringBefore('#'), kind,
                    row.optInt(2), row.optInt(3), row.optInt(4), row.optBoolean(5),
                    row.optLong(6), row.optInt(7, -1))
            }
            if (current.merge(found, baseline)) mediaChanged()
        }
    }

    val consoleLogs: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())
    val injectedStart: MutableSet<Long> = mutableSetOf()
    val injectedEnd: MutableSet<Long> = mutableSetOf()

    private val handler = Handler(Looper.getMainLooper())
    private val defaultUa: String = WebSettings.getDefaultUserAgent(activity)
    /** DNT / GPC / cookies / debug / WebRTC / force zoom — see PrivacySettingsStore. */
    private val privacy: PrivacySettingsStore = PrivacySettingsStore(activity)

    init {
        webView.owner = tab
        webView.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            // Keep the effective viewport width in sync after rotation or split-screen resizes.
            if (right - left != oldRight - oldLeft && !isHome) applyLayoutZoomViewport()
        }
        webView.setOnScrollChangeListener { _, x, y, _, _ ->
            tab.changed()
            pendingScroll?.let {
                val threshold = 16 * activity.resources.displayMetrics.density
                if (kotlin.math.abs(x) >= threshold || kotlin.math.abs(y) >= threshold) {
                    handler.removeCallbacks(it)
                    pendingScroll = null
                }
            }
        }
        webView.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        webView.apply {
            settings.apply {
                javaScriptEnabled = true
                // The shared WebView data directory is also used by normal tabs, so
                // incognito must not read or write the normal-mode DOM storage.
                domStorageEnabled = !this@BrowserPage.incognito
                databaseEnabled = !this@BrowserPage.incognito
                loadsImagesAutomatically = true
                blockNetworkImage = false
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
                allowFileAccess = true
                allowContentAccess = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                mediaPlaybackRequiresUserGesture = true
                cacheMode = WebSettings.LOAD_DEFAULT
                setGeolocationEnabled(true)
                textZoom = 100
            }
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setBackgroundColor(android.graphics.Color.WHITE)
            addJavascriptInterface(VelaBridge(), "Vela")
            addJavascriptInterface(GmBridge(), "VelaGM")
            addJavascriptInterface(BlobBridge(), "VelaBlob")
            webViewClient = Client()
            webChromeClient = Chrome()
            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, contentLength ->
                host.onDownloadRequest(tab, downloadUrl, userAgent, contentDisposition, mimeType, contentLength)
            }
            setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                if (active) host.onFindResult(tab, activeMatchOrdinal, numberOfMatches)
            }
            setOnLongClickListener { host.onLongPress(tab) }
                        
            swipeGesture = WebSwipeGesture(
                this,
                enabled = { host.prefs.backGesture },
                canGoBack = { canGoBack() || tab.hasPrevious || !tab.isHome },
                canGoForward = { canGoForward() || tab.hasNext },
                onBack = {
                    if (!tab.goBack() && !tab.isHome) host.onRequestCloseTab(tab)
                },
                onForward = { tab.goForward() },
                onTakeOver = { ev -> cancelNormalTouch(ev) }
            )
        }
        applySettings(null)
    }

    fun hostOf(urlHint: String?): String {
        val u = urlHint ?: if (isHome) "" else url
        return UrlTools.host(u)
    }

    fun siteProfile(urlHint: String? = null): SiteProfile? {
        val h = hostOf(urlHint)
        return if (h.isEmpty()) null else host.prefs.site(h)
    }

    private val siteConfigs get() = host.prefs.siteConfigs

    private fun onWifi(): Boolean {
        return try {
            val cm = activity.getSystemService(android.net.ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
        } catch (_: Exception) { false }
    }

    fun effectiveDesktop(urlHint: String? = null): Boolean =
        siteConfigs.effectiveDesktop(hostOf(urlHint))

    fun effectiveNight(urlHint: String? = null): Boolean {
                
        siteConfigs.effectiveNight(hostOf(urlHint))?.let { return it }
        val mode = host.prefs.nightMode
        return mode == 1 || (mode == 2 && activity.isDarkTheme())
    }

    fun effectiveJs(urlHint: String? = null): Boolean =
        siteConfigs.effectiveJs(hostOf(urlHint))

    fun effectiveImages(urlHint: String? = null): Boolean =
        siteConfigs.effectiveImages(hostOf(urlHint), onWifi())

    fun effectiveTextZoom(urlHint: String? = null): Int =
        siteConfigs.effectiveTextZoom(hostOf(urlHint))

    fun effectiveUa(urlHint: String? = null): String =
        siteConfigs.effectiveUa(hostOf(urlHint), defaultUa)

    fun effectiveAdblock(urlHint: String? = null): Boolean =
        siteConfigs.effectiveAdblock(hostOf(urlHint))

    fun applyLayoutZoom(target: String = url) {
        webView.layoutZoom = if (!isErrorPage && !readerMode && !internalPage && UrlTools.isHttp(target)) {
            siteConfigs.effectiveLayoutZoom(UrlTools.host(target))
        } else 100
        applyLayoutZoomViewport()
    }

    /** Applies a slider value without persisting it yet. */
    fun previewLayoutZoom(value: Int) {
        webView.layoutZoom = value
        applyLayoutZoomViewport()
    }

    // Scaling the WebView itself also moves Chromium's separate selection-handle popup windows
    // away from the text. Instead, narrow or widen the CSS viewport and let the page reflow.
    private fun applyLayoutZoomViewport() {
        if (destroyed || webView.width <= 0) return
        val jsEnabled = try { webView.settings.javaScriptEnabled } catch (_: Exception) { false }
        if (!jsEnabled) return
        val density = activity.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val viewWidthCss = (webView.width / density).let { kotlin.math.round(it).toInt() }.coerceAtLeast(1)
        evaluate(PageScripts.layoutZoomJs(webView.layoutZoom, viewWidthCss))
        if (privacy.forceZoom) evaluate(PageScripts.FORCE_ZOOM_JS)
    }

    fun applySettings(urlHint: String? = null) {
        val s = webView.settings
        val js = effectiveJs(urlHint)
        s.javaScriptEnabled = js
        val images = effectiveImages(urlHint)
        s.loadsImagesAutomatically = images
        s.blockNetworkImage = !images
        applyLayoutZoom(urlHint ?: url)
        s.textZoom = effectiveTextZoom(urlHint)
        s.userAgentString = effectiveUa(urlHint)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.setSupportMultipleWindows(true)
        applyCookiePolicy()
    }

    fun applyCookiePolicy() {
        try {
            WebView.setWebContentsDebuggingEnabled(privacy.webDebug)
        } catch (_: Exception) { }
        try {
            val cm = CookieManager.getInstance()
            val enabled = privacy.cookiesEnabled && !incognito
            cm.setAcceptCookie(enabled)
            cm.setAcceptThirdPartyCookies(webView, enabled && privacy.thirdPartyCookies)
        } catch (_: Exception) { }
    }

    fun applyPrivacyScripts() {
        if (destroyed || isHome || isErrorPage || internalPage || readerMode) return
        val jsEnabled = try { webView.settings.javaScriptEnabled } catch (_: Exception) { false }
        if (!jsEnabled) return
        if (privacy.disableWebRtc) evaluate(PageScripts.WEBRTC_DISABLE_JS)
        if (privacy.forceZoom) evaluate(PageScripts.FORCE_ZOOM_JS)
    }

    private var pendingScroll: Runnable? = null

    fun restoreScroll(x: Int, y: Int) {
        val target = url
        pendingScroll = Runnable {
            pendingScroll = null
            if (active && url == target) webView.scrollTo(x, y)
        }
    }

    private fun scheduleScroll() {
        pendingScroll?.let {
            handler.removeCallbacks(it)
            handler.postDelayed(it, 250)
        }
    }

    fun updateNavigation() {
        canGoBack = webView.canGoBack()
        canGoForward = webView.canGoForward()
    }

    private fun needsLocalNetworkPermission(target: String, blocked: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT < 37 || !UrlTools.isHttp(target)) return false
        if (!blocked) {
            // Only inspect literal addresses and mDNS names. Never resolve DNS on the UI thread.
            val name = UrlTools.rawHost(target).trimEnd('.').removeSurrounding("[", "]")
            if (!name.endsWith(".local")) {
                if (!InetAddresses.isNumericAddress(name)) return false
                val ip = InetAddresses.parseNumericAddress(name)
                val uniqueLocal = ip is java.net.Inet6Address && (ip.address[0].toInt() and 0xfe) == 0xfc
                if (!ip.isSiteLocalAddress && !ip.isLinkLocalAddress && !uniqueLocal) return false
            }
        }
        return activity.checkSelfPermission(android.Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
    }

    fun loadUrl(target: String) {
        if (destroyed) return
        readerMode = false
        isErrorPage = false
        internalPage = false
        isHome = false
        suppressedStart = false
        editableFocused = false
        url = target
        title = UrlTools.displayName("", target)
        loading = true
        progress = 0
        injectedStart.clear(); injectedEnd.clear()
        media = MediaSniffer()
        if (active && needsLocalNetworkPermission(target)) {
            host.requestLocalNetwork(tab) { granted ->
                if (!destroyed && url == target && !isErrorPage && !internalPage) {
                    if (granted && active) loadUrl(target)
                    else showErrorPage(target, "ERR", PageScripts.LOCAL_NETWORK_ERROR)
                }
            }
            host.onTabUpdated(tab)
            return
        }
        applySettings(target)
        applyCookiePolicy()
                
        // navigation only (WebView sub-resources are not routed through loadUrl).  The two
        // switches are independent: DNT bit 128, GPC bit 65536 of webflag.
        val headers = HashMap<String, String>()
        if (privacy.doNotTrack) headers["DNT"] = "1"
        if (privacy.gpc) headers["Sec-GPC"] = "1"
        try {
            if (headers.isEmpty()) webView.loadUrl(target) else webView.loadUrl(target, headers)
        } catch (_: Exception) { }
        if (active) host.onTabUpdated(tab)
    }

    /** Load generated HTML (reader, source, internal pages) without touching history/scripts. */
    fun showHtml(newTitle: String, baseUrl: String, html: String, keepReader: Boolean = false) {
        if (destroyed) return
        title = newTitle
        url = baseUrl
        isHome = false
        isErrorPage = false
        internalPage = true
        readerMode = keepReader
        suppressedStart = true
        loading = true
        progress = 0
        webView.layoutZoom = 100
        try { webView.loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null) } catch (_: Exception) { }
        if (active) host.onTabUpdated(tab)
    }

    fun goBack(): Boolean {
        if (webView.canGoBack()) { webView.goBack(); return true }
        return false
    }

    fun goForward(): Boolean {
        if (webView.canGoForward()) { webView.goForward(); return true }
        return false
    }

    fun reload() {
        if (isErrorPage && errorUrl.isNotBlank()) { loadUrl(errorUrl); return }
        if (readerMode && originalUrl.isNotBlank()) { loadUrl(originalUrl); return }
        if (isHome) return
        webView.reload()
    }

    fun stopLoading() {
        webView.stopLoading()
        loading = false
        if (active) host.onTabUpdated(tab)
    }

    fun toggleNight() {
        if (isErrorPage || isHome) return
        applyNight(effectiveNight())
    }

    fun applyNight(night: Boolean = effectiveNight()) {
        if (destroyed || isHome || isErrorPage || internalPage) return
        val js = if (night) PageScripts.nightOnJs() else PageScripts.nightOffJs()
        evaluate(js)
    }

    fun applyPageCss() {
        if (destroyed || isHome) return
        if (!effectiveAdblock(url)) return
        val css = host.adblock.cosmeticCss()
        if (css.isNotBlank()) evaluate(PageScripts.cosmeticCssJs(css))
    }

    fun evaluate(js: String) {
        if (destroyed) return
        try { webView.evaluateJavascript(js, null) } catch (_: Exception) { }
    }

    fun evaluate(js: String, callback: (String?) -> Unit) {
        if (destroyed) return
        try { webView.evaluateJavascript(js) { raw -> if (active) callback(raw) } } catch (_: Exception) { }
    }

    fun requestPageInfo(callback: (JSONObject) -> Unit) {
        evaluate(PageScripts.PAGE_INFO_JS) { raw ->
            val text = decodeJsString(raw)
            val obj = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            activity.runOnUiThread { callback(obj) }
        }
    }

    fun extractText(callback: (String) -> Unit) {
        evaluate(PageScripts.PAGE_TEXT_JS) { raw ->
            val text = decodeJsString(raw)
            activity.runOnUiThread { callback(text) }
        }
    }

    fun viewSource() {
        evaluate(PageScripts.SOURCE_JS) { raw ->
            val source = decodeJsString(raw)
            activity.runOnUiThread {
                if (source.isBlank()) activity.toast("无法获取页面源码") else host.onShowSource(source)
            }
        }
    }

    fun enterReader() {
        if (isHome || isErrorPage) return
        evaluate(PageScripts.READER_EXTRACT_JS) { raw ->
            val text = decodeJsString(raw)
            val o = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            activity.runOnUiThread {
                val content = o.optString("content")
                if (content.isBlank()) { activity.toast("无法提取文章内容"); return@runOnUiThread }
                val rtitle = o.optString("title").ifBlank { title }
                val byline = o.optString("byline")
                val sourceUrl = o.optString("url").ifBlank { url }
                val html = buildReaderHtml(rtitle, byline, content, sourceUrl, host.prefs.readerFont, activity.isDarkTheme())
                readerMode = true
                originalUrl = url
                showHtml(rtitle, url, html, keepReader = true)
                activity.toast("已进入阅读模式")
            }
        }
    }

    private fun buildReaderHtml(title: String, byline: String, content: String, sourceUrl: String, fontSize: Int, dark: Boolean): String {
        val bg = if (dark) "#121212" else "#faf9f5"
        val fg = if (dark) "#e8e6e3" else "#222222"
        val mute = if (dark) "#9a9aa0" else "#777777"
        val accent = "#00A5F6"
        val escTitle = title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val escByline = byline.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$escTitle</title><style>
html,body{margin:0;padding:0;background:$bg;color:$fg}
body{padding:22px 20px 64px;font-family:Georgia,"Noto Serif SC","Songti SC",serif;font-size:${fontSize}px;line-height:1.85;word-break:break-word}
h1{font-size:${fontSize + 8}px;line-height:1.35;margin:6px 0 10px;font-family:system-ui,-apple-system,sans-serif}
.meta{color:$mute;font-size:13px;font-family:system-ui,sans-serif;margin-bottom:22px;line-height:1.6}
.meta a{color:$accent;text-decoration:none}
article img,video,iframe{max-width:100%;height:auto}
article figure{margin:18px 0}
article pre{white-space:pre-wrap;word-break:break-word;background:rgba(127,127,127,.14);padding:12px;border-radius:8px;font-size:${fontSize - 2}px;line-height:1.55;overflow-x:auto}
article code{font-family:monospace;font-size:0.9em}
article blockquote{border-left:3px solid $accent;margin:14px 0;padding:2px 14px;color:$mute}
article a{color:$accent}
article h2,article h3{font-family:system-ui,-apple-system,sans-serif;line-height:1.4}
hr{border:0;border-top:1px solid rgba(127,127,127,.3);margin:26px 0}
</style></head><body>
<h1>$escTitle</h1>
<div class="meta">${if (escByline.isNotBlank()) "$escByline · " else ""}<a href="$sourceUrl">$sourceUrl</a></div>
<article>$content</article>
</body></html>"""
    }

    private fun handleExternal(raw: String): Boolean {
        try {
            val intent = if (raw.startsWith("intent:")) Intent.parseUri(raw, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(raw))
            if (!raw.startsWith("intent:")) intent.addCategory(Intent.CATEGORY_BROWSABLE)
            activity.startActivity(intent)
        } catch (e: Exception) {
            activity.toast("找不到可以打开此链接的应用")
        }
        return true
    }

    private fun routeUrl(raw: String): Boolean {
        val u = raw.trim()
        if (u.startsWith("vela://", true)) return !active || host.onInternalUrl(tab, u)
        if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
            if (u.substringBefore('?').substringBefore('#').endsWith(".user.js", true)) {
                host.onInstallScript(u)
                return true
            }
            // Links clicked inside reader/source/error pages are handled as full navigations.
            if (readerMode || isErrorPage || internalPage) {
                loadUrl(u)
                return true
            }
            return false
        }
        if (u.startsWith("javascript:", true) || u.startsWith("about:", true) || u.startsWith("data:", true) ||
            u.startsWith("blob:", true) || u.startsWith("file:", true) || u.startsWith("content:", true)) return false
                
        return when (host.prefs.siteConfigs.effectiveOpenApp(hostOf(url))) {
            2 -> { activity.toast("已禁止此网站打开应用"); true }
            3 -> {
                activity.appAlert(
                    title = "打开应用",
                    message = "允许 ${hostOf(url)} 打开外部应用吗？\n$u",
                    positive = "允许", negative = "禁止",
                    onPositive = { handleExternal(u) }
                )
                true
            }
            else -> handleExternal(u)
        }
    }

    private fun showErrorPage(failedUrl: String, code: String, description: String) {
        isErrorPage = true
        errorUrl = failedUrl
        loading = false
        progress = 100
        url = failedUrl
        title = "网页加载失败"
        internalPage = false
        suppressedStart = true
        val html = PageScripts.errorPageHtml(failedUrl, code, description, activity.isDarkTheme())
        webView.layoutZoom = 100
        try { webView.loadDataWithBaseURL(failedUrl, html, "text/html", "utf-8", null) } catch (_: Exception) { }
        if (active) host.onTabUpdated(tab)
    }

    inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val u = request?.url?.toString() ?: return false
            if (u.startsWith("vela://error/")) {
                if (active && isErrorPage && request.isForMainFrame && request.hasGesture()) {
                    when (u) {
                        "vela://error/retry" -> host.onRetry(tab)
                        "vela://error/mines" -> activity.showGame(MiniGame.MINES)
                        "vela://error/merge" -> activity.showGame(MiniGame.MERGE)
                    }
                }
                return true
            }
            val http = u.startsWith("http://", true) || u.startsWith("https://", true)
            // routeUrl can promote links in generated pages to full navigations.
            if (http && !request.isForMainFrame) return false
            if (active && http && request.hasGesture() &&
                !u.substringBefore('?').substringBefore('#').endsWith(".user.js", true)) {
                tab.discardForward()
            }
            if (http && !request.hasGesture()) {
                val from = UrlTools.host(url)
                val to = UrlTools.host(u)
                if (to.isNotEmpty() && to != from && from.isNotEmpty() &&
                    host.prefs.siteConfigs.effectiveRedirectAsk(hostOf(url))) {
                                        
                    // (redirect-driven) cross-origin navigations need the confirmation.
                    activity.appAlert(
                        title = "页面重定向",
                        message = "即将重定向到其他网站：$to\n是否继续访问？",
                        positive = "继续", negative = "取消",
                        onPositive = { loadUrl(u) }
                    )
                    return true
                }
            }
            if (routeUrl(u)) return true
            if (active && http && request.method == "GET" && needsLocalNetworkPermission(u)) {
                loadUrl(u)
                return true
            }
            return false
        }

        @Deprecated("deprecated in Java")
        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
            return routeUrl(url ?: return false)
        }

        override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
            if (destroyed || pageUrl == null) return
            translation.reset()
            if (internalPage || readerMode || isErrorPage) return
            if (pageUrl == "about:blank") return
            readerMode = false
            isErrorPage = false
            isHome = false
            internalPage = false
            url = pageUrl
            loading = true
            progress = 0
            injectedStart.clear(); injectedEnd.clear()
            media = MediaSniffer()
            applySettings(pageUrl)
            applyCookiePolicy()
            editableFocused = false
            tab.changed()
            if (!active) return
            host.onPageStarted(tab, pageUrl)
            applyPrivacyScripts()
            host.userscripts.inject(tab, pageUrl, "start")
        }

        override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
            loading = false
            progress = 100
            if (active) host.onTabUpdated(tab)
            return true
        }

        override fun onPageCommitVisible(view: WebView?, pageUrl: String?) {
            if (!active || isHome || isErrorPage || readerMode || internalPage) return
            scheduleScroll()
            applyPageCss()
            applyNight()
            applyLayoutZoomViewport()
            applyPrivacyScripts()
            evaluate(PageScripts.EDITABLE_FOCUS_JS)
            host.userscripts.inject(tab, url, "start")
        }

        override fun onPageFinished(view: WebView?, pageUrl: String?) {
            if (destroyed) return
            loading = false
            progress = 100
            tab.changed()
            if (!active) return
            scheduleScroll()
            if (internalPage) {
                internalPage = false
                updateNavigation()
                host.onTabUpdated(tab)
                host.onPageFinished(tab, url)
                return
            }
            if (isErrorPage) {
                updateNavigation()
                host.onTabUpdated(tab)
                host.onPageFinished(tab, url)
                return
            }
            if (!readerMode && pageUrl != null && !pageUrl.startsWith("data:")) {
                if (!pageUrl.startsWith("about:") && url != pageUrl) {
                    url = pageUrl
                    applyLayoutZoom()
                }
                if (title.isBlank()) title = view?.title ?: UrlTools.displayName("", url)
            }
            updateNavigation()
            if (!readerMode) {
                applyPageCss()
                applyNight()
                applyLayoutZoomViewport()
                applyPrivacyScripts()
                evaluate(PageScripts.EDITABLE_FOCUS_JS)
                if (privacy.autoShowSniffer || onMediaChanged != null) scanMedia()
                host.userscripts.inject(tab, url, "end")
                handler.postDelayed({ if (active && !isHome) host.userscripts.inject(tab, url, "idle") }, 450)
                if (!incognito) host.library.addHistory(title, url)
            }
            host.onTabUpdated(tab)
            host.onPageFinished(tab, url)
        }

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val req = request ?: return null
            val reqUrl = req.url?.toString() ?: return null
            val current = media
            if (req.isForMainFrame) return null
                        
            if (host.adblock.shouldBlock(reqUrl, url)) {
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            if (req.method == "GET" && current.inspect(reqUrl, req.requestHeaders)) mediaChanged()
            return null
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            if (request?.isForMainFrame == true && !destroyed) {
                val u = request.url?.toString() ?: url
                if (u.startsWith("chrome-error")) return
                val description = error?.description?.toString() ?: "网络错误"
                showErrorPage(u, "ERR", description)
                // A regular hostname may resolve to a LAN address. Only retry safe main-frame loads.
                if (active && request.method == "GET" && PageScripts.LOCAL_NETWORK_ERROR in description &&
                    needsLocalNetworkPermission(u, blocked = true)) {
                    host.requestLocalNetwork(tab) { granted ->
                        if (granted && active && isErrorPage && errorUrl == u) reload()
                    }
                }
            }
        }

        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
            if (request?.isForMainFrame == true && errorResponse != null && errorResponse.statusCode >= 500 && !destroyed) {
                val u = request.url?.toString() ?: url
                showErrorPage(u, "HTTP ${errorResponse.statusCode}", errorResponse.reasonPhrase ?: "服务器错误")
            }
        }

        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
            if (destroyed || handler == null) return

            val errMask = PrivacySettingsStore.sslErrorMask(error)
            if (errMask != 0) {
                val ignored = try { PrivacySettingsStore(activity).ignoredSslMask } catch (_: Exception) { 0 }
                if ((ignored and errMask) == errMask) {
                    handler.proceed()
                    return
                }
            }
            val msg = when (error?.primaryError) {
                SslError.SSL_EXPIRED -> "证书已过期"
                SslError.SSL_IDMISMATCH -> "证书域名与网站域名不匹配"
                SslError.SSL_NOTYETVALID -> "证书尚未生效"
                SslError.SSL_UNTRUSTED -> "证书不受信任"
                SslError.SSL_DATE_INVALID -> "证书日期无效"
                else -> "证书无效"
            }
            activity.appAlert(
                title = "SSL 证书错误",
                message = "$msg\n\n${error?.url ?: ""}\n\n忽略证书警告可能使连接不安全，是否继续访问？",
                positive = "继续访问", negative = "取消",
                onPositive = { handler.proceed() },
                onNegative = { handler.cancel() },
                onDismiss = { handler.cancel() }
            )
        }

        override fun onFormResubmission(view: WebView?, dontResend: android.os.Message?, resend: android.os.Message?) {
            activity.appAlert(
                title = "重新提交表单？",
                message = "此页面需要重新提交数据才能显示。",
                positive = "继续", negative = "取消",
                onPositive = { resend?.sendToTarget() },
                onNegative = { dontResend?.sendToTarget() }
            )
        }

        override fun doUpdateVisitedHistory(view: WebView?, newUrl: String?, isReload: Boolean) {
            if (destroyed || isErrorPage || readerMode || internalPage || isHome) return
            if (!newUrl.isNullOrBlank() && newUrl != "about:blank" && newUrl != url) {
                tab.changed()
                url = newUrl
                applyLayoutZoom()
                if (active) host.onTabUpdated(tab)
            }
            updateNavigation()
        }
    }

    inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            progress = newProgress
            loading = newProgress < 100
            if (active) host.onTabUpdated(tab)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (!title.isNullOrBlank() && !isErrorPage && !readerMode && !internalPage) {
                if (this@BrowserPage.title != title) tab.changed()
                this@BrowserPage.title = title
                if (active) host.onTabUpdated(tab)
            }
        }

        override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
            if (destroyed || isHome || isErrorPage || readerMode || internalPage || icon == null) return
            val page = view?.url ?: return
            if (SiteIcons.origin(page) != SiteIcons.origin(url)) return
            favicon = icon
            if (!incognito) SiteIcons.save(activity, page, icon)
            if (active) host.onTabUpdated(tab)
        }

        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
            if (!active || resultMsg == null) return false
            val open = {
                if (active) {
                    val tab = host.onNewWindowTab(this@BrowserPage.tab)
                    val transport = resultMsg.obj as? WebView.WebViewTransport
                    if (transport != null) {
                        transport.webView = tab.webView
                        resultMsg.sendToTarget()
                    }
                }
            }
                        
            // popups only through this callback; denying = never dispatching resultMsg.
            if (host.prefs.popupAskFirst) {
                activity.appAlert(
                    title = "弹出式窗口",
                    message = "${UrlTools.displayName(title, url)} 想要打开弹出式窗口，是否允许？",
                    positive = "允许", negative = "拒绝",
                    onPositive = { open() }
                )
            } else open()
            return true
        }

        override fun onCloseWindow(window: WebView?) {
            if (active && window === webView) host.onRequestCloseTab(tab)
        }

        override fun onShowFileChooser(webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: FileChooserParams?): Boolean {
            if (filePathCallback == null || fileChooserParams == null) return false
            host.onFileChooser(filePathCallback, fileChooserParams)
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            if (request == null) return
            if (active) host.onPermissionRequest(tab, request) else request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
            if (callback == null) return
            val o = origin ?: return
                        
            when (host.prefs.siteConfigs.effectiveLocation(UrlTools.host(o))) {
                1 -> callback.invoke(o, true, false)
                2 -> callback.invoke(o, false, false)
                else -> activity.appAlert(
                    title = "位置权限",
                    message = "允许 $o 获取你的位置信息吗？",
                    positive = "允许", negative = "拒绝",
                    onPositive = { callback.invoke(o, true, false) },
                    onNegative = { callback.invoke(o, false, false) },
                    onDismiss = { callback.invoke(o, false, false) }
                )
            }
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (!active || view == null) return
            host.onShowCustomView(view, callback ?: return)
        }

        override fun onHideCustomView() {
            if (active) host.onHideCustomView()
        }

        override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
            if (consoleMessage != null && consoleLogs.size < 120) {
                consoleLogs.add("${consoleMessage.messageLevel()} ${consoleMessage.sourceId()}:${consoleMessage.lineNumber()} ${consoleMessage.message()}")
            }
            return true
        }
    }

    inner class VelaBridge {
        /** Reports whether an editable element currently owns the page focus (see PageScripts). */
        @JavascriptInterface
        fun setEditableFocused(value: Boolean) {
            activity.runOnUiThread { if (!destroyed) editableFocused = value }
        }

        @JavascriptInterface
        fun retry() {
            activity.runOnUiThread { if (active) host.onRetry(tab) }
        }

        @JavascriptInterface
        fun openUrl(u: String) {
            activity.runOnUiThread { host.onOpenTabFromJs(u) }
        }

        @JavascriptInterface
        fun toast(message: String) {
            activity.runOnUiThread { activity.toast(message) }
        }

        @JavascriptInterface
        fun copy(text: String) {
            activity.runOnUiThread {
                val cm = activity.getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("Vela", text))
            }
        }
    }

    inner class GmBridge {
        @JavascriptInterface
        fun getValue(scriptId: String, key: String): String? {
            val id = scriptId.toLongOrNull() ?: return null
            return host.scripts.gmRaw(id, key)
        }

        @JavascriptInterface
        fun setValue(scriptId: String, key: String, jsonValue: String) {
            val id = scriptId.toLongOrNull() ?: return
            host.scripts.gmSet(id, key, jsonValue)
        }

        @JavascriptInterface
        fun deleteValue(scriptId: String, key: String) {
            val id = scriptId.toLongOrNull() ?: return
            host.scripts.gmDelete(id, key)
        }

        @JavascriptInterface
        fun listValues(scriptId: String): String {
            val id = scriptId.toLongOrNull() ?: return "[]"
            val a = JSONArray()
            for (k in host.scripts.gmAllRaw(id).keys) a.put(k)
            return a.toString()
        }

        @JavascriptInterface
        fun setClipboard(text: String) {
            activity.runOnUiThread {
                val cm = activity.getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("Vela", text))
            }
        }

        @JavascriptInterface
        fun notify(text: String) {
            activity.runOnUiThread { if (text.isNotBlank()) activity.toast(text) }
        }

        @JavascriptInterface
        fun openUrl(u: String) {
            activity.runOnUiThread { host.onOpenTabFromJs(u) }
        }

        @JavascriptInterface
        fun xhr(reqId: Int, scriptId: String, method: String, url: String, headersJson: String, data: String) {
            Thread {
                val headers = mutableMapOf<String, String>()
                try {
                    val h = JSONObject(headersJson)
                    val it = h.keys()
                    while (it.hasNext()) { val k = it.next(); headers[k] = h.optString(k) }
                } catch (_: Exception) { }
                val body = if (method.uppercase() != "GET" && data.isNotEmpty()) data.toByteArray(Charsets.UTF_8) else null
                val r = Net.request(url, method.uppercase(), headers, body, 20000)
                val status = r?.code ?: 0
                val respHeaders = if (r != null) "Content-Type: ${r.contentType}\r\n" else ""
                val text = r?.body ?: ""
                activity.runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    val js = "window.__velaGmXhrDone && window.__velaGmXhrDone($reqId,$status,${JSONObject.quote("")},${JSONObject.quote(text)},${JSONObject.quote(respHeaders)})"
                    evaluate(js)
                }
            }.start()
        }
    }

    inner class BlobBridge {
        @JavascriptInterface
        fun onBlob(mime: String, base64: String, name: String) {
            activity.runOnUiThread {
                if (base64.isEmpty() || name == "ERROR") activity.toast("无法读取 Blob 数据")
                else host.onBlobDownload(tab, mime, base64, name)
            }
        }
    }

    fun destroy() {
        if (destroyed) return
        translation.reset()
        destroyed = true
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.owner = null
        handler.removeCallbacksAndMessages(null)
        try {
            webView.swipeGesture?.release()
            webView.swipeGesture = null
            webView.stopLoading()
            webView.removeJavascriptInterface("Vela")
            webView.removeJavascriptInterface("VelaGM")
            webView.removeJavascriptInterface("VelaBlob")
            webView.webChromeClient = null
            webView.destroy()
        } catch (_: Exception) { }
    }
}
