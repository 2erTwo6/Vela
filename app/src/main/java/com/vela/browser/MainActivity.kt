package com.vela.browser

import android.annotation.SuppressLint
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.app.Activity
import android.app.DownloadManager
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.AdBlocker
import com.vela.browser.data.Bookmark
import com.vela.browser.data.DownloadInfo
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.GestureSettingsStore
import com.vela.browser.data.Library
import com.vela.browser.data.Prefs
import com.vela.browser.data.PrivacySettingsStore
import com.vela.browser.data.ScriptStore
import com.vela.browser.data.SearchEngine
import com.vela.browser.data.SearchEngines
import com.vela.browser.data.SiteConfig
import com.vela.browser.data.Suggestions
import com.vela.browser.data.TabSnapshot
import com.vela.browser.data.UrlTools
import com.vela.browser.data.bytesText
import org.json.JSONObject
import java.util.Locale

class MainActivity : Activity(), BrowserHost {
    override lateinit var prefs: Prefs
    override lateinit var library: Library
    override lateinit var adblock: AdBlocker
    override lateinit var scripts: ScriptStore
    override lateinit var downloads: DownloadStore
    override lateinit var userscripts: UserscriptEngine
    private lateinit var gestureSettings: GestureSettingsStore

    private lateinit var root: FrameLayout
    private lateinit var mainColumn: LinearLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var browserContainer: FrameLayout
    private lateinit var homeView: HomeView
    private lateinit var topBar: LinearLayout
    private lateinit var addressRow: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var urlView: TextView
    private lateinit var securityIcon: ImageView
    private lateinit var resourceButton: ImageView
    private lateinit var reloadButton: ImageView
    private lateinit var progressBar: ProgressBar
    private lateinit var urlOverlay: UrlInputOverlay
    private lateinit var bottomBar: AppBottomBar
    private lateinit var tabsButton: FrameLayout
    private lateinit var backIcon: ImageView
    private lateinit var forwardIcon: ImageView
    private lateinit var homeIcon: ImageView
    private lateinit var tabsIcon: ImageView
    private lateinit var menuIcon: ImageView
    private lateinit var tabCountBadge: TextView
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView
    private lateinit var ttsBar: LinearLayout
    private lateinit var videoContainer: FrameLayout
    private var tabsOverlay: View? = null
    private var tabsPanel: View? = null
    private var tabsPanelController: AppTabsPanel? = null
    private var tabsPanelAtTop = false
    private var siteInfoOverlay: View? = null
    private var siteInfoPanel: View? = null
    private var tabPreview: AppTabPreviewPill? = null
    private var tabDragActive = false
    private var tabDragX = 0f
    private var tabDragDirection = 0
    private var barSpringAnimator: ObjectAnimator? = null
    private var tabBounceAnimator: ObjectAnimator? = null

    val tabs = mutableListOf<BrowserTab>()
    var current: BrowserTab? = null
    private var editing = false
    private var findVisible = false
    private var lastDark = false
    private var lastBackPress = 0L
    private var ttsController: TtsController? = null
    private var videoView: View? = null
    private var videoGestureView: AppVideoGestureView? = null
    private var videoCallback: WebChromeClient.CustomViewCallback? = null
    private var volumeKeyHandled = false
    private var volumeScrollAnimator: ObjectAnimator? = null

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermission: PermissionRequest? = null
    private var pendingDownloadAction: (() -> Unit)? = null
    private var backCallback: Any? = null
     
    private var animBackCallback: android.window.OnBackInvokedCallback? = null
    private val privacy: PrivacySettingsStore by lazy { PrivacySettingsStore(this) }
    private var inputEngine: SearchEngine? = null

    private val ui = Handler(Looper.getMainLooper())
    private var suggestSeq = 0
    private var lastSuggestText = ""
    private var suggestRunnable: Runnable? = null
    private var seenSiteRevision = -1

    companion object {
        private const val REQ_FILE = 101
        private const val REQ_STORAGE = 102
        private const val REQ_MEDIA = 103
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        seenSiteRevision = prefs.siteConfigs.revision()
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
                
        // fragment.  Keep that exact entry order so a fresh install never flashes the homepage.
        if (!prefs.welcomeAgreed) {
            startActivity(Intent(this, WelcomeActivity::class.java))
            finish()
            return
        }
        library = Library(this)
        adblock = AdBlocker(this, prefs)
        scripts = ScriptStore(this)
        downloads = DownloadStore(this)
        gestureSettings = GestureSettingsStore(this)
        userscripts = UserscriptEngine(this, prefs, scripts)
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        applySystemBars()
        lastDark = palette().dark
        buildUi()
        installMainBackHandler()
        ttsController = TtsController(this) { speaking ->
            runOnUiThread {
                if (!isFinishing && ::ttsBar.isInitialized) ttsBar.visibility = if (speaking) View.VISIBLE else View.GONE
            }
        }

        val wasIncognito = prefs.incognito
        prefs.incognito = false
        // The process may have been killed while incognito was active.  Incognito never
        // accepts cookies (see BrowserTab.applyCookiePolicy), so only transient cache has to
        // be dropped here; normal-mode cookies and site storage must stay untouched.
        if (wasIncognito) clearIncognitoCache()

        if (prefs.restoreTabs) {
            val snaps = library.loadTabs().filter { UrlTools.isHttp(it.url) }.take(20)
            for (s in snaps) newTab(s.url, incognito = false, select = false)
        }
        if (tabs.isEmpty()) newTab(null, incognito = false, select = true) else selectTab(tabs[0])
        val launchInput = intentInput(intent, true)
        if (launchInput != null) openFromIntent(launchInput)
        applyToolbarPosition()
        applyConfiguredOrientation()
        if (prefs.fullscreen) applySystemBarsVisibility()
    }

    private fun applyConfiguredOrientation() {
        val mode = getSharedPreferences("vela_settings", MODE_PRIVATE).getInt("screen_orientation", 0)
        val target = when (mode) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (requestedOrientation != target) requestedOrientation = target
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val input = intentInput(intent, false) ?: return
        if (videoView != null) onHideCustomView()
        openFromIntent(input)
    }

    override fun onResume() {
        super.onResume()
        if (::root.isInitialized) {
            if (lastDark != palette().dark) { recreate(); return }
            applyConfiguredOrientation()
            applyToolbarPosition()
            // onPause() pauses the current WebView. Resume it when the activity comes back;
            // otherwise the page stops drawing and only the theme background is left on screen.
            current?.let { tab ->
                if (!tab.destroyed) {
                    try { tab.webView.onResume() } catch (_: Exception) { }
                }
            }
            refreshMainBackHandler()
            // A site config changed in SiteConfigActivity/SiteSettingsActivity bumps the store
            // revision: reapply every tab and reload web pages so UA/JS/images/text-size take
                        
            val rev = prefs.siteConfigs.revision()
            val siteChanged = seenSiteRevision >= 0 && rev != seenSiteRevision
            seenSiteRevision = rev
            for (t in tabs) if (!t.destroyed) {
                t.applySettings(if (!t.isHome) t.url else null)
                t.applyCookiePolicy()
                t.applyPrivacyScripts()
                if (siteChanged && !t.isHome && UrlTools.isHttp(t.url)) t.reload()
            }
            current?.let { if (!it.isHome && !it.isErrorPage) { it.applyPageCss(); it.applyNight() } }
            homeView.refresh()
            updateChrome()
            applySystemBarsVisibility()
        }
    }

    override fun onPause() {
        current?.let { if (!it.destroyed) it.webView.onPause() }
        if (::library.isInitialized) persistTabs()
        super.onPause()
    }

    override fun onDestroy() {
        removeMainBackCallbacks()
        ttsController?.shutdown()
        tabPreview?.removeNow()
        tabPreview = null
        barSpringAnimator?.cancel()
        tabBounceAnimator?.cancel()
        dismissSiteInfo(immediate = true)
        dismissTabsOverlay(immediate = true)
        if (isFinishing && prefs.clearOnExit) {
            try {
                library.clearHistory()
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            } catch (_: Exception) { }
        }
        for (t in tabs) t.destroy()
        tabs.clear()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (lastDark != palette().dark) {
            recreate()
            return
        }
        applyToolbarPosition()
        current?.let { if (!it.isHome && !it.isErrorPage) { it.applyPageCss(); it.applyNight() } }
        updateChrome()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
        if (siteInfoOverlay != null) { dismissSiteInfo(); return }
        if (tabsOverlay != null) { dismissTabsOverlay(); return }
        if (editing) { endEditing(); return }
        if (findVisible) { closeFind(); return }
        if (videoView != null) { onHideCustomView(); return }
        if (prefs.fullscreen) { setFullscreenMode(false); return }
        val tab = current
        if (tab != null) {
            tab.updateNavigation()
            if (tab.canGoBack) { tab.goBack(); return }
            if (tabs.size > 1) { closeTab(tab); return }
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPress < 2000) { finish() }
        else { lastBackPress = now; toast("再按一次退出") }
    }

    // =====================================================================================
        
    // in-app back progress animation; the system gesture itself cannot be switched off at
        
    // Vela mirrors that: while the switch is off and the opt-in is active, register an
    // OnBackAnimationCallback that slides the page root with the gesture progress; while the
    // switch is on (or on unsupported devices) keep the plain OnBackInvokedCallback so back is
    // handled immediately with no in-app preview.
    // =====================================================================================
    private fun mainPredictiveBackAnimated(): Boolean =
        Build.VERSION.SDK_INT >= 34 && PrivacySettingsStore.predictiveBackSupported(this) &&
            !privacy.disablePredictiveBack

    private fun installMainBackHandler() {
        if (mainPredictiveBackAnimated()) {
            val cb = object : android.window.OnBackAnimationCallback {
                override fun onBackStarted(backEvent: android.window.BackEvent) {
                    if (::root.isInitialized) {
                        root.animate().cancel()
                        root.translationX = 0f
                    }
                }

                override fun onBackProgressed(backEvent: android.window.BackEvent) {
                    if (!::root.isInitialized) return
                    val p = backEvent.progress.coerceIn(0f, 1f)
                    root.translationX = p * 24f * resources.displayMetrics.density
                }

                override fun onBackCancelled() {
                    settleBackPreview()
                }

                override fun onBackInvoked() {
                    if (::root.isInitialized) {
                        root.animate().cancel()
                        root.translationX = 0f
                    }
                    handleBack()
                }
            }
            animBackCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb
            )
        } else {
            installAppBackHandler { handleBack() }
        }
    }

    private fun settleBackPreview() {
        if (!::root.isInitialized) return
        root.animate().translationX(0f).setDuration(120L).start()
    }

    /** Re-registers the back callback when the user flipped "禁用预测返回手势" in Settings. */
    private fun refreshMainBackHandler() {
        if (!::root.isInitialized) return
        val wantAnimation = mainPredictiveBackAnimated()
        if (wantAnimation == (animBackCallback != null)) return
        removeMainBackCallbacks()
        installMainBackHandler()
    }

    private fun removeMainBackCallbacks() {
        if (Build.VERSION.SDK_INT >= 33) {
            animBackCallback?.let {
                try { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) } catch (_: Exception) { }
            }
        }
        animBackCallback = null
        removeAppBackHandler()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null) {
            // Keyboard shortcuts are handled in onKeyDown (not dispatchKeyEvent) so the focused
            // native EditText or the WebView gets the first refusal; editing shortcuts such as
            // Ctrl+C/V/X/A/Z therefore never reach this code.  While JS reports an editable
                        
            val nativeEditing = editing || findVisible || currentFocus is EditText
            if (!nativeEditing) {
                val action = AppKeyboardShortcuts.actionFor(event)
                if (action != null && !(current?.editableFocused == true && AppKeyboardShortcuts.isEditingConflict(action))) {
                    if (performAppShortcut(action)) return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event != null) {
            val code = event.keyCode
            if (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) {
                if (event.action == KeyEvent.ACTION_UP && volumeKeyHandled) {
                    volumeKeyHandled = false
                    return true
                }

                if (event.action == KeyEvent.ACTION_DOWN && prefs.volumeKeyScroll && videoView == null &&
                    !editing && !findVisible && currentFocus !is EditText) {
                    val tab = current
                    if (tab != null && !tab.isHome && !tab.destroyed && tab.webView.height > 0) {
                        scrollPageByKey(tab, code == KeyEvent.KEYCODE_VOLUME_DOWN)
                        volumeKeyHandled = true
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (volumeKeyHandled && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            volumeKeyHandled = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun scrollPageByKey(tab: BrowserTab, down: Boolean) {
                
        if (volumeScrollAnimator?.isRunning == true) return
        val wv = tab.webView
        val h = wv.height
        if (h <= 0) return
        val y = wv.scrollY
        val content = (wv.contentHeight * resources.displayMetrics.density).toInt()
        val step = (h / 5) * 4
        val delta = if (down) minOf(step, (content - h - y).coerceAtLeast(0)) else -minOf(step, y)
        if (delta == 0) return
        val anim = ObjectAnimator.ofInt(wv, "scrollY", y, y + delta)
        anim.duration = (100L + (minOf(1f, kotlin.math.abs(delta) / 3000f) * 400f).toLong())
        anim.interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        volumeScrollAnimator = anim
        anim.start()
    }

    private fun performAppShortcut(action: Int): Boolean {
        val tab = current
        when (action) {
            AppKeyboardShortcuts.NEW_TAB -> {
                                
                if (editing) endEditing()
                newTab(null, select = true)
                openUrlInput("", selectAll = false)
            }
            AppKeyboardShortcuts.NEXT_TAB -> switchTabBy(1)
            AppKeyboardShortcuts.PREV_TAB -> switchTabBy(-1)
            AppKeyboardShortcuts.GO_BACK -> if (tab != null) {
                tab.updateNavigation()
                                
                if (tab.canGoBack) tab.goBack() else if (!tab.isHome) closeTab(tab)
            }
            AppKeyboardShortcuts.GO_FORWARD -> if (tab != null) {
                tab.updateNavigation()
                if (tab.canGoForward) tab.goForward()
            }
            AppKeyboardShortcuts.CLOSE_TAB -> if (tab != null) closeTab(tab)
            AppKeyboardShortcuts.MENU -> showMainMenu()
            AppKeyboardShortcuts.BOOKMARKS -> openLibrary("bookmarks")
            AppKeyboardShortcuts.HISTORY -> openLibrary("history")
            AppKeyboardShortcuts.FIND_IN_PAGE -> showFind()
            AppKeyboardShortcuts.INPUT_URL -> startEditing()
            AppKeyboardShortcuts.RELOAD -> if (tab != null) {
                if (tab.isHome) homeView.refresh() else tab.reload()
            }
            AppKeyboardShortcuts.VIEW_SOURCE -> if (tab != null && !tab.isHome) tab.viewSource() else toast("请先打开网页")
            AppKeyboardShortcuts.ADD_BOOKMARK -> openBookmarkDialogForCurrent()
            else -> return false
        }
        return true
    }

    private fun switchTabBy(delta: Int) {
        if (tabs.size <= 1) return
        val index = tabs.indexOf(current)
        if (index < 0) return
        val next = ((index + delta) % tabs.size + tabs.size) % tabs.size
        selectTab(tabs[next])
    }

    // =====================================================================================
    // UI construction
    // =====================================================================================
    private fun buildUi() {
        val pal = palette()
        root = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        setContentView(root)
        root.applyInsets(true)

        mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(mainColumn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        buildTopBar(pal)

        contentHost = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        mainColumn.addView(contentHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        browserContainer = FrameLayout(this)
        contentHost.addView(browserContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        homeView = HomeView(
            this,
            onSearch = { q -> openInput(q) },
            onOpenSearch = { openUrlInput("", selectAll = false) },
            onOpenUrl = { url ->
                val tab = current
                if (tab != null) { tab.loadUrl(url); showWeb(tab) }
            },
            onBookmarks = { openLibrary("bookmarks") },
            onInternalUrl = { url -> current?.let { onInternalUrl(it, url) } },
            onLongPressFavorite = { url -> library.findFavorite(url)?.let { showFavoriteOptions(it) } }
        )
        homeView.visibility = View.GONE
        contentHost.addView(homeView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        buildBottomBar(pal)
        buildFindBar(pal)

        ttsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.surface2)
            setPadding(dp(14), 0, dp(6), 0)
            visibility = View.GONE
        }
        ttsBar.addView(ImageView(this).apply { setImageResource(R.drawable.ic_headphones); setColorFilter(pal.accent) },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(10) })
        ttsBar.addView(TextView(this).apply {
            text = "正在朗读网页…"; textSize = 13f; setTextColor(pal.text)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ttsBar.addView(textButton("停止", pal.accent) { stopTts() })
        root.addView(ttsBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), Gravity.BOTTOM).apply {
            bottomMargin = dp(50)
        })

        videoContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(videoContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // The URL-input overlay sits above the whole browser (including the status-bar area) and
                
        urlOverlay = UrlInputOverlay(this, object : UrlInputOverlay.Listener {
            override fun onUrlInputTextChanged(text: String) {
                if (editing) scheduleAddressSuggestions(text)
            }

            override fun onUrlInputSubmit(text: String) {
                onOverlaySubmit(text)
            }

            override fun onUrlInputDismiss() {
                endEditing()
            }

            override fun onUrlInputEngineRequested() {
                chooseInputEngine()
            }
        })
        val contentParent = findViewById<ViewGroup>(android.R.id.content)
        contentParent.addView(urlOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        urlOverlay.requestApplyInsets()
    }

    private fun buildTopBar(pal: Palette) {
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bar)
            visibility = View.GONE
        }
        topBar.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        securityIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_site_info)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
            setForeground(ripple(true))
            contentDescription = "网站信息"
                        
            // panel below the toolbar (left of refresh); on the home page the same slot is
            // the search glyph and opens UrlInputFragment.
            setOnClickListener {
                val t = current
                if (siteInfoOverlay != null) {
                    dismissSiteInfo()
                } else if (t != null && !t.isHome && UrlTools.isHttp(t.url)) {
                    showSiteInfo()
                } else {
                    startEditing()
                }
            }
        }
        addressRow.addView(securityIcon, LinearLayout.LayoutParams(dp(48), dp(48)))

        titleView = TextView(this).apply {
            text = ""
            textSize = 16f
            setTextColor(pal.text)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
            isClickable = true
            isFocusable = true
            foreground = ripple(false)
            setOnClickListener { startEditing() }
            contentDescription = "地址栏"
        }
        addressRow.addView(titleView, LinearLayout.LayoutParams(0, dp(48), 1f))

        resourceButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_resource)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
            setForeground(ripple(true))
            visibility = View.GONE
            contentDescription = "资源嗅探"
            setOnClickListener { showNetworkLog() }
        }
        addressRow.addView(resourceButton, LinearLayout.LayoutParams(dp(48), dp(48)))

        reloadButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_reload)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
            isFocusable = true
            setForeground(ripple(true))
            setOnClickListener {
                val t = current ?: return@setOnClickListener
                if (t.isHome) toast("扫描二维码：当前版本暂未提供该功能") else reloadOrStop()
            }
            contentDescription = "刷新网页"
        }
        addressRow.addView(reloadButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        topBar.addView(addressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            minimumHeight = 0
            progressTintList = android.content.res.ColorStateList.valueOf(pal.accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
            visibility = View.INVISIBLE
        }
        topBar.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
        mainColumn.addView(topBar)
    }

    private fun buildFindBar(pal: Palette) {
                
        // horizontal inset, bordered search field, 12sp hit counter and 48dp up/down/close icons.
        findBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
                        
            background = AppPanelDrawable(pal.sheet, dp(24).toFloat(), 0f)
            setPadding(dp(16), 0, dp(16), 0)
            visibility = View.GONE
        }
        findInput = EditText(this).apply {
            hint = "查找"; textSize = 14f
            setTextColor(pal.text); setHintTextColor(pal.muted)
            background = roundBg(Color.TRANSPARENT, dp(24f), pal.divider, dp(1))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            includeFontPadding = false
            setOnEditorActionListener { _, _, _ -> findNext(true); true }
        }
        findBar.addView(findInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(4); marginEnd = dp(4)
        })
        findCount = TextView(this).apply {
            text = "0/0"; textSize = 12f; setTextColor(pal.muted)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            visibility = View.GONE
        }
        findBar.addView(findCount, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val prev = ImageView(this).apply {
                        
            setImageResource(R.drawable.ic_ui_footer_collapse); setColorFilter(pal.icon); rotation = 180f
            setPadding(dp(13), dp(13), dp(13), dp(13)); isClickable = true; foreground = ripple(true)
            contentDescription = "上一个"
            setOnClickListener { findNext(false) }
        }
        findBar.addView(prev, LinearLayout.LayoutParams(dp(48), dp(48)))
        val next = ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_footer_collapse); setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13)); isClickable = true; foreground = ripple(true)
            contentDescription = "下一个"
            setOnClickListener { findNext(true) }
        }
        findBar.addView(next, LinearLayout.LayoutParams(dp(48), dp(48)))
        val close = ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_close_x); setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13)); isClickable = true; foreground = ripple(true)
            contentDescription = "关闭"
            setOnClickListener { closeFind() }
        }
        findBar.addView(close, LinearLayout.LayoutParams(dp(48), dp(48)))
                
        contentHost.addView(findBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), Gravity.BOTTOM))
        findInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val tab = current ?: return
                if (!findVisible || tab.isHome) return
                val q = s?.toString().orEmpty()
                if (q.isEmpty()) { tab.webView.clearMatches(); findCount.text = "0/0"; findCount.visibility = View.GONE }
                else tab.webView.findAllAsync(q)
            }
        })
    }

    private fun buildBottomBar(pal: Palette) {
        bottomBar = AppBottomBar(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(pal.bar)
        }
        val back = barButton(R.drawable.ic_ui_back, "网页后退") { current?.let { it.updateNavigation(); if (it.canGoBack) it.goBack() } }
        backIcon = back.getChildAt(0) as ImageView
        val forward = barButton(R.drawable.ic_ui_forward, "网页前进") { current?.let { it.updateNavigation(); if (it.canGoForward) it.goForward() } }
        forwardIcon = forward.getChildAt(0) as ImageView
        val home = barButton(R.drawable.ic_ui_home, "主页") { goHome() }
        homeIcon = home.getChildAt(0) as ImageView

        val tabBtn = FrameLayout(this).apply {
            isClickable = true; isFocusable = true
            foreground = ripple(true)
            contentDescription = "标签页"
            setOnClickListener { if (tabsOverlay != null) dismissTabsOverlay() else showTabsPanel() }
        }
        tabsIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_tabs)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        tabBtn.addView(tabsIcon, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tabCountBadge = TextView(this).apply {
            text = "1"
            textSize = 11f
            setTextColor(pal.icon)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(1), 0, dp(1))
        }
        tabBtn.addView(tabCountBadge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tabsButton = tabBtn

        val menu = barButton(R.drawable.ic_ui_menu, "菜单") { showMainMenu() }
        menuIcon = menu.getChildAt(0) as ImageView

        for (v in listOf(back, forward, home, tabBtn, menu)) {
            bottomBar.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        bottomBar.dragListener = object : AppBottomBar.DragListener {
            override fun canStartSwipe(): Boolean = tabs.size > 1
            override fun onDragStart() = beginBottomBarDrag()
            override fun onDragMove(rawDx: Float) = updateBottomBarDrag(rawDx)
            override fun onDragRelease(rawDx: Float, canceled: Boolean) = finishBottomBarDrag(canceled)
        }
        mainColumn.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
    }

    private fun barButton(iconRes: Int, desc: String, onClick: () -> Unit): FrameLayout {
        val pal = palette()
        val box = FrameLayout(this).apply {
            isClickable = true; isFocusable = true
            foreground = ripple(true)
            contentDescription = desc
            setOnClickListener { dismissSiteInfo(); onClick() }
        }
        box.addView(ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return box
    }

    // =====================================================================================
        
    // =====================================================================================

    private fun beginBottomBarDrag() {
        if (tabs.size < 2) return
        tabDragActive = true
        tabDragX = 0f
        tabDragDirection = 0
        barSpringAnimator?.cancel()
        barSpringAnimator = null
        bottomBar.translationX = 0f
        tabPreview?.beginSwipe()
    }

    private fun updateBottomBarDrag(rawDx: Float) {
        if (!tabDragActive || tabs.size < 2) return
        val maxDrag = dp(84).toFloat()
        val currentIndex = tabs.indexOf(current).let { if (it < 0) 0 else it }
        val edgeBlocked = (rawDx > 0f && currentIndex == 0) ||
            (rawDx < 0f && currentIndex == tabs.lastIndex)
        val effective = rawDx / if (edgeBlocked) 1.6f else 1f
        val x = effective.coerceIn(-maxDrag, maxDrag)
        tabDragX = x
        bottomBar.translationX = x
        val f = x / maxDrag / 0.8f
        val direction = when {
            x > 0f -> -1
            x < 0f -> 1
            else -> 0
        }
        tabDragDirection = direction
        val thresholdReached = kotlin.math.abs(f) >= 0.2f
        val pill = tabPreview ?: if (thresholdReached) {
            AppTabPreviewPill(this, root, palette()).also { tabPreview = it }
        } else null
        if (pill != null && (thresholdReached || pill.isActive)) {
            pill.dragUpdate(currentIndex, direction, f, tabs)
        }
    }

    private fun finishBottomBarDrag(canceled: Boolean) {
        if (!tabDragActive) {
            bottomBar.translationX = 0f
            return
        }
        tabDragActive = false
        val maxDrag = dp(84).toFloat()
        val f = tabDragX / maxDrag / 0.8f
        val direction = tabDragDirection
        val currentIndex = tabs.indexOf(current).let { if (it < 0) 0 else it }
        val pill = tabPreview
        springBottomBarBack(tabDragX)
        tabDragX = 0f
        tabDragDirection = 0
        if (pill == null || !pill.isActive) return
        val shouldSwitch = !canceled && kotlin.math.abs(f) > 1.0f &&
            direction != 0 && tabs.size > 1
        if (shouldSwitch) {
            val target = ((currentIndex + direction) % tabs.size + tabs.size) % tabs.size
            selectTab(tabs[target])
            val now = tabs.indexOf(current).let { if (it < 0) 0 else it }
            pill.settle(now, tabs, committed = true)
        } else {
            pill.settle(currentIndex, tabs, committed = false)
        }
    }

    private fun springBottomBarBack(from: Float) {
        barSpringAnimator?.cancel()
        if (kotlin.math.abs(from) < 0.5f) {
            bottomBar.translationX = 0f
            barSpringAnimator = null
            return
        }
        val anim = ObjectAnimator.ofFloat(bottomBar, View.TRANSLATION_X, from, 0f)
        anim.duration = 250L
        anim.interpolator = AppInterpolators.OverScroller
        anim.start()
        barSpringAnimator = anim
    }

    private fun bounceTabsButton() {
        if (!::tabsButton.isInitialized || tabsButton.height <= 0) return
        tabBounceAnimator?.cancel()
        val anim = ObjectAnimator.ofFloat(
            tabsButton, View.TRANSLATION_Y, 0f, -tabsButton.height * 0.3f, 0f
        )
        anim.duration = 280L
        anim.interpolator = AppInterpolators.Emphasized
        anim.start()
        tabBounceAnimator = anim
    }

    private fun applyToolbarPosition() {
        if (!::bottomBar.isInitialized) return
        val bottom = prefs.toolbarBottom
        mainColumn.removeAllViews()
        if (bottom) {
            mainColumn.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            mainColumn.addView(contentHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            mainColumn.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        } else {
            mainColumn.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
            mainColumn.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            mainColumn.addView(contentHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val base = dp(51) + if (bottom) 0 else dp(48)
        (findBar.layoutParams as FrameLayout.LayoutParams).apply { topMargin = base }
    }

    // =====================================================================================
    // Chrome / tab state
    // =====================================================================================
    private fun updateChrome() {
        val tab = current ?: return
        val pal = palette()
        topBar.visibility = View.VISIBLE
        if (tab.isHome) {
            homeView.visibility = View.VISIBLE
                        
            titleView.text = "主页"
            securityIcon.setImageResource(R.drawable.ic_ui_site_info)
            securityIcon.setColorFilter(pal.icon)
            securityIcon.contentDescription = "搜索或输入网址"
            resourceButton.visibility = View.GONE
            reloadButton.setImageResource(R.drawable.ic_ui_scan)
            reloadButton.setColorFilter(pal.icon)
            reloadButton.contentDescription = "扫描二维码"
            progressBar.progress = 0
            progressBar.visibility = View.INVISIBLE
        } else {
            homeView.visibility = View.GONE
            if (!editing) {
                val label = tab.title.ifBlank {
                    if (tab.isErrorPage) "网页加载失败" else UrlTools.prettyUrl(tab.url).ifBlank { "新标签页" }
                }
                titleView.text = label
                val https = tab.url.startsWith("https://", true)
                securityIcon.setImageResource(
                    when {
                        https && (tab.incognito || prefs.incognito) -> R.drawable.ic_ui_menu_incognito_secure
                        https -> R.drawable.ic_ui_site_secure
                        else -> R.drawable.ic_ui_site_info
                    }
                )
                securityIcon.setColorFilter(pal.icon)
                securityIcon.contentDescription = "网站信息"
                                
                // only auto-revealed when "自动展示嗅探按钮" is on.  The menu's 资源嗅探 entry
                // (renderResources) stays available for manual sniffing in either state.
                resourceButton.visibility = if (privacy.autoShowSniffer && !tab.isErrorPage && !tab.readerMode && tab.resources.isNotEmpty()) View.VISIBLE else View.GONE
                reloadButton.setImageResource(R.drawable.ic_ui_reload)
                reloadButton.contentDescription = "刷新网页"
            }
            progressBar.progress = tab.progress.coerceIn(0, 100)
            progressBar.visibility = if (tab.loading || tab.progress in 1..99) View.VISIBLE else View.INVISIBLE
        }
        tab.updateNavigation()

        backIcon.alpha = 1f
        forwardIcon.alpha = 1f
        homeIcon.setColorFilter(pal.icon)
        tabsIcon.setColorFilter(pal.icon)
        tabCountBadge.setTextColor(pal.icon)
        tabCountBadge.text = if (tabs.size > 99) ":)" else tabs.size.toString()
        tabCountBadge.visibility = if (tabs.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateTabsBadge() {
        if (!::tabCountBadge.isInitialized) return
        val pal = palette()
        tabCountBadge.setTextColor(pal.icon)
        tabCountBadge.text = if (tabs.size > 99) ":)" else tabs.size.toString()
        tabCountBadge.visibility = if (tabs.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showWeb(tab: BrowserTab) {
        homeView.visibility = View.GONE
        topBar.visibility = View.VISIBLE
        if (tab.webView.parent !== browserContainer) {
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            browserContainer.removeAllViews()
            browserContainer.addView(tab.webView)
        }
        try { tab.webView.onResume() } catch (_: Exception) { }
    }

    private fun attachHome(tab: BrowserTab) {
        browserContainer.removeAllViews()
        homeView.visibility = View.VISIBLE
        topBar.visibility = View.VISIBLE
        homeView.refresh()
    }

    // =====================================================================================
    // Tab management
    // =====================================================================================
    fun newTab(url: String? = null, incognito: Boolean = prefs.incognito, select: Boolean = true): BrowserTab {
        val tab = BrowserTab(this, this, incognito)
        tabs.add(tab)
        if (select) selectTab(tab)
        val target = url ?: prefs.homepage.ifBlank { null }
        if (target != null) {
            tab.loadUrl(target)
            if (select && tab === current) showWeb(tab)
        }
        updateTabsBadge()
        updateChrome()
        persistTabs()
        return tab
    }

    private fun selectTab(tab: BrowserTab) {
        if (tab.destroyed) return
        dismissSiteInfo()
        val old = current
        if (old != null && old !== tab) { try { old.webView.onPause() } catch (_: Exception) { } }
        cancelEditingState()
        current = tab
        if (tab.isHome) attachHome(tab) else showWeb(tab)
        try { tab.applyCookiePolicy() } catch (_: Exception) { }
        updateChrome()
        updateTabsBadge()
        // d.A(): every tab selection while more than one tab exists bounces the tab cell.
        if (tabs.size > 1) bounceTabsButton()
    }

    private fun closeTab(tab: BrowserTab) {
        dismissSiteInfo()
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
        (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
        if (tab === current) current = null
        tab.destroy()
        if (tabs.isNotEmpty() && current == null) selectTab(tabs.last())
        updateTabsBadge()
        updateChrome()
        persistTabs()

        val showUndo = getSharedPreferences("vela_settings", MODE_PRIVATE).getBoolean("undo_close_toast", true)
        if (showUndo && !closedHome && closedUrl.isNotBlank() && !prefs.incognito) {
            showUndoBar(closedUrl, closedTitle, closedIncognito)
        }
    }

    private fun showUndoBar(url: String, title: String, incognito: Boolean) {
        AppToast.show(this, "已关闭标签页", 3500L, "撤销") {
            newTab(url, incognito = incognito, select = true)
        }
    }

    private fun persistTabs() {
        if (!::library.isInitialized) return
        if (prefs.incognito) return
        val snaps = tabs.filter { !it.incognito && !it.isHome && UrlTools.isHttp(it.url) }.map { TabSnapshot(it.url, it.title) }
        library.saveTabs(snaps)
    }

    private fun goHome() {
        dismissSiteInfo()
        val tab = current ?: return
        if (prefs.homepage.isNotBlank()) {
            if (tab.url == prefs.homepage && !tab.isHome) { tab.reload(); return }
            tab.loadUrl(prefs.homepage)
            showWeb(tab)
            return
        }
        if (tab.isHome) { homeView.refresh(); return }
                
        tab.isHome = true
        tab.isErrorPage = false
        tab.readerMode = false
        tab.internalPage = false
        tab.url = ""
        tab.title = ""
        tab.progress = 0
        tab.loading = false
        try { tab.webView.stopLoading(); tab.webView.loadUrl("about:blank") } catch (_: Exception) { }
        attachHome(tab)
        updateChrome()
        updateTabsBadge()
    }

    // =====================================================================================
    // BrowserHost callbacks
    // =====================================================================================
    override fun onNewWindowTab(source: BrowserTab): BrowserTab {
        val tab = BrowserTab(this, this, source.incognito || prefs.incognito)
        tab.isHome = false
        tabs.add(tab)
        selectTab(tab)
        updateTabsBadge()
        return tab
    }

    override fun onTabUpdated(tab: BrowserTab) {
        if (tab === current) updateChrome()
        updateTabsBadge()
    }

    override fun onPageStarted(tab: BrowserTab, url: String) {
        if (tab === current) {
            if (findVisible) closeFind()
            showWeb(tab)
            updateChrome()
        }
        updateTabsBadge()
    }

    override fun onPageFinished(tab: BrowserTab, url: String) {
        if (tab === current) updateChrome()
        updateTabsBadge()
        persistTabs()
    }

    override fun onRequestCloseTab(tab: BrowserTab) { closeTab(tab) }

    override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (videoView != null) { callback.onCustomViewHidden(); return }
        videoView = view
        videoCallback = callback
        view.setBackgroundColor(Color.BLACK)
        videoContainer.removeAllViews()
                
        // transparent FrameLayout parent of the real fullscreen view, so un-handled touches
        // still reach the native video controls.
        val tab = current
        val wrapper = AppVideoGestureView(
            this,
            gestureSettings,
            { tab?.url ?: "" },
            tab?.let { TabVideoGestureControl(it) }
        )
        wrapper.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        videoGestureView = wrapper
        videoContainer.addView(wrapper, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        videoContainer.visibility = View.VISIBLE
        applySystemBarsVisibility()
    }

    override fun onHideCustomView() {
        if (videoView == null) return
        videoGestureView = null
        videoContainer.removeAllViews()
        videoContainer.visibility = View.GONE
        videoView = null
        val cb = videoCallback
        videoCallback = null
        try { cb?.onCustomViewHidden() } catch (_: Exception) { }
        applySystemBarsVisibility()
    }

    override fun onRetry(tab: BrowserTab) {
        if (tab.isErrorPage && tab.errorUrl.isNotBlank()) tab.loadUrl(tab.errorUrl) else tab.reload()
    }

    override fun onOpenTabFromJs(url: String) {
        if (url.startsWith("http://") || url.startsWith("https://")) newTab(url) else openInput(url)
    }

    override fun onShowSource(source: String) {
        val incognito = current?.incognito ?: prefs.incognito
        val tab = BrowserTab(this, this, incognito)
        tab.isHome = false
        tabs.add(tab)
        selectTab(tab)
        val pal = palette()
        val bg = if (pal.dark) "#121212" else "#ffffff"
        val fg = if (pal.dark) "#e6e6e6" else "#1f1f1f"
        val esc = source.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val html = "<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<style>html,body{margin:0;background:$bg;color:$fg}pre{padding:14px;white-space:pre-wrap;word-break:break-all;font:12px/1.55 monospace}</style>" +
            "</head><body><pre>$esc</pre></body></html>"
        tab.showHtml("源代码", "about:blank", html)
        showWeb(tab)
        updateTabsBadge()
    }

    override fun onPageInfo(json: JSONObject) {
        val tab = current ?: return
        val pal = palette()
        val nativeCookies = try { CookieManager.getInstance().getCookie(tab.url) } catch (_: Exception) { null }
        val lines = mutableListOf<String>()
        lines.add("标题：${json.optString("title").ifBlank { tab.title }}")
        lines.add("地址：${json.optString("url").ifBlank { tab.url }}")
        lines.add("域名：${UrlTools.rawHost(tab.url)}")
        lines.add("窗口：${json.optString("width")}")
        lines.add("字符集：${json.optString("charset")}")
        if (json.optString("contentType").isNotBlank()) lines.add("类型：${json.optString("contentType")}")
        lines.add("安全：${if (tab.url.startsWith("https://", true)) "HTTPS（连接已加密）" else "HTTP（未加密）"}")
        lines.add("浏览器标识：${tab.effectiveUa(tab.url)}")
        lines.add("Cookies：${nativeCookies?.ifBlank { "无" } ?: "无"}")
        if (json.optString("description").isNotBlank()) lines.add("描述：${json.optString("description")}")
        if (json.optString("referrer").isNotBlank()) lines.add("来源：${json.optString("referrer")}")
        val text = lines.joinToString("\n")
        appAlert("页面信息", text, positive = "复制", negative = "关闭", onPositive = {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("页面信息", text))
            toast("已复制页面信息")
        })
    }

    override fun onLongPress(tab: BrowserTab): Boolean {
        if (tab !== current || tab.isHome) return false
        val hit = tab.webView.hitTestResult ?: return false
        val extra = hit.extra ?: return false
        val type = hit.type
        val isImage = type == WebView.HitTestResult.IMAGE_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        val isLink = type == WebView.HitTestResult.SRC_ANCHOR_TYPE
        if (!isImage && !isLink) return false
                
        // no pref at all the legacy Vela sheet below is kept byte-for-byte (未定制保持现状).
        val store = MenuConfigStore(this)
        val customized = store.contextMenusCustomized()
        val visible = if (customized) {
            AppMenuRules.visibleContextItems(
                store,
                if (isImage) AppMenuCatalog.CTX_TARGET_IMAGE else AppMenuCatalog.CTX_TARGET_LINK
            )
        } else emptyList()
        if (customized && visible.isEmpty()) return false
        val s = showSheet(if (isImage) "图片" else "链接")
        fun add(icon: Int, label: String, sub: String?, action: () -> Unit) {
            val row = rowView(iconCircle(icon, 36, s.pal.text, s.pal.chip, 20), label, sub, null, RowOpts(onClick = { s.dismiss(); action() }))
            s.body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val copy = {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("链接", extra))
            toast(if (isImage) "已复制图片地址" else "已复制链接")
        }
        if (customized) {
                        
            for (item in visible) {
                when (item.id) {
                    0 -> add(item.icon, item.title, null) { newTab(extra, select = false) } // 后台打开
                    1 -> add(item.icon, item.title, extra) { newTab(extra) } // 新标签打开
                    2 -> add(item.icon, item.title, extra) { // 查看图片
                        if (UrlTools.isHttp(extra)) newTab(extra) else toast("无法打开此图片")
                    }
                    3 -> add(item.icon, item.title, null, copy) // 复制链接
                    6, 38 -> add(item.icon, item.title, null) { // 保存图片 / 下载图片
                        onDownloadRequest(tab, extra, tab.effectiveUa(tab.url), null, null, -1)
                    }
                    7 -> add(item.icon, item.title, "Google Lens") { // 以图搜图
                        if (UrlTools.isHttp(extra)) newTab("https://lens.google.com/uploadbyurl?url=" + Uri.encode(extra))
                        else toast("仅支持网络图片")
                    }
                    22 -> add(item.icon, item.title, null) { // 页面信息
                        tab.requestPageInfo { json -> onPageInfo(json) }
                    }
                    31 -> add(item.icon, item.title, null) { shareText(tab.title, extra) } // 分享
                    33 -> add(item.icon, item.title, null) { shareText("图片", extra) } // 分享图片
                    39 -> add(item.icon, item.title, null, copy) // 复制图片（Vela 现有实现复制图片地址）
                }
            }
            return true
        }
        // Legacy (un-customised) sheet: unchanged labels, icons and order.
        if (isLink) {
            add(R.drawable.ic_add, "在新标签页打开", extra) { newTab(extra) }
            add(R.drawable.ic_copy, "复制链接", null, copy)
            add(R.drawable.ic_share, "分享链接", null) { shareText(tab.title, extra) }
        } else {
            add(R.drawable.ic_image, "查看图片", extra) { if (UrlTools.isHttp(extra)) newTab(extra) else toast("无法打开此图片") }
            add(R.drawable.ic_copy, "复制图片地址", null, copy)
            add(R.drawable.ic_download, "下载图片", null) {
                onDownloadRequest(tab, extra, tab.effectiveUa(tab.url), null, null, -1)
            }
            add(R.drawable.ic_search, "以图搜图", "Google Lens") {
                if (UrlTools.isHttp(extra)) newTab("https://lens.google.com/uploadbyurl?url=" + Uri.encode(extra)) else toast("仅支持网络图片")
            }
            add(R.drawable.ic_share, "分享图片地址", null) { shareText("图片", extra) }
        }
        return true
    }

    // =====================================================================================
    // Downloads / file chooser / permissions
    // =====================================================================================
    override fun onDownloadRequest(tab: BrowserTab, url: String, userAgent: String, disposition: String?, mime: String?, length: Long) {
        if (url.startsWith("blob:", true)) {
            val name = DownloadStore.guessName("download", disposition, mime)
            tab.evaluate(PageScripts.blobFetchJs(url, name))
            return
        }
        if (url.startsWith("data:", true)) {
            val rec = downloads.saveDataUrl(url, mime ?: "", DownloadStore.guessName("data", disposition, mime))
            if (rec != null) toast("已保存到 下载/Vela/${rec.fileName}") else toast("保存失败")
            return
        }
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            toast("仅支持下载 HTTP/HTTPS 链接"); return
        }
        if (!downloads.hasStoragePermission(this)) {
            pendingDownloadAction = { confirmAndDownload(tab, url, userAgent, disposition, mime, length) }
            requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE)
            return
        }
        confirmAndDownload(tab, url, userAgent, disposition, mime, length)
    }

    private fun confirmAndDownload(tab: BrowserTab, url: String, userAgent: String, disposition: String?, mime: String?, length: Long) {
        val name = DownloadStore.guessName(url, disposition, mime)
        val host = UrlTools.rawHost(url)
        val size = if (length > 0) length.bytesText() else "未知大小"
        appAlert("下载文件？", "$name\n$host\n$size", positive = "下载", negative = "取消", onPositive = {
                var m = mime
                if (m.isNullOrBlank()) {
                    val ext = name.substringAfterLast('.', "").lowercase()
                    m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                }
                val cookie = try { CookieManager.getInstance().getCookie(url) } catch (_: Exception) { null }
                val rec = downloads.enqueue(url, name, m ?: "application/octet-stream", userAgent.ifBlank { tab.effectiveUa(tab.url) }, tab.url, cookie ?: "", tab.title)
                if (rec != null) toast("开始下载：${rec.fileName}")
        })
    }

    override fun onBlobDownload(tab: BrowserTab, mime: String, base64: String, name: String) {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            var m = mime
            var fileName = UrlTools.fileSafe(name)
            if (m.isBlank()) {
                val ext = fileName.substringAfterLast('.', "").lowercase()
                m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            }
            if (!fileName.contains('.')) {
                val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(m)
                if (!ext.isNullOrBlank()) fileName = "$fileName.$ext"
            }
            val rec = downloads.saveBytes(fileName, m, bytes, "blob:", tab.title)
            if (rec != null) toast("已保存到 下载/Vela/${rec.fileName}")
        } catch (e: Exception) {
            toast("保存失败：${e.localizedMessage ?: ""}")
        }
    }

    override fun onInstallScript(url: String) {
        appAlert("安装脚本", "是否从以下地址下载并安装用户脚本？\n\n$url", positive = "安装", negative = "取消", onPositive = {
                toast("正在下载脚本…")
                Thread {
                    val text = com.vela.browser.data.Net.fetchText(url, 20000)
                    runOnUiThread {
                        if (text.isNullOrBlank()) { toast("下载脚本失败"); return@runOnUiThread }
                        val entry = scripts.add(text)
                        toast("已安装脚本：${entry.name}")
                    }
                }.start()
        })
    }

    override fun onFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams) {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        try {
            val types = params.acceptTypes.flatMap { it.split(',') }.map { it.trim() }.filter { it.contains('/') }
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (types.size == 1) types[0] else "*/*"
                if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
            }
            startActivityForResult(intent, REQ_FILE)
        } catch (e: Exception) {
            fileCallback = null
            callback.onReceiveValue(null)
            toast("无法打开文件选择器")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE) {
            val cb = fileCallback
            fileCallback = null
            if (cb == null) return
            val uris = mutableListOf<Uri>()
            if (resultCode == RESULT_OK && data != null) {
                data.data?.let { uris.add(it) }
                data.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) } }
            }
            cb.onReceiveValue(if (uris.isEmpty()) null else uris.distinct().toTypedArray())
        }
    }

    override fun onPermissionRequest(tab: BrowserTab, request: PermissionRequest) {
        val resources = request.resources.toList()
        val wantsVideo = resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        val wantsAudio = resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (!wantsVideo && !wantsAudio) { request.deny(); return }
        val site = UrlTools.host(tab.url)

        val micPolicy = prefs.siteConfigs.effectiveMicrophone(site)
        val camPolicy = prefs.siteConfigs.effectiveCamera(site)
        val policies = buildList {
            if (wantsVideo) add(camPolicy)
            if (wantsAudio) add(micPolicy)
        }
        if (policies.any { it == 2 }) { request.deny(); return }
        val label = when { wantsVideo && wantsAudio -> "摄像头和麦克风"; wantsVideo -> "摄像头"; else -> "麦克风" }
        val grantNow = {
            val needed = mutableListOf<String>()
            if (wantsVideo && checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) needed.add(android.Manifest.permission.CAMERA)
            if (wantsAudio && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) needed.add(android.Manifest.permission.RECORD_AUDIO)
            if (needed.isEmpty()) { request.grant(request.resources) }
            else { pendingPermission = request; requestPermissions(needed.toTypedArray(), REQ_MEDIA) }
        }
        if (policies.any { it == 3 }) {
            appAlert("网站权限", "${UrlTools.rawHost(tab.url)} 请求使用$label。", positive = "允许", negative = "拒绝",
                onPositive = { grantNow() }, onNegative = { request.deny() }, onDismiss = { request.deny() })
        } else {
            grantNow()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            val action = pendingDownloadAction
            pendingDownloadAction = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED && action != null) action()
            else toast("需要存储权限才能保存文件")
        } else if (requestCode == REQ_MEDIA) {
            val p = pendingPermission
            pendingPermission = null
            if (p != null) {
                val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
                if (granted) p.grant(p.resources) else p.deny()
            }
        }
    }

    override fun onFindResult(tab: BrowserTab, active: Int, matches: Int) {
        if (tab !== current || !findVisible) return
        findCount.text = if (matches <= 0) "0/0" else "${(active + 1).coerceAtLeast(1)}/$matches"
        findCount.visibility = if (matches <= 0) View.GONE else View.VISIBLE
    }

    override fun onInternalUrl(tab: BrowserTab, url: String): Boolean {
        val lower = url.lowercase()
        when {
            lower.startsWith("vela://home") || lower == "vela://newtab" || lower == "vela://" -> {
                if (tab === current) goHome() else { tab.isHome = true; tab.url = ""; tab.title = "" }
                return true
            }
            lower.startsWith("vela://search") -> {
                val q = Uri.parse(url).getQueryParameter("q")
                if (!q.isNullOrBlank()) openInput(q)
                else if (tab.isHome) openUrlInput("", selectAll = false)
                else { newTab(null); openUrlInput("", selectAll = false) }
                return true
            }
            lower.startsWith("vela://bookmarks") -> { openLibrary("bookmarks"); return true }
            lower.startsWith("vela://history") -> { openLibrary("history"); return true }
            lower.startsWith("vela://downloads") -> { openLibrary("downloads"); return true }
            lower.startsWith("vela://settings") -> { startActivity(Intent(this, SettingsActivity::class.java)); return true }
            lower.startsWith("vela://scripts") -> { startActivity(Intent(this, ScriptsActivity::class.java)); return true }
            lower.startsWith("vela://exit") -> { finish(); return true }
        }
        return false
    }

    private fun openLibrary(mode: String) {
        openLibrary(mode, null)
    }

    private fun openLibrary(mode: String, query: String?) {
        val intent = Intent(this, LibraryActivity::class.java).putExtra("mode", mode)
        if (!query.isNullOrBlank()) intent.putExtra("query", query)
        startActivity(intent)
    }

    // =====================================================================================
    // Home / favorites
    // =====================================================================================
    private fun showAddFavoriteDialog() {
                
        // pre-filled from the host (the old AlertDialog showed two unstyled EditTexts).
        appInputDialog("添加主页收藏", hint = "网址，例如 example.com", positive = "下一步") { raw ->
                var u = raw.trim()
                if (u.isEmpty()) { toast("请输入网址"); return@appInputDialog }
                if (!u.contains("://")) u = "https://$u"
                if (!UrlTools.isHttp(u)) { toast("网址无效"); return@appInputDialog }
                val suggested = UrlTools.displayName("", u)
                appInputDialog("收藏名称", initial = suggested, hint = "名称（可选）", positive = "添加") { name ->
                    val t = name.trim().ifBlank { suggested }
                    library.addFavorite(t, u)
                    homeView.refresh()
                    toast("已添加到主页收藏")
                }
        }
    }

    private fun showFavoriteOptions(bm: Bookmark) {
        val s = showSheet(bm.title.ifBlank { bm.url })
        fun add(icon: Int, label: String, action: () -> Unit) {
            s.body.addView(rowView(iconCircle(icon, 36, s.pal.text, s.pal.chip, 20), label, null, null, RowOpts(onClick = { s.dismiss(); action() })),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        add(R.drawable.ic_home, "打开") { current?.let { it.loadUrl(bm.url); showWeb(it) } }
        add(R.drawable.ic_add, "在新标签页打开") { newTab(bm.url) }
        add(R.drawable.ic_edit, "编辑收藏") {
            appInputDialog("编辑主页收藏", initial = bm.title, hint = "名称", positive = "下一步") { name ->
                appInputDialog("主页收藏网址", initial = bm.url, hint = "网址", positive = "保存") { raw ->
                    var u = raw.trim(); if (!u.contains("://")) u = "https://$u"
                    bm.title = name.trim().ifBlank { bm.title }
                    if (UrlTools.isHttp(u)) bm.url = u
                    library.updateFavorite(bm); homeView.refresh(); toast("已保存")
                }
            }
        }
        add(R.drawable.ic_star_outline, "取消主页收藏") { library.removeFavorite(bm.id); homeView.refresh(); toast("已取消主页收藏") }
    }

    // =====================================================================================
    // Input / address bar
    // =====================================================================================
    fun searchEngineForHome(): SearchEngine = currentSearchEngine()

    fun currentSearchEngine(): SearchEngine {
        if (prefs.searchEngine == "custom" && prefs.customSearch.isNotBlank()) {
            return SearchEngine("custom", "自定义", prefs.customSearch)
        }
        return SearchEngines.byId(prefs.searchEngine)
    }

    private fun addSearchHistory(q: String) {
        if (prefs.incognito || current?.incognito == true) return
        val text = q.trim(); if (text.isEmpty()) return
        val list = prefs.searchHistory.toMutableList()
        list.remove(text); list.add(0, text)
        prefs.searchHistory = list
    }

    fun openInput(input: String, engineOverride: SearchEngine? = null) {
        val tab = current ?: return
        val text = input.trim()
        if (text.isEmpty()) return
        val engine = engineOverride ?: currentSearchEngine()
        val resolved = UrlTools.resolveInput(text, engine)
        if (resolved.isEmpty()) return
        if (resolved.startsWith("vela://", true)) { onInternalUrl(tab, resolved); return }
        if (!UrlTools.looksLikeUrl(text) && !text.startsWith("vela://", true)) addSearchHistory(text)
        tab.loadUrl(resolved)
        if (tab === current) showWeb(tab)
        updateChrome()
    }

    /** External VIEW/SEND/WEB_SEARCH intents open a new tab unless the current tab is the home page. */
    private fun openFromIntent(input: String) {
        val tab = current
        if (tab == null || tab.isHome) { openInput(input); return }
        val resolved = UrlTools.resolveInput(input.trim(), currentSearchEngine())
        if (resolved.isEmpty()) return
        if (resolved.startsWith("vela://", true)) { onInternalUrl(tab, resolved); return }
        if (!UrlTools.looksLikeUrl(input) && !input.startsWith("vela://", true)) addSearchHistory(input)
        newTab(resolved)
    }

    private fun startEditing() {
        val tab = current ?: return
        if (tab.isHome) openUrlInput("", selectAll = false)
        else openUrlInput(tab.url, selectAll = true)
    }

    private fun openUrlInput(initialText: String, selectAll: Boolean) {
        if (!::urlOverlay.isInitialized) return
        if (editing) return
        dismissSiteInfo()
        editing = true
        inputEngine = null
        urlOverlay.setActiveEngine(null)
        urlOverlay.show(initialText, selectAll)
    }

    private fun onOverlaySubmit(text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        val engine = inputEngine
        endEditing()
        openInput(query, engine)
    }

    private fun chooseInputEngine() {
        val currentEngine = inputEngine ?: currentSearchEngine()
        val engines = SearchEngines.ALL
        val checked = engines.indexOfFirst { it.id == currentEngine.id }.coerceAtLeast(0)
        pickSheet("搜索引擎", engines.map { it.name to null }, current = checked) { which ->
            val picked = engines.getOrNull(which) ?: return@pickSheet
            inputEngine = picked
            urlOverlay.setActiveEngine(picked.name)
            scheduleAddressSuggestions(urlOverlay.currentText())
        }
    }

    private fun cancelEditingState() {
        editing = false
        inputEngine = null
        suggestRunnable?.let { ui.removeCallbacks(it) }
        suggestRunnable = null
        suggestSeq++
        if (::urlOverlay.isInitialized) urlOverlay.hideOverlay()
        hideKeyboard()
    }

    private fun endEditing() {
        cancelEditingState()
        updateChrome()
    }

    private fun scheduleAddressSuggestions(text: String) {
        suggestRunnable?.let { ui.removeCallbacks(it) }
        val st = text.trim()
        suggestSeq++
        val local = initialAddressSuggestions(st)
        urlOverlay.setSuggestions(local)
        if (!prefs.searchSuggestions || st.isEmpty() || st.contains(' ') || UrlTools.looksLikeUrl(st)) return
        val engine = inputEngine ?: currentSearchEngine()
        if (engine.suggestUrl.isBlank()) return
        val mySeq = suggestSeq
        lastSuggestText = st
        val run = Runnable {
            Suggestions.fetch(engine, st, mySeq) { seq, list ->
                if (!editing || seq != suggestSeq || lastSuggestText != st) return@fetch
                if (list.isEmpty()) return@fetch
                val items = local + list.map {
                    UrlSuggestion(title = it, subtitle = null, submitValue = it, fillValue = it, kind = UrlSuggestionKind.SEARCH)
                }
                urlOverlay.setSuggestions(items.distinctBy { it.title + "|" + it.submitValue + "|" + it.kind })
            }
        }
        suggestRunnable = run
        ui.postDelayed(run, 200)
    }

    private fun initialAddressSuggestions(text: String): List<UrlSuggestion> {
        val out = mutableListOf<UrlSuggestion>()
        val q = text.trim().lowercase()
        if (q.isEmpty()) {
                        
            // panel [0,45][720,135]); no recent-search/favorite rows are pre-populated.
            return out
        } else {
            if (!prefs.incognito && current?.incognito != true) {
                for (h in prefs.searchHistory) {
                    if (h.lowercase().contains(q)) {
                        out.add(UrlSuggestion(title = h, subtitle = null, submitValue = h, fillValue = h, kind = UrlSuggestionKind.HISTORY))
                    }
                }
            }
            for (b in library.bookmarks) {
                if (b.title.lowercase().contains(q) || b.url.lowercase().contains(q)) {
                    val title = b.title.ifBlank { UrlTools.displayName("", b.url) }.ifBlank { b.url }
                    out.add(UrlSuggestion(title = title, subtitle = b.url, submitValue = b.url, fillValue = title, kind = UrlSuggestionKind.BOOKMARK))
                }
                if (out.size >= 8) break
            }
            if (out.size < 8) {
                for (f in library.favorites()) {
                    if (f.title.lowercase().contains(q) || f.url.lowercase().contains(q)) {
                        val title = f.title.ifBlank { UrlTools.displayName("", f.url) }.ifBlank { f.url }
                        if (out.none { it.kind == UrlSuggestionKind.BOOKMARK && it.submitValue == f.url }) {
                            out.add(UrlSuggestion(title = title, subtitle = f.url, submitValue = f.url, fillValue = title, kind = UrlSuggestionKind.FAVORITE))
                        }
                    }
                    if (out.size >= 8) break
                }
            }
        }
        return out.take(8)
    }

    private fun reloadOrStop() {
        dismissSiteInfo()
        val tab = current ?: return
        if (tab.isHome) { homeView.refresh(); return }
        if (tab.loading) tab.stopLoading() else tab.reload()
    }

    // =====================================================================================
    // Find / TTS / immersive
    // =====================================================================================
    fun showFind() {
        val tab = current ?: return
        if (tab.isHome) { toast("请先打开网页"); return }
        findVisible = true
        findBar.visibility = View.VISIBLE
        findInput.setText("")
        findCount.text = "0/0"
        findCount.visibility = View.GONE
        findInput.requestFocus()
        findInput.post { ime().showSoftInput(findInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun closeFind() {
        findVisible = false
        if (::findBar.isInitialized) findBar.visibility = View.GONE
        current?.webView?.clearMatches()
        if (::findInput.isInitialized) { findInput.setText(""); findInput.clearFocus(); hideKeyboard() }
    }

    private fun findNext(forward: Boolean) {
        val tab = current ?: return
        if (tab.isHome) return
        tab.webView.findNext(forward)
    }

    private fun startOrStopTts() {
        val tab = current ?: return
        if (ttsBar.visibility == View.VISIBLE) { stopTts(); return }
        if (tab.isHome) { toast("请先打开网页"); return }
        tab.extractText { text ->
            if (text.isBlank()) { toast("无法读取网页内容"); return@extractText }
            ttsController?.speak(text)
            ttsBar.visibility = View.VISIBLE
        }
    }

    private fun stopTts() {
        ttsController?.stop()
        if (::ttsBar.isInitialized) ttsBar.visibility = View.GONE
    }

    private fun setFullscreenMode(on: Boolean) {
        prefs.fullscreen = on
        applySystemBarsVisibility()
        toast(if (on) "已进入全屏" else "已退出全屏")
    }

    private fun applySystemBarsVisibility() {
        val hide = (::prefs.isInitialized && prefs.fullscreen) || videoView != null
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController ?: return
            if (hide) {
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            } else {
                controller.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (hide) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else 0
        }
    }

    // =====================================================================================
    // Menus and actions
    // =====================================================================================
    private data class MenuTile(val icon: Int, val label: String, val active: Boolean = false, val tint: Int? = null, val action: () -> Unit)

    private data class AppMenuVisual(val icon: Int, val label: String, val active: Boolean = false, val enabled: Boolean = true)

    private fun appMenuVisual(id: Int): AppMenuVisual {
        val tab = current
        val nightOn = if (tab == null || tab.isHome) prefs.nightMode == 1 else tab.effectiveNight()
        val incognitoOn = prefs.incognito || (tab?.incognito == true)
        val desktopOn = tab != null && !tab.isHome && tab.effectiveDesktop()
        val imageOn = if (tab == null || tab.isHome) prefs.imagesEnabled else tab.effectiveImages()
        val bookmarked = tab != null && !tab.isHome && library.findBookmark(tab.url) != null
        val favorite = tab != null && !tab.isHome && library.findFavorite(tab.url) != null

        val onHome = tab == null || tab.isHome
        val disabledOnHome = onHome && id in intArrayOf(12, 14, 23, 29, 33)
        fun item(icon: Int, label: String, active: Boolean = false) =
            AppMenuVisual(icon, label, active, enabled = !disabledOnHome)
        return when (id) {
            1 -> if (nightOn) item(R.drawable.ic_ui_menu_day, "日间模式", true) else item(R.drawable.ic_ui_menu_night, "夜间模式")
            2 -> AppMenuVisual(R.drawable.ic_ui_menu_bookmark, "书签")
            3 -> AppMenuVisual(R.drawable.ic_ui_menu_history, "历史")
            4 -> AppMenuVisual(R.drawable.ic_ui_menu_downloads, "下载")
            5 -> if (incognitoOn) AppMenuVisual(R.drawable.ic_ui_menu_incognito_on, "退出隐身", true) else AppMenuVisual(R.drawable.ic_ui_menu_incognito, "隐身")
            6 -> AppMenuVisual(R.drawable.ic_ui_menu_share, "分享")
            7 -> if (bookmarked) AppMenuVisual(R.drawable.ic_ui_menu_bookmark_on, "已添加", true) else AppMenuVisual(R.drawable.ic_ui_menu_add_bookmark, "添加书签")
            8 -> if (desktopOn) AppMenuVisual(R.drawable.ic_ui_menu_desktop_on, "手机模式", true) else AppMenuVisual(R.drawable.ic_ui_menu_desktop, "电脑模式")
            9 -> AppMenuVisual(R.drawable.ic_ui_menu_tools, "工具箱")
            10 -> AppMenuVisual(R.drawable.ic_ui_menu_settings, "设置")
            11 -> AppMenuVisual(R.drawable.ic_ui_menu_find, "页内查找")
            12 -> item(R.drawable.ic_ui_menu_save, "保存")
            13 -> AppMenuVisual(R.drawable.ic_ui_menu_offline, "离线页面")
            14 -> item(R.drawable.ic_ui_menu_translate, "翻译")
            15 -> AppMenuVisual(R.drawable.ic_ui_menu_source, "源码")
            16 -> if (prefs.fullscreen) AppMenuVisual(R.drawable.ic_ui_menu_fullscreen_exit, "关闭全屏", true) else AppMenuVisual(R.drawable.ic_ui_menu_fullscreen, "全屏")
            17 -> if (imageOn) AppMenuVisual(R.drawable.ic_ui_menu_image_mode, "有图模式", true) else AppMenuVisual(R.drawable.ic_ui_menu_image_mode, "无图模式")
            18 -> AppMenuVisual(R.drawable.ic_ui_menu_resource, "资源嗅探")
            19 -> AppMenuVisual(R.drawable.ic_ui_menu_useragent, "浏览器标识")
            20 -> AppMenuVisual(R.drawable.ic_ui_menu_network_log, "网络日志")
            23 -> item(R.drawable.ic_ui_menu_mark_ad, "标记广告")
            24 -> AppMenuVisual(R.drawable.ic_ui_reload, "刷新网页")
            25 -> AppMenuVisual(R.drawable.ic_ui_menu_scan, "扫描二维码")
            26 -> AppMenuVisual(R.drawable.ic_ui_menu_site_conf, "网站设定")
            27 -> AppMenuVisual(R.drawable.ic_ui_menu_scripts, "脚本")
            28 -> if (prefs.adblockEnabled) AppMenuVisual(R.drawable.ic_ui_menu_adblock, "关闭拦截", true) else AppMenuVisual(R.drawable.ic_ui_menu_adblock, "广告拦截")
            29 -> item(R.drawable.ic_ui_menu_font_size, "字体大小")
            30 -> AppMenuVisual(R.drawable.ic_ui_menu_rotation, "屏幕方向")
            31 -> AppMenuVisual(R.drawable.ic_ui_menu_clear_data, "清除数据")
            32 -> AppMenuVisual(R.drawable.ic_ui_menu_print, "打印/PDF")
            33 -> item(R.drawable.ic_ui_menu_read_aloud, "朗读网页")
            34 -> AppMenuVisual(R.drawable.ic_ui_menu_add_to_home, "添加到桌面")
            35 -> AppMenuVisual(R.drawable.ic_ui_menu_customize, "定制菜单")
            36 -> AppMenuVisual(R.drawable.ic_ui_menu_reader, "阅读模式")
            37 -> AppMenuVisual(R.drawable.ic_ui_menu_open_with, "其它应用打开")
            38 -> AppMenuVisual(R.drawable.ic_ui_menu_game_mode, "游戏模式")
            39 -> AppMenuVisual(R.drawable.ic_ui_menu_ai, "AI")
            40 -> if (favorite) AppMenuVisual(R.drawable.ic_ui_menu_add_favorite_on, "已添加", true) else AppMenuVisual(R.drawable.ic_ui_menu_add_favorite, "添加主页收藏")
            41 -> AppMenuVisual(R.drawable.ic_ui_menu_report, "举报网站")
            else -> AppMenuVisual(R.drawable.ic_ui_menu_settings, "功能 $id")
        }
    }

    private fun showMainMenu() {
        val tab = current ?: return
        dismissSiteInfo(immediate = true)
        dismissTabsOverlay(immediate = true)
        if (editing) endEditing()

        val displayed = MenuConfigStore(this).displayedMenus()
            .filter { AppMenuCatalog.find(it) != null }
            .distinct()
        val items = displayed.map { it to appMenuVisual(it) }
        val pages = kotlin.math.ceil(items.size / 10.0).toInt().coerceAtLeast(1)
        val pal = palette()
                
        // 5x2 grid (GridLayoutManager span 2, orientation HORIZONTAL + PagerSnapHelper), page
        // dots and a 48dp footer whose Space/customize/close weights are 3:1:1.
        //

        // stack to the top = Vela prefs.toolbarBottom == false.  Top variant:
                
        // children reversed footer -> dots -> grid, close chevron rotated 180 degrees.
        val topMenu = !prefs.toolbarBottom
        val s = showPlainSheet(
            surface = appMenuSurface(pal),
            top = topMenu,
            widthPx = AppMotion.menuSheetWidth(this, topMenu)
        )
        var page = 0
        val pageWidth = resources.displayMetrics.widthPixels
        val dots = mutableListOf<View>()
        fun updateDots() {
            for ((i, d) in dots.withIndex()) {
                (d.background as? android.graphics.drawable.GradientDrawable)?.setColor(
                    if (i == page) pal.dotActive else pal.dotInactive
                )
            }
        }
        lateinit var pager: android.widget.HorizontalScrollView
        fun snapTo(p: Int, smooth: Boolean = true) {
            val target = p.coerceIn(0, pages - 1)
            if (target != page) {
                page = target
                updateDots()
            }
            if (smooth) pager.smoothScrollTo(target * pageWidth, 0) else pager.scrollTo(target * pageWidth, 0)
        }
        fun makePage(p: Int): LinearLayout {
            val pageCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(pageWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val chunk = items.drop(p * 10).take(10)
                        
            // column by column: top 0..4, bottom 5..9).
            for (row in 0 until 2) {
                val rowView = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (col in 0 until 5) {
                    val idx = row * 5 + col
                    val item = chunk.getOrNull(idx)
                    val tile = TextView(this).apply {
                        gravity = Gravity.CENTER
                        textSize = 11f
                        setTextColor(pal.text)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setLines(2)
                        setPadding(dp(5), dp(15), dp(5), dp(15))
                        includeFontPadding = false
                        foreground = ripple(false)
                        if (item != null) {
                            val v = item.second
                            text = v.label
                            contentDescription = v.label
                                                        
                            alpha = if (v.enabled) 1f else 0.35f
                            isEnabled = v.enabled
                            val d = tintedDrawable(v.icon, pal.icon, 26)
                            setCompoundDrawables(null, d, null, null)
                            compoundDrawablePadding = dp(2)
                            if (v.enabled) setOnClickListener {
                                if (item.first == 9) {
                                                                        
                                    // affordance and advances the paged grid (wrapping to page 0)
                                                                        
                                    val next = (page + 1) % pages
                                    snapTo(next)
                                } else {
                                    s.dismiss()
                                    performAppMenuAction(item.first)
                                }
                            }
                        } else {
                            isEnabled = false
                            alpha = 0f
                        }
                    }
                    rowView.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                pageCol.addView(rowView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            return pageCol
        }
        val pagesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in 0 until pages) pagesRow.addView(makePage(p))

        pager = object : android.widget.HorizontalScrollView(this) {
            override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
                val handled = super.onTouchEvent(ev)
                if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) {
                    postDelayed({
                        if (width > 0) snapTo(((scrollX + width / 2) / width))
                    }, 60)
                }
                return handled
            }

            override fun fling(velocityX: Int) {
                if (width <= 0) {
                    super.fling(velocityX)
                    return
                }
                snapTo(if (velocityX > 0) page + 1 else page - 1)
            }
        }.apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(pagesRow, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            setOnScrollChangeListener { _, scrollX, _, _, _ ->
                if (width > 0) {
                    val np = ((scrollX + width / 2) / width).coerceIn(0, pages - 1)
                    if (np != page) {
                        page = np
                        updateDots()
                    }
                }
            }
        }
        val pagerLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        
            // margin; in the bottom variant our slightly shorter indicator block lands 3px high,
            // so the existing 10dp keeps that pixel alignment. Top variant follows ks (12dp).
            topMargin = if (topMenu) dp(12) else dp(10)
        }

        val indicator = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(2))
        }
        for (i in 0 until pages) {
            val dot = View(this).apply {
                background = roundBg(pal.dotInactive, dp(2f))
                layoutParams = LinearLayout.LayoutParams(dp(4), dp(4)).apply { leftMargin = dp(2); rightMargin = dp(2) }
            }
            dots.add(dot)
            indicator.addView(dot)
        }
        updateDots()
        val indicatorLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        val footer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        footer.addView(Space(this), LinearLayout.LayoutParams(0, dp(48), 3f))
        val customize = ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_footer_customize); setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13)); scaleType = ImageView.ScaleType.FIT_CENTER
            setForeground(ripple(true)); contentDescription = "定制菜单"
            setOnClickListener { s.dismiss(); openMenuCustomizer() }
        }
        footer.addView(customize, LinearLayout.LayoutParams(0, dp(48), 1f))
        val close = ImageView(this).apply {
                        
            setImageResource(R.drawable.ic_ui_footer_collapse); setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13)); scaleType = ImageView.ScaleType.FIT_CENTER
            setForeground(ripple(true)); contentDescription = "关闭"
                        
            // rotated 180 degrees so it points up (dismiss direction).
            rotation = if (topMenu) 180f else 0f
            setOnClickListener { s.dismiss() }
        }
        footer.addView(close, LinearLayout.LayoutParams(0, dp(48), 1f))
        val footerLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
                
        // otherwise grid -> dots -> footer (the menu slides from the side the toolbar is on).
        if (topMenu) {
            s.body.addView(footer, footerLp)
            s.body.addView(indicator, indicatorLp)
            s.body.addView(pager, pagerLp)
        } else {
            s.body.addView(pager, pagerLp)
            s.body.addView(indicator, indicatorLp)
            s.body.addView(footer, footerLp)
        }
    }

    private fun performAppMenuAction(id: Int) {
        val tab = current
        when (id) {
            1 -> toggleNight()
            2 -> openLibrary("bookmarks")
            3 -> openLibrary("history")
            4 -> openLibrary("downloads")
            5 -> if (prefs.incognito || tab?.incognito == true) exitIncognito() else enterIncognito()
            6 -> sharePage()
            7 -> openBookmarkDialogForCurrent()
            8 -> toggleDesktop()
            9 -> showToolsSheet()
            10 -> startActivity(Intent(this, SettingsActivity::class.java))
            11 -> showFind()
            12 -> savePage()
            13 -> toast("离线页面需要保存网页后查看，当前版本可先使用「保存」")
            14 -> translatePage()
            15 -> if (tab != null && !tab.isHome) tab.viewSource() else toast("请先打开网页")
            16 -> setFullscreenMode(!prefs.fullscreen)
            17 -> toggleImages()
            18 -> showNetworkLog()
            19 -> chooseUserAgentForCurrent()
            20 -> showNetworkLog()
            23 -> toast("标记广告：当前版本暂未提供该功能")
            24 -> reloadOrStop()
            25 -> toast("扫描二维码：当前版本暂未提供该功能")
            26 -> showSiteSettings()
            27 -> startActivity(Intent(this, ScriptsActivity::class.java))
            28 -> toggleAdblockForCurrent()
            29 -> chooseFontSizeForCurrent()
            30 -> chooseOrientation()
            31 -> confirmClearBrowsingData()
            32 -> printPage()
            33 -> startOrStopTts()
            34 -> addToHomeScreen()
            35 -> openMenuCustomizer()
            36 -> toggleReader()
            37 -> openExternal()
            38 -> toast("游戏模式：当前版本暂未提供该功能")
            39 -> toast("AI 功能：当前版本暂未提供该功能")
            40 -> toggleFavorite()
            41 -> toast("举报网站：当前版本暂未提供该功能")
            else -> toast("功能 $id")
        }
    }

    private fun openMenuCustomizer() {
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .putExtra(SettingsActivity.KEY_PAGE, SettingsActivity.PAGE_MENU_EDITOR)
        )
    }

    private fun openBookmarkDialogForCurrent() {
        val tab = current
        val normal = tab != null && !tab.isHome && UrlTools.isHttp(tab.url)
        val existing = if (normal) library.findBookmark(tab!!.url) else null
        showAppBookmarkDialog(
            library = library,
            bookmark = existing,
            initialTitle = existing?.title ?: if (normal) tab!!.title else "",
            initialUrl = existing?.url ?: if (normal) tab!!.url else "https://",
            initialFolderId = existing?.folderId ?: "root",
            onSaved = { _, _ -> homeView.refresh(); updateChrome() },
            onDeleted = { homeView.refresh(); updateChrome() }
        )
    }

    private fun toggleImages() {
        val tab = current ?: return
        if (tab.isHome) { prefs.imagesEnabled = !prefs.imagesEnabled; toast(if (prefs.imagesEnabled) "已开启图片加载" else "已关闭图片加载"); return }
        val host = UrlTools.host(tab.url)
        val target = !tab.effectiveImages()
        prefs.siteConfigs.update(host) { it.setEnabled(true); it.setImages(target) }
        tab.applySettings(tab.url)
        tab.reload()
        toast(if (target) "已为此网站开启图片" else "已为此网站关闭图片")
    }

    private fun chooseUserAgentForCurrent() {
        val tab = current ?: return
        if (tab.isHome) { toast("请先打开网页"); return }
        val host = UrlTools.host(tab.url)
        if (host.isEmpty()) { toast("请先打开网页"); return }
        val items = UaPresets.LIST.map { it.name to (if (it.id == 0) "跟随默认设置" else it.ua.take(54) + "…") } + ("自定义" to "手动输入 User-Agent")
        val choice = prefs.siteConfigs.get(host)?.uaChoice ?: SiteConfig.DEFAULT_UA
        val cur = when {
            choice == SiteConfig.CUSTOM_UA -> UaPresets.LIST.size
            choice == SiteConfig.DEFAULT_UA -> 0
            choice == 0 -> 0
            else -> UaPresets.LIST.indexOfFirst { it.id == -choice }.let { if (it < 0) 0 else it }
        }
        pickSheet("浏览器标识", items, current = cur) { i ->
            if (i == UaPresets.LIST.size) {
                inputDialog("自定义浏览器标识", prefs.siteConfigs.get(host)?.customUa ?: "", "Mozilla/5.0 …") { text ->
                    if (text.isNotBlank()) {
                        prefs.siteConfigs.update(host) {
                            it.setEnabled(true); it.uaChoice = SiteConfig.CUSTOM_UA; it.customUa = text.trim()
                            it.setBoth(SiteConfig.DESKTOP, false)
                        }
                        tab.applySettings(tab.url); tab.reload()
                    }
                }
            } else {
                val ip = UaPresets.LIST[i]
                prefs.siteConfigs.update(host) {
                    it.setEnabled(true); it.customUa = null
                    if (ip.id == 0) {
                        it.uaChoice = SiteConfig.DEFAULT_UA
                    } else {
                        it.uaChoice = -ip.id
                        it.setBoth(SiteConfig.DESKTOP, ip.id == UaPresets.WINDOWS_CHROME_ID)
                    }
                }
                tab.applySettings(tab.url); tab.reload()
                toast("浏览器标识：${ip.name}")
            }
        }
    }

    private fun toggleAdblockForCurrent() {
        val tab = current ?: return
        if (tab.isHome) { prefs.adblockEnabled = !prefs.adblockEnabled; toast(if (prefs.adblockEnabled) "已开启广告拦截" else "已关闭广告拦截"); adblock.reload(); return }
        val host = UrlTools.host(tab.url)
        if (host.isEmpty()) return
        val target = !tab.effectiveAdblock(tab.url)
        prefs.siteConfigs.update(host) { it.setEnabled(true); it.setAdblock(target) }
        tab.reload()
        toast(if (target) "已为此网站开启广告拦截" else "已为此网站关闭广告拦截")
    }

    private fun chooseFontSizeForCurrent() {
        val tab = current ?: return
        if (tab.isHome) return
        val host = UrlTools.host(tab.url)
        if (host.isEmpty()) return
        val options = listOf("跟随全局" to null, "80%" to 80, "90%" to 90, "100%" to 100, "110%" to 110, "120%" to 120, "130%" to 130, "150%" to 150)
        val cur = prefs.siteConfigs.get(host)?.textSize?.takeIf { it > 0 }
        pickSheet("字体大小", options.map { it.first to null }, current = options.indexOfFirst { it.second == cur }) { i ->
            val v = options[i].second
            prefs.siteConfigs.update(host) {
                if (v == null) it.textSize = 0 else { it.textSize = v; it.setEnabled(true) }
            }
            tab.applySettings(tab.url)
            toast("字体大小已保存")
        }
    }

    private fun confirmClearBrowsingData() {
        confirm("清除浏览数据", "将清除浏览历史、Cookies、缓存与网站数据。书签、脚本和下载文件会保留。", "清除") {
            library.clearHistory()
            try {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                android.webkit.WebViewDatabase.getInstance(this).clearFormData()
                android.webkit.WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword()
                current?.webView?.clearCache(true)
            } catch (_: Exception) { }
            homeView.refresh()
            toast("浏览数据已清除")
        }
    }

    private fun addToHomeScreen() {
        val tab = current ?: return
        if (tab.isHome || tab.url.isBlank()) { toast("请先打开网页"); return }
        try {
            val sc = getSystemService(android.content.pm.ShortcutManager::class.java)
            if (sc == null || !sc.isRequestPinShortcutSupported) { toast("系统不支持添加桌面快捷方式"); return }
            val intent = Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(tab.url)
            }
            val info = android.content.pm.ShortcutInfo.Builder(this, "vela-" + System.currentTimeMillis())
                .setShortLabel(tab.title.ifBlank { UrlTools.displayName("", tab.url) }.take(12))
                .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_launcher_fg))
                .setIntent(intent)
                .build()
            sc.requestPinShortcut(info, null)
            toast("已请求添加到桌面")
        } catch (e: Exception) { toast("无法添加到桌面：${e.localizedMessage ?: ""}") }
    }

    private fun showToolsSheet() {
        val s = showSheet("工具箱")
        val pal = s.pal
        fun add(icon: Int, label: String, sub: String? = null, action: () -> Unit) {
            s.body.addView(rowView(iconCircle(icon, 38, pal.text, pal.chip, 20), label, sub, chevron(pal), RowOpts(onClick = { s.dismiss(); action() })),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        add(R.drawable.ic_headphones, if (ttsBar.visibility == View.VISIBLE) "停止朗读" else "朗读网页") { startOrStopTts() }
        add(R.drawable.ic_phone, "屏幕方向", "自动 / 竖屏 / 横屏") { chooseOrientation() }
        add(R.drawable.ic_info, "页面信息") { current?.takeIf { !it.isHome }?.requestPageInfo { json -> onPageInfo(json) } ?: toast("请先打开网页") }
        add(R.drawable.ic_code, "查看源码") { current?.takeIf { !it.isHome }?.viewSource() ?: toast("请先打开网页") }
        add(R.drawable.ic_save, "保存网页") { savePage() }
        add(R.drawable.ic_print, "打印 / 保存为 PDF") { printPage() }
        add(R.drawable.ic_translate, "翻译网页") { translatePage() }
        add(R.drawable.ic_script, "网络日志", "本页加载的资源") { showNetworkLog() }
        add(R.drawable.ic_globe, "网站设定") { showSiteSettings() }
        s.body.addView(Space(this), LinearLayout.LayoutParams(1, dp(4)))
    }

    private fun chooseOrientation() {
        val labels = listOf("自动旋转" to "跟随系统", "竖屏锁定" to "Portrait", "横屏锁定" to "Landscape")
        pickSheet("屏幕方向", labels) { i ->
            requestedOrientation = when (i) {
                1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            toast("屏幕方向：${labels[i].first}")
        }
    }

    private fun toggleFavorite() {
        val tab = current ?: return
        if (tab.isHome || tab.url.isBlank()) { toast("请先打开网页"); return }
        val now = library.toggleFavorite(tab.title, tab.url)
        homeView.refresh()
        toast(if (now) "已添加到主页收藏" else "已取消主页收藏")
    }

    private fun toggleNight() {
        val tab = current ?: return
        if (tab.isHome) {
            prefs.nightMode = if (prefs.nightMode == 1) 0 else 1
            toast(if (prefs.nightMode == 1) "已开启夜间模式" else "已关闭夜间模式")
            for (t in tabs) if (!t.isHome) t.applyNight()
            return
        }
        val host = UrlTools.host(tab.url)
        val target = !tab.effectiveNight()
        prefs.siteConfigs.update(host) { it.night = if (target) 1 else 0 }
        tab.applyNight(target)
        toast(if (target) "已为此网站开启夜间模式" else "已为此网站关闭夜间模式")
    }

    private fun toggleDesktop() {
        val tab = current ?: return
        if (tab.isHome) {
            prefs.desktopDefault = !prefs.desktopDefault
            toast(if (prefs.desktopDefault) "默认使用电脑模式" else "默认使用手机模式")
            return
        }
        val host = UrlTools.host(tab.url)
        val target = !tab.effectiveDesktop()
        prefs.siteConfigs.update(host) {
            it.setEnabled(true)
            it.setDesktop(target)
            if (target) it.uaChoice = SiteConfig.DEFAULT_UA
        }
        tab.applySettings(tab.url)
        tab.reload()
        toast(if (target) "已为此网站开启电脑模式" else "已为此网站关闭电脑模式")
    }

    private fun toggleReader() {
        val tab = current ?: return
        if (tab.isHome) { toast("请先打开网页"); return }
        if (tab.readerMode) {
            val original = tab.originalUrl
            tab.readerMode = false
            tab.loadUrl(original)
            toast("已退出阅读模式")
        } else tab.enterReader()
    }

    private fun shareText(title: String, url: String) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, if (title.isBlank()) url else "$title\n$url")
            }
            startActivity(Intent.createChooser(send, "分享"))
        } catch (_: Exception) { toast("没有可用于分享的应用") }
    }

    private fun sharePage() {
        val tab = current ?: return
        if (tab.isHome || tab.url.isBlank()) { toast("请先打开网页"); return }
        shareText(tab.title, tab.url)
    }

    private fun openExternal() {
        val tab = current ?: return
        if (tab.isHome || tab.url.isBlank()) { toast("请先打开网页"); return }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tab.url)))
        } catch (_: Exception) { toast("没有可用于打开此链接的应用") }
    }

    private fun savePage() {
        val tab = current ?: return
        if (tab.isHome) { toast("请先打开网页"); return }
        tab.evaluate(PageScripts.SOURCE_JS) { raw ->
            val source = BrowserTab.decodeJsString(raw)
            runOnUiThread {
                if (source.isBlank()) { toast("无法获取网页内容"); return@runOnUiThread }
                val name = UrlTools.fileSafe(tab.title.ifBlank { "网页" }) + ".html"
                val bytes = source.toByteArray(Charsets.UTF_8)
                val rec = downloads.saveBytes(name, "text/html", bytes, tab.url, tab.title)
                if (rec != null) toast("网页已保存到 下载/Vela/${rec.fileName}") else toast("保存失败")
            }
        }
    }

    private fun printPage() {
        val tab = current ?: return
        if (tab.isHome) { toast("请先打开网页"); return }
        try {
            val pm = getSystemService(PrintManager::class.java)
            val adapter = tab.webView.createPrintDocumentAdapter("Vela-" + UrlTools.fileSafe(tab.title.ifBlank { "page" }))
            pm.print("Vela", adapter, PrintAttributes.Builder().build())
        } catch (e: Exception) {
            toast("无法打印：${e.localizedMessage ?: ""}")
        }
    }

    private fun translatePage() {
        val tab = current ?: return
        if (tab.isHome || tab.url.isBlank()) { toast("请先打开网页"); return }
        val url = "https://translate.google.com/translate?sl=auto&tl=${Locale.getDefault().language}&u=" + Uri.encode(tab.url)
        newTab(url)
    }

    private fun showNetworkLog() {
        dismissSiteInfo()
        val tab = current ?: return
        val items = synchronized(tab.resources) { tab.resources.toList() }
        val pal = palette()
        val s = showSheet("网络日志")
        s.body.addView(TextView(this).apply {
            text = if (items.isEmpty()) "这个页面没有网络日志。" else "本页共加载 ${items.size} 个资源"
            textSize = 13f; setTextColor(pal.muted); setPadding(dp(14), dp(6), dp(14), dp(8))
        })
        val scroll = android.widget.ScrollView(this).apply { isFillViewport = false }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (u in items.asReversed()) {
            val tv = TextView(this).apply {
                text = u
                textSize = 12f
                setTextColor(pal.text)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setTextIsSelectable(true)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.MIDDLE
            }
            col.addView(tv)
        }
        scroll.addView(col)
        scroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340))
        s.body.addView(scroll)
        s.body.addView(textButton("复制全部", pal.accent) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("网络日志", items.joinToString("\n")))
            toast("已复制网络日志")
        })
    }

    // =====================================================================================
    // Site settings
    // =====================================================================================

    private fun showSiteSettings() {
        val tab = current ?: return
        if (tab.isHome || UrlTools.host(tab.url).isEmpty()) { toast("请先打开网页"); return }
        startActivity(Intent(this, SiteConfigActivity::class.java)
            .putExtra(SiteConfigActivity.EXTRA_DOMAIN, UrlTools.host(tab.url)))
    }

    // =====================================================================================
        
    // =====================================================================================

    private fun showSiteInfo() {
        val tab = current ?: return
        val url = tab.url.trim()
        val host = UrlTools.host(url)
        if (tab.isHome || host.isEmpty() || !UrlTools.isHttp(url)) {
            if (tab.isHome) startEditing() else toast("请先打开网页")
            return
        }
        dismissSiteInfo(immediate = true)
        dismissTabsOverlay(immediate = true)
        if (editing) endEditing()
        val pal = palette()
        val certificate = try { tab.webView.certificate } catch (_: Throwable) { null }
                
        // sandboxed renderer dies (the TCG emulator case).  Keep the HTTPS presentation and
                
        val secure = url.startsWith("https://", ignoreCase = true)
        val siteEnabled = prefs.siteConfigs.get(host)?.isEnabled() == true
        val readerMode = tab.readerMode

        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            setOnClickListener { dismissSiteInfo() }
        }
                
        // fade independently from the sheet's own alpha/translationY animation. It only spans
        // the content area because the overlay is inset 48dp below the toolbar / above the bar.
        val scrim = View(this).apply {
            setBackgroundColor(0x1F000000)
            isClickable = false
        }
        overlay.addView(scrim, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = AppPanelDrawable(pal.sheet, 0f, dp(AppDims.SHEET_RADIUS_DP).toFloat())
            isClickable = true
            setOnClickListener { /* consume taps on the sheet */ }
        }

        val header = RelativeLayout(this)
        val qrIcon = ImageView(this).apply {
            id = View.generateViewId()
            contentDescription = "二维码"
            setImageResource(R.drawable.ic_ui_site_qrcode)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = ripple(false)
            setOnClickListener {
                dismissSiteInfo()
                showSiteQr(url)
            }
        }
        header.addView(qrIcon, RelativeLayout.LayoutParams(dp(48), dp(48)).apply {
            addRule(RelativeLayout.ALIGN_PARENT_END)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })

        val historyIcon = ImageView(this).apply {
            id = View.generateViewId()
            contentDescription = "历史"

            setImageResource(R.drawable.ic_ui_menu_history)
            setColorFilter(pal.icon)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = ripple(false)
            setOnClickListener {
                dismissSiteInfo()
                // d.f.a -> d.ka(): HISTORY_CACHE query = current host, then open history.
                openLibrary("history", host)
            }
        }
        header.addView(historyIcon, RelativeLayout.LayoutParams(dp(48), dp(48)).apply {
            addRule(RelativeLayout.LEFT_OF, qrIcon.id)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })

        val urlView = TextView(this).apply {
            id = View.generateViewId()
            val shownUrl = url
            val styled = SpannableString(shownUrl)
                        
            if (secure && shownUrl.startsWith("http", ignoreCase = true) && shownUrl.length >= 5) {
                styled.setSpan(
                    ForegroundColorSpan(0xFF238E45.toInt()), 0, 5,
                    Spanned.SPAN_EXCLUSIVE_INCLUSIVE
                )
            }
            val scheme = shownUrl.indexOf("://")
            if (scheme >= 0) {
                val hostStart = scheme + 3
                val hostEnd = shownUrl.indexOf('/', hostStart)
                if (hostEnd > hostStart) {
                    styled.setSpan(
                        ForegroundColorSpan(pal.text), hostStart, hostEnd,
                        Spanned.SPAN_EXCLUSIVE_INCLUSIVE
                    )
                }
            }
            text = styled
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.muted)
            setLineSpacing(dp(2).toFloat(), 1f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPaddingRelative(dp(4), dp(2), dp(4), dp(2))
            var expanded = false
            setOnClickListener {
                                
                expanded = !expanded
                if (expanded) {
                    val lines = minOf(12, maxOf(3, kotlin.math.ceil(shownUrl.length / 40.0).toInt()))
                    maxLines = lines
                    setTextSize(
                        TypedValue.COMPLEX_UNIT_SP,
                        when {
                            lines >= 8 -> 12f
                            lines >= 5 -> 13f
                            else -> 14f
                        }
                    )
                } else {
                    maxLines = 2
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                }
            }
            setOnLongClickListener {
                                
                try {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("链接", shownUrl))
                    toast("已复制文本")
                } catch (_: Exception) { }
                true
            }
        }
        header.addView(urlView, RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.LEFT_OF, historyIcon.id)
            marginStart = dp(12)
            bottomMargin = dp(8)
        })

        val titleView = TextView(this).apply {
            id = View.generateViewId()
            text = tab.title.trim().ifEmpty { "无标题" }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(pal.text)
            setLineSpacing(dp(2).toFloat(), 1f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = true
            setPaddingRelative(dp(16), dp(12), dp(4), dp(2))
        }
        header.addView(titleView, RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.LEFT_OF, historyIcon.id)
        })
        (urlView.layoutParams as RelativeLayout.LayoutParams).apply {
            addRule(RelativeLayout.BELOW, titleView.id)
        }
        panel.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        fun addRow(label: String, action: () -> Unit) {
            val row = TextView(this).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.accent)
                setLines(1)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextDirection(View.TEXT_DIRECTION_LOCALE)
                setPaddingRelative(dp(16), dp(12), dp(16), dp(12))
                background = ripple(false)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dismissSiteInfo()
                    action()
                }
            }
            panel.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        if (secure) addRow("查看证书") { showCertificateInfo(certificate) }
        addRow("查看 Cookies") { showSiteCookies(url, host) }
        addRow(if (siteEnabled) "网站设定 (已启用)" else "网站设定") { showSiteSettings() }
        if (prefs.scriptsEnabled) addRow("查看脚本") {
            startActivity(Intent(this, ScriptsActivity::class.java).putExtra("site_url", url))
        }
        if (readerMode) addRow("关闭阅读模式") { toggleReader() }

        overlay.addView(panel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
        ))
                
        // add to the inset root with 48dp margins so neither bar is covered or dimmed.
        root.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ).apply {
            topMargin = dp(48)
            bottomMargin = dp(48)
        })
        siteInfoOverlay = overlay
        siteInfoPanel = panel

        panel.alpha = 0f
        panel.translationY = -120f
        panel.animate().alpha(1f).translationY(0f).setDuration(160L)
            .setInterpolator(AppInterpolators.LinearOutSlowIn).start()
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(160L)
            .setInterpolator(AppInterpolators.LinearOutSlowIn).start()
    }

    private fun dismissSiteInfo(immediate: Boolean = false) {
        val v = siteInfoOverlay ?: return
        siteInfoOverlay = null
        val p = siteInfoPanel
        siteInfoPanel = null
        v.isClickable = false
        v.setOnClickListener(null)
        if (p == null || immediate) {
            (v.parent as? ViewGroup)?.removeView(v)
            return
        }
        disableViewTreeForOverlayExit(p)
        val scrim = (v as? ViewGroup)?.getChildAt(0)
        scrim?.animate()?.cancel()
        scrim?.animate()?.alpha(0f)?.setDuration(160L)
            ?.setInterpolator(AppInterpolators.FastOutLinearIn)?.start()
        p.animate().cancel()
        p.animate().alpha(0f).translationY(-120f).setDuration(160L)
            .setInterpolator(AppInterpolators.FastOutLinearIn)
            .withEndAction { (v.parent as? ViewGroup)?.removeView(v) }
            .start()
    }

    /**
     * A sheet that is sliding/fading out must already be inert: disable every descendant so a
     * leftover row/favicon/button cannot fire while the 160ms exit animation is still on screen.
     */
    private fun disableViewTreeForOverlayExit(view: View) {
        view.isEnabled = false
        view.isClickable = false
        view.isLongClickable = false
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) disableViewTreeForOverlayExit(view.getChildAt(i))
        }
    }

    private fun showSiteQr(url: String) {
        if (url.length > 1024) {
            AppToast.show(this, "链接太长，无法生成二维码", 3500L, "复制链接") {
                try {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("链接", url))
                    toast("已复制文本")
                } catch (_: Exception) { }
            }
        } else {
            toast("生成二维码：当前版本暂未提供该功能")
        }
    }

    // =====================================================================================
    // Incognito
    // =====================================================================================
    private fun enterIncognito() {
        if (prefs.incognito) return
        persistTabs()
        val normalSnaps = tabs.filter { !it.incognito && !it.isHome && UrlTools.isHttp(it.url) }.map { TabSnapshot(it.url, it.title) }
        library.saveTabs(normalSnaps)
        val old = tabs.toList()
        tabs.clear(); current = null
        browserContainer.removeAllViews()
        for (t in old) t.destroy()
        prefs.incognito = true
        // Persist normal-mode cookies before entering incognito.  The shared WebView cookie
        // jar is kept intact; incognito tabs merely refuse to read or write cookies.
        try { CookieManager.getInstance().flush() } catch (_: Exception) { }
        clearIncognitoCache()
        newTab(null, incognito = true, select = true)
        bounceTabsButton()
        toast("已进入隐身模式，不会保存历史、搜索记录和 Cookies")
    }

    private fun exitIncognito() {
        if (!prefs.incognito) return
        appAlert("退出隐身浏览", "退出后将关闭所有隐身标签页，并清除隐身期间的缓存。", positive = "退出", negative = "取消", onPositive = {
                val old = tabs.toList()
                tabs.clear(); current = null
                browserContainer.removeAllViews()
                for (t in old) t.destroy()
                prefs.incognito = false
                clearIncognitoCache()
                val snaps = library.loadTabs().filter { UrlTools.isHttp(it.url) }
                if (snaps.isEmpty()) newTab(null, incognito = false, select = true)
                else {
                    for (sn in snaps) newTab(sn.url, incognito = false, select = false)
                    selectTab(tabs[0])
                }
                toast("已退出隐身模式")
        })
    }

    /**
     * Drops only the shared HTTP cache.  Cookie jars, WebStorage, form data and HTTP auth
     * credentials still belong to normal mode and must survive an incognito session.
     * Incognito tabs neither send nor store cookies, and have DOM storage disabled.
     */
    private fun clearIncognitoCache() {
        try {
            // A bare WebView keeps the default WebViewClient (which would abort the process
            // if the shared renderer died), so install a safe client and destroy it at once.
            val wv = WebView(this).apply {
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean = true
                }
            }
            wv.clearCache(true)
            wv.destroy()
        } catch (_: Exception) { }
    }

    // =====================================================================================
    // Tabs panel
    // =====================================================================================

    private fun showTabsPanel() {
        dismissSiteInfo(immediate = true)
        if (editing) endEditing()
        if (tabs.isEmpty()) return
        dismissTabsOverlay(immediate = true)
        val pal = palette()
                
        // address row and the five-key bar at the top = !prefs.toolbarBottom).  The default
                
        val topAnchored = !prefs.toolbarBottom
        val browserHeight = if (contentHost.height > 0) contentHost.height else resources.displayMetrics.heightPixels - dp(48) - dp(96)
                
        // itself is the content host minus 16dp (d.java passes that as "max_height").
        val maxListHeight = (browserHeight - dp(16) - dp(48) - dp(16)).coerceAtLeast(dp(48))
                
        val controller = AppTabsPanel(
            activity = this,
            pal = pal,
            topAnchored = topAnchored,
            maxListHeight = maxListHeight,
            tabs = tabs,
            currentTab = { current },
            onSelect = { tab -> dismissTabsOverlay(); selectTab(tab) },
            onIconClick = { tab -> dismissTabsOverlay(); showTabActions(tab) },
            onShowActions = { tab -> showTabActions(tab) },
            onClose = { tab -> closeTab(tab) },
            onNewTab = { dismissTabsOverlay(); newTab(null, select = true) },
            onOrderChanged = { order ->

                tabs.clear()
                tabs.addAll(order)
                persistTabs()
                updateTabsBadge()
                if (current != null) updateChrome()
            }
        )
        controller.setDismissRequested { dismissTabsOverlay() }
        val overlay = controller.overlay
        val panel = controller.panel
        contentHost.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        tabsOverlay = overlay
        tabsPanel = panel
        tabsPanelController = controller
        tabsPanelAtTop = topAnchored

        // sheet -120px), linear_out_slow_in; the 12% scrim fades independently.
        val from = if (topAnchored) -120f else 120f
        panel.alpha = 0f
        panel.translationY = from
        panel.animate().alpha(1f).translationY(0f).setDuration(160L)
            .setInterpolator(AppInterpolators.LinearOutSlowIn).start()
        val scrim = controller.scrim
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(160L)
            .setInterpolator(AppInterpolators.LinearOutSlowIn).start()
    }

    private fun dismissTabsOverlay(immediate: Boolean = false) {
        val v = tabsOverlay ?: return
        val controller = tabsPanelController
        val p = tabsPanel
        tabsOverlay = null
        tabsPanel = null
        tabsPanelController = null
        v.isClickable = false
        v.setOnClickListener(null)
        if (controller != null && (immediate || p == null)) {
            controller.release()
        }
        if (p == null || immediate) {
            (v.parent as? ViewGroup)?.removeView(v)
            return
        }
        disableViewTreeForOverlayExit(p)
        val scrim = (v as? ViewGroup)?.getChildAt(0)
        scrim?.animate()?.cancel()
        scrim?.animate()?.alpha(0f)?.setDuration(160L)
            ?.setInterpolator(AppInterpolators.FastOutLinearIn)?.start()
        p.animate().cancel()
        val to = if (tabsPanelAtTop) -120f else 120f
        p.animate().alpha(0f).translationY(to).setDuration(160L)
            .setInterpolator(AppInterpolators.FastOutLinearIn)
            .withEndAction {
                controller?.release()
                (v.parent as? ViewGroup)?.removeView(v)
            }
            .start()
    }

    private fun showTabActions(tab: BrowserTab) {
        val s = showSheet(tab.title.ifBlank { "新标签页" })
        val pal = s.pal
        fun add(icon: Int, label: String, action: () -> Unit) {
            s.body.addView(rowView(iconCircle(icon, 36, pal.text, pal.chip, 19), label, null, null, RowOpts(onClick = { s.dismiss(); action() })),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        add(R.drawable.ic_add, "复制标签页") { selectTab(tab); newTab(if (tab.isHome) null else tab.url) }
        add(R.drawable.ic_close, "关闭标签页") { closeTab(tab) }
        add(R.drawable.ic_tabs, "关闭其它标签页") {
            for (t in tabs.toList()) if (t !== tab) { (t.webView.parent as? ViewGroup)?.removeView(t.webView); t.destroy() }
            tabs.clear(); tabs.add(tab); selectTab(tab); updateTabsBadge(); persistTabs()
        }
        add(R.drawable.ic_delete, "关闭所有标签页") { closeAllTabs() }
    }

    private fun closeAllTabs() {
        if (tabs.isEmpty()) return
        val incog = prefs.incognito || tabs.first().incognito
        val old = tabs.toList()
        tabs.clear(); current = null
        browserContainer.removeAllViews()
        for (t in old) t.destroy()
        newTab(null, incognito = incog, select = true)
        updateTabsBadge()
        updateChrome()
        persistTabs()
    }

    // =====================================================================================
    // Intent handling
    // =====================================================================================
    private fun intentInput(intent: Intent?, firstLaunch: Boolean): String? {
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
