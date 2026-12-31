package com.vela.browser

import android.annotation.SuppressLint
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.OrientationEventListener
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
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.vela.browser.data.AdBlocker
import com.vela.browser.data.Bookmark
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.GestureSettingsStore
import com.vela.browser.data.Library
import com.vela.browser.data.Net
import com.vela.browser.data.Prefs
import com.vela.browser.data.PrivacySettingsStore
import com.vela.browser.data.ScriptStore
import com.vela.browser.data.SearchEngine
import com.vela.browser.data.UrlTools
import com.vela.browser.download.DownloadController
import com.vela.browser.navigation.SuggestionController
import com.vela.browser.navigation.UrlResolver
import com.vela.browser.privacy.IncognitoManager
import com.vela.browser.privacy.PrivacyPolicy
import com.vela.browser.qr.QrController
import com.vela.browser.tabs.BrowserHost
import com.vela.browser.tabs.BrowserTab
import com.vela.browser.tabs.TabManager
import com.vela.browser.tabs.TabSessionStore
import com.vela.browser.ui.BottomBar
import com.vela.browser.ui.BrowserMenu
import com.vela.browser.ui.TabSwitcher
import org.json.JSONObject

class MainActivity : Activity(), BrowserHost {

    override lateinit var prefs: Prefs
    override lateinit var library: Library
    override lateinit var adblock: AdBlocker
    override lateinit var scripts: ScriptStore
    override lateinit var downloads: DownloadStore
    override lateinit var userscripts: UserscriptEngine
    private lateinit var gestureSettings: GestureSettingsStore

    internal lateinit var root: FrameLayout
    private lateinit var mainColumn: LinearLayout
    internal lateinit var contentHost: FrameLayout
    internal lateinit var browserContainer: FrameLayout
    internal lateinit var homeView: HomeView
    private lateinit var topBar: LinearLayout
    private lateinit var addressRow: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var securityIcon: ImageView
    private lateinit var resourceButton: ImageView
    private lateinit var reloadButton: ImageView
    private lateinit var progressBar: ProgressBar
    private lateinit var bottomBar: BottomBar
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView
    internal lateinit var ttsBar: LinearLayout
    private lateinit var videoContainer: FrameLayout

    private var findVisible = false
    private var lastDark = false
    private var lastBackPress = 0L
    private var ttsController: TtsController? = null
    private var browserOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var portraitRotation: Int? = null
    private var rotationListener: OrientationEventListener? = null
    private var videoView: View? = null
    private var videoGestureView: AppVideoGestureView? = null
    private var videoCallback: WebChromeClient.CustomViewCallback? = null
    private var volumeKeyHandled = false
    private var volumeScrollAnimator: ObjectAnimator? = null

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val privacy: PrivacySettingsStore by lazy { PrivacySettingsStore(this) }
    private var seenSiteRevision = -1

    internal lateinit var tabManager: TabManager
    internal lateinit var tabSessionStore: TabSessionStore
    internal lateinit var navigation: UrlResolver
    internal lateinit var suggestions: SuggestionController
    internal lateinit var downloadController: DownloadController
    internal lateinit var qrController: QrController
    internal lateinit var privacyPolicy: PrivacyPolicy
    internal lateinit var incognitoManager: IncognitoManager
    internal lateinit var browserMenu: BrowserMenu
    internal lateinit var tabSwitcher: TabSwitcher

    val tabs: MutableList<BrowserTab> get() = tabManager.tabs
    var current: BrowserTab?
        get() = tabManager.current
        set(value) { tabManager.current = value }

    private val editing: Boolean get() = suggestions.editing

    companion object {
        internal const val REQ_FILE = 101
        internal const val REQ_STORAGE = 102
        internal const val REQ_MEDIA = 103
        internal const val REQ_SCAN = 104
        internal const val REQ_LOCAL_NETWORK = 105
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        seenSiteRevision = prefs.siteConfigs.revision()
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)

        // Keep that exact entry order so a fresh install never flashes the homepage.
        if (!prefs.welcomeAgreed) {
            startActivity(Intent(this, WelcomeActivity::class.java).apply { copyWebRequest(this@MainActivity.intent) })
            finish()
            return
        }
        library = (application as VelaApp).library
        adblock = AdBlocker(this, prefs)
        scripts = ScriptStore(this)
        downloads = (application as VelaApp).downloads
        gestureSettings = GestureSettingsStore(this)
        userscripts = UserscriptEngine(this, prefs, scripts)
        tabSessionStore = TabSessionStore(library, noBackupFilesDir)
        tabManager = TabManager(this)
        navigation = UrlResolver(this)
        suggestions = SuggestionController(this)
        downloadController = DownloadController(this)
        qrController = QrController(this)
        privacyPolicy = PrivacyPolicy(this)
        incognitoManager = IncognitoManager(this)
        browserMenu = BrowserMenu(this)
        tabSwitcher = TabSwitcher(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        applySystemBars()
        lastDark = palette().dark
        buildUi()
        installAppBackHandler { handleBack() }
        ttsController = TtsController(this) { speaking ->
            runOnUiThread {
                if (!isFinishing && ::ttsBar.isInitialized) ttsBar.visibility = if (speaking) View.VISIBLE else View.GONE
            }
        }

        val wasIncognito = prefs.incognito
        prefs.incognito = false
        // The process may have been killed while incognito was active. Incognito never
        // accepts cookies (see BrowserTab.applyCookiePolicy), so only transient cache has to
        // be dropped here; normal-mode cookies and site storage must stay untouched.
        if (wasIncognito) incognitoManager.clearIncognitoCache()

        if (prefs.restoreTabs) tabManager.restore() else tabManager.newTab()
        val launchInput = navigation.intentInput(intent, true)
        if (launchInput != null) navigation.openFromIntent(launchInput)
        applyToolbarPosition()
        applyConfiguredOrientation()
        if (prefs.fullscreen) applySystemBarsVisibility()
    }

    private fun applyConfiguredOrientation() {
        val mode = getSharedPreferences("vela_settings", MODE_PRIVATE).getInt("screen_orientation", 0)
        setBrowserOrientation(mode)
    }

    internal fun setBrowserOrientation(mode: Int) {
        browserOrientation = when (mode) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        restoreBrowserOrientation()
    }

    private fun restoreBrowserOrientation() {
        rotationListener?.disable()
        rotationListener = null
        if (requestedOrientation != browserOrientation) requestedOrientation = browserOrientation
    }

    private fun restoreAfterVideo(rotation: Int?) {
        if (rotation == null || !resumed || resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE ||
            browserOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            restoreBrowserOrientation()
            return
        }
        // Keep the page upright until the phone catches up, then resume system rotation.
        val listener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(angle: Int) {
                if (angle == ORIENTATION_UNKNOWN || rotationListener !== this) return
                val offset = (angle + rotation * 90) % 360
                if (offset <= 30 || offset >= 330) restoreBrowserOrientation()
            }
        }
        if (!listener.canDetectOrientation()) {
            restoreBrowserOrientation()
            return
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        rotationListener = listener
        listener.enable()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val input = navigation.intentInput(intent, false) ?: return
        if (videoView != null) onHideCustomView()
        navigation.openFromIntent(input)
    }

    private var resumed = false

    internal fun setTimersPaused(paused: Boolean) {
        if (!::tabManager.isInitialized || videoView != null) return
        val view = current?.page?.webView ?: return
        if (paused) view.pauseTimers() else view.resumeTimers()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (::root.isInitialized) {
            if (lastDark != palette().dark) { recreate(); return }
            if (videoView == null) applyConfiguredOrientation()
            applyToolbarPosition()
            if (videoView == null) current?.webView?.let {
                it.onResume()
            }
            // A site config changed in SiteConfigActivity/SiteSettingsActivity bumps the store
            // revision: reapply every tab and reload web pages so UA/JS/images/text-size take
            // effect immediately when returning.
            val rev = prefs.siteConfigs.revision()
            val siteChanged = seenSiteRevision >= 0 && rev != seenSiteRevision
            seenSiteRevision = rev
            for (t in tabs) if (t.page != null) {
                t.applySettings(if (!t.isHome) t.url else null)
                t.applyCookiePolicy()
                t.applyPrivacyScripts()
                if (siteChanged && !t.isHome && UrlTools.isHttp(t.url)) t.reload()
            }
            current?.let { if (!it.isHome && !it.isErrorPage) { it.applyPageCss(); it.applyNight() } }
            current?.let { upgradeFavoriteIcon(it) }
            homeView.refresh()
            updateChrome()
            applySystemBarsVisibility()
        }
    }

    override fun onPause() {
        resumed = false
        if (rotationListener != null) restoreBrowserOrientation()
        if (::tabManager.isInitialized) current?.let {
            if (videoView == null) it.webView.onPause()
            if (it.editableFocused) it.changed()
        }
        if (::library.isInitialized) persistTabs()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        persistTabs()
        super.onSaveInstanceState(outState)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::tabManager.isInitialized) tabManager.trimMemory(level)
    }

    override fun onDestroy() {
        removeAppBackHandler()
        ttsController?.shutdown()
        if (::bottomBar.isInitialized) bottomBar.cancelAnimations()
        if (::privacyPolicy.isInitialized) privacyPolicy.dismissSiteInfo(immediate = true)
        if (::tabSwitcher.isInitialized) tabSwitcher.dismiss(immediate = true)
        if (::suggestions.isInitialized) suggestions.cancelPending()
        if (isFinishing && prefs.clearOnExit) {
            try {
                if (::library.isInitialized) library.clearHistory()
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            } catch (_: Exception) { }
        }
        if (::tabManager.isInitialized) tabManager.destroyAllTabs()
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
        if (privacyPolicy.isSiteInfoShowing) { privacyPolicy.dismissSiteInfo(); return }
        if (tabSwitcher.isShowing) { tabSwitcher.dismiss(); return }
        if (editing) { suggestions.endEditing(); return }
        if (findVisible) { closeFind(); return }
        if (videoView != null) { onHideCustomView(); return }
        if (prefs.fullscreen) { setFullscreenMode(false); return }
        val tab = current
        if (tab != null) {
            tab.updateNavigation()
            if (tab.canGoBack) { tab.goBack(); return }
            if (tabs.size > 1) { tabManager.closeTab(tab); return }
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPress < 2000) { finish() }
        else { lastBackPress = now; toast("再按一次退出") }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null) {
            // Keyboard shortcuts are handled in onKeyDown (not dispatchKeyEvent) so the focused
            // native EditText or the WebView gets the first refusal; editing shortcuts such as
            // Ctrl+C/V/X/A/Z therefore never reach this code. While JS reports an editable
            // element focused, conflicting shortcuts are skipped as well.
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
                if (editing) suggestions.endEditing()
                tabManager.newTab(null, select = true)
                suggestions.openUrlInput("", selectAll = false)
            }
            AppKeyboardShortcuts.NEXT_TAB -> tabManager.switchTabBy(1)
            AppKeyboardShortcuts.PREV_TAB -> tabManager.switchTabBy(-1)
            AppKeyboardShortcuts.GO_BACK -> if (tab != null) {
                tab.updateNavigation()
                if (tab.canGoBack) tab.goBack() else if (!tab.isHome) tabManager.closeTab(tab)
            }
            AppKeyboardShortcuts.GO_FORWARD -> if (tab != null) {
                tab.updateNavigation()
                if (tab.canGoForward) tab.goForward()
            }
            AppKeyboardShortcuts.CLOSE_TAB -> if (tab != null) tabManager.closeTab(tab)
            AppKeyboardShortcuts.MENU -> browserMenu.showMainMenu()
            AppKeyboardShortcuts.BOOKMARKS -> navigation.openLibrary("bookmarks")
            AppKeyboardShortcuts.HISTORY -> navigation.openLibrary("history")
            AppKeyboardShortcuts.FIND_IN_PAGE -> showFind()
            AppKeyboardShortcuts.INPUT_URL -> suggestions.startEditing()
            AppKeyboardShortcuts.RELOAD -> if (tab != null) {
                if (tab.isHome) homeView.refresh() else tab.reload()
            }
            AppKeyboardShortcuts.VIEW_SOURCE -> if (tab != null && !tab.isHome) tab.viewSource() else toast("请先打开网页")
            AppKeyboardShortcuts.ADD_BOOKMARK -> browserMenu.openBookmarkDialogForCurrent()
            else -> return false
        }
        return true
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
            onSearch = { q -> navigation.openInput(q) },
            onOpenSearch = { suggestions.openUrlInput("", selectAll = false) },
            onOpenUrl = { url ->
                val tab = current
                if (tab != null) { tab.navigate(url); showWeb(tab) }
            },
            onBookmarks = { navigation.openLibrary("bookmarks") },
            onInternalUrl = { url -> current?.let { onInternalUrl(it, url) } },
            onLongPressFavorite = { url -> library.findFavorite(url)?.let { showFavoriteOptions(it) } }
        )
        homeView.visibility = View.GONE
        contentHost.addView(homeView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        bottomBar = BottomBar(this, pal)
        mainColumn.addView(bottomBar.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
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

        // Center fullscreen video in the whole window, outside root's asymmetric cutout padding.
        val contentParent = findViewById<ViewGroup>(android.R.id.content)
        videoContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        contentParent.addView(videoContainer, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        // The URL-input overlay sits above the whole browser (including the status-bar area)
        // and is attached to the decor content view so it can cover the toolbar too.
        suggestions.buildOverlay(contentParent)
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
            // On a web page this slot opens the site info panel; on the home page it opens
            // the address input overlay.
            setOnClickListener {
                val t = current
                if (privacyPolicy.isSiteInfoShowing) {
                    privacyPolicy.dismissSiteInfo()
                } else if (t != null && !t.isHome && UrlTools.isHttp(t.url)) {
                    privacyPolicy.showSiteInfo()
                } else {
                    suggestions.startEditing()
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
            setOnClickListener { suggestions.startEditing() }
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
            setOnClickListener { browserMenu.showMediaSniffer() }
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
                if (t.isHome) qrController.launchQrScanner() else reloadOrStop()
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
        // Horizontal inset, bordered search field, 12sp hit counter and 48dp up/down/close icons.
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

    internal fun bounceTabsButton() {
        if (::bottomBar.isInitialized) bottomBar.bounce()
    }

    private fun applyToolbarPosition() {
        if (!::bottomBar.isInitialized) return
        val bottom = prefs.toolbarBottom
        mainColumn.removeAllViews()
        if (bottom) {
            mainColumn.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            mainColumn.addView(contentHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            mainColumn.addView(bottomBar.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        } else {
            mainColumn.addView(bottomBar.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
            mainColumn.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            mainColumn.addView(contentHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val base = dp(51) + if (bottom) 0 else dp(48)
        (findBar.layoutParams as FrameLayout.LayoutParams).apply { topMargin = base }
    }

    // =====================================================================================
    // Chrome / tab state
    // =====================================================================================
    internal fun updateChrome() {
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
                // Only auto-revealed when "自动展示嗅探按钮" is on. The menu's 资源嗅探 entry
                // stays available for manual sniffing in either state.
                resourceButton.visibility = if (privacy.autoShowSniffer && !tab.isErrorPage && !tab.readerMode && !tab.internalPage && tab.page?.media?.hasMedia() == true) View.VISIBLE else View.GONE
                reloadButton.setImageResource(R.drawable.ic_ui_reload)
                reloadButton.contentDescription = "刷新网页"
            }
            progressBar.progress = tab.progress.coerceIn(0, 100)
            progressBar.visibility = if (tab.loading || tab.progress in 1..99) View.VISIBLE else View.INVISIBLE
        }
        tab.updateNavigation()

        bottomBar.updateChromeIcons(pal, tabs.size)
    }

    internal fun updateTabsBadge() {
        if (!::bottomBar.isInitialized) return
        bottomBar.updateBadge(tabs.size)
    }

    internal fun showWeb(tab: BrowserTab) {
        if (tab !== current || tab.destroyed) return
        homeView.visibility = View.GONE
        topBar.visibility = View.VISIBLE
        if (tab.webView.parent !== browserContainer) {
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            browserContainer.removeAllViews()
            browserContainer.addView(tab.webView)
        }
        if (resumed && videoView == null) tab.webView.onResume()
    }

    internal fun attachHome(tab: BrowserTab) {
        if (resumed && videoView == null) tab.webView.onResume()
        browserContainer.removeAllViews()
        homeView.visibility = View.VISIBLE
        topBar.visibility = View.VISIBLE
        homeView.refresh()
    }

    // =====================================================================================
    // BrowserHost callbacks
    // =====================================================================================
    override fun onNewWindowTab(source: BrowserTab): BrowserTab = tabManager.newWindow(source.incognito || prefs.incognito)

    override fun onHistoryChanged(tab: BrowserTab) {
        if (tab !== current) return
        if (findVisible) closeFind()
        showWeb(tab)
        updateChrome()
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
        upgradeFavoriteIcon(tab)
    }

    internal fun upgradeFavoriteIcon(tab: BrowserTab) {
        if (tab.destroyed || tab.incognito || prefs.incognito || tab.isHome || tab.isErrorPage ||
            tab.internalPage || tab.readerMode || tab.loading || library.homeFavorites.isEmpty()) return
        val page = tab.url
        val origin = SiteIcons.origin(page) ?: return
        if (library.homeFavorites.none { SiteIcons.origin(it.url) == origin }) return
        if (!tab.effectiveImages(page) || HomeStyleStore(this).snapshot().favIconDisabled) return
        fun request(links: String?) {
            if (tab.destroyed || tab.url != page || prefs.incognito) return
            SiteIcons.upgradeHome(this, page, links) {
                if (!isDestroyed && !isFinishing && current?.isHome == true) homeView.refresh()
            }
        }
        if (tab.webView.settings.javaScriptEnabled) tab.evaluate(HomeIcons.LINKS, ::request)
        else request(null)
    }

    override fun onRequestCloseTab(tab: BrowserTab) { tabManager.closeTab(tab) }

    override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (videoView != null) { callback.onCustomViewHidden(); return }
        portraitRotation = root.display?.rotation?.takeIf {
            resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        }
        if (rotationListener != null) restoreBrowserOrientation()
        videoView = view
        videoCallback = callback
        view.setBackgroundColor(Color.BLACK)
        videoContainer.removeAllViews()

        // Transparent FrameLayout parent of the real fullscreen view, so un-handled touches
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
        val rotation = portraitRotation
        portraitRotation = null
        videoView = null
        val cb = videoCallback
        videoCallback = null
        try { cb?.onCustomViewHidden() } catch (_: Exception) { }
        if (videoView == null) restoreAfterVideo(rotation)
        applySystemBarsVisibility()
    }

    override fun onRetry(tab: BrowserTab) {
        if (tab.isErrorPage && tab.errorUrl.isNotBlank()) tab.loadUrl(tab.errorUrl) else tab.reload()
    }

    override fun onOpenTabFromJs(url: String) {
        if (url.startsWith("http://") || url.startsWith("https://")) tabManager.newTab(url) else navigation.openInput(url)
    }

    override fun onShowSource(source: String) {
        val incognito = current?.incognito ?: prefs.incognito
        val tab = tabManager.newWindow(incognito)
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

    override fun onLongPress(tab: BrowserTab): Boolean = browserMenu.handleLongPress(tab)

    // =====================================================================================
    // Downloads / file chooser / permissions
    // =====================================================================================
    override fun onDownloadRequest(tab: BrowserTab, url: String, userAgent: String, disposition: String?, mime: String?, length: Long) {
        downloadController.onDownloadRequest(tab, url, userAgent, disposition, mime, length)
    }

    override fun onBlobDownload(tab: BrowserTab, mime: String, base64: String, name: String) {
        downloadController.onBlobDownload(tab, mime, base64, name)
    }

    override fun onInstallScript(url: String) {
        appAlert("安装脚本", "是否从以下地址下载并安装用户脚本？\n\n$url", positive = "安装", negative = "取消", onPositive = {
            toast("正在下载脚本…")
            Thread {
                val text = Net.fetchText(url, 20000)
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
        } else if (requestCode == REQ_SCAN) {
            qrController.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onPermissionRequest(tab: BrowserTab, request: PermissionRequest) {
        privacyPolicy.onPermissionRequest(tab, request)
    }

    override fun requestLocalNetwork(tab: BrowserTab, onResult: (Boolean) -> Unit) {
        privacyPolicy.requestLocalNetwork(tab, onResult)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            downloadController.onRequestPermissionsResult(requestCode, grantResults)
        } else if (requestCode == REQ_MEDIA || requestCode == REQ_LOCAL_NETWORK) {
            privacyPolicy.onRequestPermissionsResult(requestCode, grantResults)
        }
    }

    override fun onFindResult(tab: BrowserTab, active: Int, matches: Int) {
        if (tab !== current || !findVisible) return
        findCount.text = if (matches <= 0) "0/0" else "${(active + 1).coerceAtLeast(1)}/$matches"
        findCount.visibility = if (matches <= 0) View.GONE else View.VISIBLE
    }

    override fun onInternalUrl(tab: BrowserTab, url: String): Boolean = navigation.routeInternalUrl(tab, url)

    // =====================================================================================
    // Home / favorites
    // =====================================================================================
    private fun showFavoriteOptions(bm: Bookmark) {
        val s = showSheet(bm.title.ifBlank { bm.url })
        fun add(icon: Int, label: String, action: () -> Unit) {
            s.body.addView(rowView(iconCircle(icon, 36, s.pal.text, s.pal.chip, 20), label, null, null, RowOpts(onClick = { s.dismiss(); action() })),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        add(R.drawable.ic_home, "打开") { current?.let { it.navigate(bm.url); showWeb(it) } }
        add(R.drawable.ic_add, "在新标签页打开") { tabManager.newTab(bm.url) }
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
    // Input / address bar (delegates to navigation controllers)
    // =====================================================================================
    fun searchEngineForHome(): SearchEngine = navigation.searchEngineForHome()

    fun currentSearchEngine(): SearchEngine = navigation.currentSearchEngine()

    fun openInput(input: String, engineOverride: SearchEngine? = null) = navigation.openInput(input, engineOverride)

    internal fun openLibrary(mode: String, query: String? = null) = navigation.openLibrary(mode, query)

    fun newTab(url: String? = null, incognito: Boolean = prefs.incognito, select: Boolean = true): BrowserTab =
        tabManager.newTab(url, incognito, select)

    internal fun reloadOrStop() {
        privacyPolicy.dismissSiteInfo()
        val tab = current ?: return
        if (tab.isHome) { homeView.refresh(); return }
        if (tab.loading) tab.stopLoading() else tab.reload()
    }

    internal fun persistTabs() {
        if (!::library.isInitialized || !::tabSessionStore.isInitialized) return
        tabSessionStore.persist(tabs, current, prefs.incognito)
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

    internal fun startOrStopTts() {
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

    internal fun setFullscreenMode(on: Boolean) {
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
}
