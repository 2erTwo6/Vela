package com.vela.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.AdBlocker
import com.vela.browser.tabs.UaPresets
import com.vela.browser.ui.AppInterpolators
import com.vela.browser.data.Bookmark
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.GestureSettingsStore
import com.vela.browser.data.AppVideoGesture
import com.vela.browser.data.Library
import com.vela.browser.data.Net
import com.vela.browser.data.Prefs
import com.vela.browser.data.PrivacySettingsStore
import com.vela.browser.data.ScriptStore
import com.vela.browser.data.SearchEngines
import com.vela.browser.data.UrlTools
import com.vela.browser.data.bytesText
import org.json.JSONArray
import org.json.JSONObject

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var privacy: PrivacySettingsStore
    private lateinit var library: Library
    private lateinit var adblock: AdBlocker
    private lateinit var scripts: ScriptStore
    private lateinit var downloads: DownloadStore
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private var searchEdit: EditText? = null
    private var scrollView: ScrollView? = null
    private lateinit var gestureSettings: GestureSettingsStore
    private var page: String = PAGE_ROOT
    private var searchQuery: String = ""
    /** Where the back arrow of the two menu editors returns (hub / 通用). */
    private var menuReturnPage: String = PAGE_MENU

    companion object {
        private const val REQ_IMPORT = 201
        private const val REQ_DEFAULT_BROWSER = 300
        const val KEY_PAGE = "settings_page"
        private const val KEY_QUERY = "settings_query"
        private const val KEY_MENU_RETURN = "settings_menu_return"
        private const val SP_NAME = "vela_settings"
        private const val KEY_UNDO_CLOSE_TOAST = "undo_close_toast"
        private const val KEY_SCREEN_ORIENTATION = "screen_orientation"

        private const val PAGE_ROOT = ""
        private const val PAGE_GENERAL = "通用"
        private const val PAGE_ADBLOCK = "广告拦截"
        private const val PAGE_SEARCH = "搜索设置"
        private const val PAGE_NIGHT = "夜间模式"
        private const val PAGE_READER = "阅读模式"
        private const val PAGE_TOOLBAR = "工具栏设置"
        private const val PAGE_MENU = "定制菜单"
         
        const val PAGE_MENU_EDITOR = "定制菜单项"
         
        const val PAGE_CTX_MENU = "定制长按菜单"
        private const val PAGE_SITES = "网站设定"
        private const val PAGE_ACTIONS = "操作设定"
        private const val PAGE_VIDEO_GESTURES = "视频播放器手势"
        private const val PAGE_KEYBOARD = "键盘快捷键"
        private const val PAGE_CUSTOM = "定制"
        private const val PAGE_PRIVACY = "隐私"
        private const val PAGE_ADVANCED = "高级"
        private const val PAGE_COOKIES = "Cookies"
        private const val PAGE_SSL = "忽略 SSL 证书警告"
        private const val PAGE_SCRIPTS = "脚本"
        private const val PAGE_ABOUT = "关于"

        private val SUB_PAGES = setOf(
            PAGE_GENERAL, PAGE_ADBLOCK, PAGE_SEARCH, PAGE_NIGHT, PAGE_READER,
            PAGE_TOOLBAR, PAGE_MENU, PAGE_MENU_EDITOR, PAGE_CTX_MENU, PAGE_SITES, PAGE_ACTIONS,
            PAGE_VIDEO_GESTURES, PAGE_KEYBOARD,
            PAGE_CUSTOM, PAGE_PRIVACY, PAGE_ADVANCED, PAGE_SCRIPTS, PAGE_ABOUT,
            PAGE_COOKIES, PAGE_SSL
        )
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        privacy = PrivacySettingsStore(this)
        gestureSettings = GestureSettingsStore(this)
        library = Library(this)
        adblock = AdBlocker(this, prefs)
        scripts = ScriptStore(this)
        downloads = DownloadStore(this)
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
        applySystemBars()
                
        val requested = intent?.getStringExtra(KEY_PAGE)?.takeIf { it in SUB_PAGES }
        page = savedInstanceState?.getString(KEY_PAGE)?.takeIf { it in SUB_PAGES } ?: requested ?: PAGE_ROOT
        menuReturnPage = savedInstanceState?.getString(KEY_MENU_RETURN)?.takeIf { it in SUB_PAGES }
            ?: if (page == PAGE_CTX_MENU) PAGE_GENERAL else PAGE_MENU
        searchQuery = savedInstanceState?.getString(KEY_QUERY) ?: ""
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette().bg)
        }
        setContentView(root)
        root.applyInsets(true)
        applyOrientationPreference()
        renderPage(page)
        installAppBackHandler { handleBack() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PAGE, page)
        outState.putString(KEY_QUERY, searchQuery)
        outState.putString(KEY_MENU_RETURN, menuReturnPage)
    }

    override fun onResume() {
        super.onResume()
        // Refresh stateful summaries and the user-script catalog after returning from a picker
        // activity or from ScriptsActivity.
        if (::content.isInitialized) {
            scripts = ScriptStore(this)
            renderContent()
        }
    }

    override fun onDestroy() {
        removeAppBackHandler()
        super.onDestroy()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
                
        if (page == PAGE_ROOT && searchQuery.isNotEmpty()) {
            clearSearch()
            renderContent()
            scrollView?.scrollTo(0, 0)
            return
        }
                
        if (page == PAGE_COOKIES) { renderPage(PAGE_SITES); return }
        if (page == PAGE_SSL) { renderPage(PAGE_ADVANCED); return }
        if (page == PAGE_MENU_EDITOR || page == PAGE_CTX_MENU) {
            renderPage(menuReturnPage)
            return
        }
        if (page != PAGE_ROOT) {
                        
            if (page == PAGE_VIDEO_GESTURES || page == PAGE_KEYBOARD) {
                renderPage(PAGE_ACTIONS, back = true)
                return
            }
            renderPage(PAGE_ROOT, back = true)
            return
        }
        finish()
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun pageTitle(): String = when (page) {
        PAGE_ROOT -> "设置"
                
        PAGE_MENU_EDITOR -> "定制菜单"
        else -> page
    }

    private fun renderPage(target: String, back: Boolean = false) {
        val previous = page
        val wasBuilt = root.childCount > 0
                
        if (target == PAGE_SITES) {
            page = PAGE_GENERAL
            openSiteSettings()
            // fall through to render the General page underneath, so back from the new
            // activity returns to a stable in-app page.
        } else {
            page = if (target in SUB_PAGES) target else PAGE_ROOT
        }
        root.removeAllViews()
        searchEdit = null
        scrollView = null
        val toolbar = buildAppToolbar(pageTitle()) { handleBack() }
        if (page == PAGE_MENU_EDITOR) {
            MenuCustomize.addResetAction(this, toolbar, "这将重置为默认菜单。") {
                MenuConfigStore(this).resetMenus()
                renderContent()
            }
        } else if (page == PAGE_CTX_MENU) {
            MenuCustomize.addResetAction(this, toolbar, "这将重置为默认长按菜单。") {
                MenuConfigStore(this).resetHiddenContextMenus()
                renderContent()
            }
        }
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        if (page == PAGE_ROOT) {
                        
            root.addView(buildSearchBar())
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        scrollView = scroll
        renderContent()

        // all 220ms with accelerate_decelerate.  The rebuilt page is animated in from the
        // matching side; both the window background and root background share palette.bg, so
        // the narrow offset strip does not flash a different colour.
        if (wasBuilt && previous != page) {
            val widthPx = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
            root.animate().cancel()
            if (back) {
                                
                root.translationX = widthPx * 0.017f
                root.animate().translationX(0f).setDuration(AppMotion.PAGE_MS)
                    .setInterpolator(AppInterpolators.AccelerateDecelerate).start()
            } else {
                                
                root.translationX = widthPx * 0.01f
                root.animate().translationX(0f).setDuration(AppMotion.PAGE_MS)
                    .setInterpolator(AppInterpolators.AccelerateDecelerate).start()
            }
        } else {
            root.animate().cancel()
            root.translationX = 0f
        }
    }

    private fun renderContent() {
        if (!::content.isInitialized) return
        content.removeAllViews()
        when (page) {
            PAGE_GENERAL -> renderGeneral()
            PAGE_ADBLOCK -> renderAdblock()
            PAGE_SEARCH -> renderSearch()
            PAGE_NIGHT -> renderNight()
            PAGE_READER -> renderReader()
            PAGE_TOOLBAR -> renderToolbar()
            PAGE_MENU -> renderMenu()
            PAGE_MENU_EDITOR -> MenuCustomize.renderMainEditor(this, content)
            PAGE_CTX_MENU -> MenuCustomize.renderContextEditor(this, content)
            PAGE_SITES -> { openSiteSettings(); renderGeneral() }
            PAGE_ACTIONS -> renderActions()
            PAGE_VIDEO_GESTURES -> renderVideoGestures()
            PAGE_KEYBOARD -> renderKeyboardShortcuts()
            PAGE_CUSTOM -> renderCustom()
            PAGE_PRIVACY -> renderPrivacy()
            PAGE_ADVANCED -> renderAdvanced()
            PAGE_COOKIES -> renderCookies()
            PAGE_SSL -> renderSslIgnore()
            PAGE_SCRIPTS -> renderScripts()
            PAGE_ABOUT -> renderAbout()
            else -> renderRoot()
        }
        content.addView(Space(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16)))
    }

    private fun addRow(title: String, summary: String? = null, onClick: (() -> Unit)? = null) {
        content.addView(
            appSettingRow(title, summary, onClick = onClick),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun onOff(value: Boolean): String = if (value) "开启" else "关闭"

    private fun toastToggle(name: String, value: Boolean) {
        toast("${name}已${if (value) "开启" else "关闭"}")
    }

    private fun notAvailable(title: String, message: String) {
        appAlert(title = title, message = message, positive = "知道了")
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderRoot() {
        if (searchQuery.isNotBlank()) {
            val hits = searchSettings(searchQuery)
            if (hits.isEmpty()) {
                addEmptyState()
            } else {
                for (hit in hits) {
                    addRow(hit.title, hit.path) { openSearchHit(hit) }
                }
            }
            return
        }
                
        // toggle, so the default root shows these six rows in this exact order.
        addCategoryRow("通用", R.drawable.ic_ui_settings_general) { renderPage(PAGE_GENERAL) }
        addCategoryRow("定制", R.drawable.ic_ui_settings_customization) { renderPage(PAGE_CUSTOM) }
        addCategoryRow("隐私", R.drawable.ic_ui_settings_privacy) { renderPage(PAGE_PRIVACY) }
        addCategoryRow("高级", R.drawable.ic_ui_settings_advanced) { renderPage(PAGE_ADVANCED) }
        addCategoryRow("脚本", R.drawable.ic_ui_settings_scripts) { renderPage(PAGE_SCRIPTS) }
        addCategoryRow("关于", R.drawable.ic_ui_settings_about) { renderPage(PAGE_ABOUT) }
    }

    private fun addCategoryRow(title: String, icon: Int, onClick: () -> Unit) {
        content.addView(
            appSettingRow(title, null, icon = icon, onClick = onClick),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun addEmptyState() {
                
        content.addView(TextView(this).apply {
            text = "¯\\_(ツ)_/¯"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(palette().muted)
            gravity = Gravity.CENTER
            contentDescription = "空空如也…"
            setPadding(dp(16), 0, dp(16), dp(20))
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.55f).toInt().coerceAtLeast(dp(240))
        ))
    }

    private fun buildSearchBar(): EditText {
        val pal = palette()
        val edit = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply {
                setMargins(dp(14), dp(10), dp(14), dp(10))
            }
            setPadding(dp(16), 0, dp(16), 0)
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(if (pal.dark) 0x40808080 else 0x20808080, dp(24f))
                        
            hint = "搜索"
            setHintTextColor(pal.dotActive)
            setTextColor(pal.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            includeFontPadding = false
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            compoundDrawablePadding = dp(8)
            if (searchQuery.isNotEmpty()) {
                setText(searchQuery)
                setSelection(searchQuery.length)
            }
        }
        searchEdit = edit
        updateSearchClear(edit)
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { }
            override fun afterTextChanged(s: Editable?) {
                updateSearchClear(edit)
                val q = s?.toString() ?: ""
                if (q == searchQuery) return
                searchQuery = q
                renderContent()
                scrollView?.scrollTo(0, 0)
            }
        })
        edit.setOnTouchListener { _, event ->
            val drawable = edit.compoundDrawables[2]
            val onClear = searchQuery.isNotEmpty() && drawable != null &&
                event.x >= edit.width - edit.paddingRight - drawable.bounds.width() - dp(8)
            if (onClear) {
                if (event.action == MotionEvent.ACTION_UP) edit.setText("")
                true
            } else {
                false
            }
        }
        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard()
                edit.clearFocus()
                true
            } else {
                false
            }
        }
        return edit
    }

    private fun updateSearchClear(edit: EditText) {
        val clear = if (edit.text.isNotEmpty()) {
            tintedDrawable(R.drawable.ic_ui_close_x, palette().icon, 18)
        } else {
            null
        }
        edit.setCompoundDrawables(null, null, clear, null)
    }

    private fun clearSearch() {
        searchQuery = ""
        searchEdit?.let {
            it.setText("")
            it.clearFocus()
            updateSearchClear(it)
        }
        hideKeyboard()
    }

    private fun openSearchHit(hit: SettingsSearchHit) {
        hideKeyboard()
        searchQuery = ""
        searchEdit = null
                
        if (hit.target == PAGE_SITES && prefs.siteConfigs.get(hit.title) != null) {
            startActivity(Intent(this, SiteConfigActivity::class.java)
                .putExtra(SiteConfigActivity.EXTRA_DOMAIN, hit.title))
            return
        }
        menuReturnPage = if (hit.target == PAGE_CTX_MENU) PAGE_GENERAL else PAGE_MENU
        renderPage(hit.target)
    }

    /** Opens one of the two menu customisers and remembers where its back arrow returns to. */
    private fun openMenuEditor(target: String, from: String) {
        menuReturnPage = from
        renderPage(target)
    }

    private fun searchSettings(query: String): List<SettingsSearchHit> {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        return searchCatalog().filter { hit ->
            val haystack = (hit.title + "\n" + hit.path).lowercase()
            tokens.all { haystack.contains(it) }
        }
    }

    /** One searchable entry: row title, breadcrumb path and the page it jumps to. */
    private data class SettingsSearchHit(val title: String, val path: String, val target: String)

    private fun searchCatalog(): List<SettingsSearchHit> {
        val out = ArrayList<SettingsSearchHit>()
        fun cat(title: String, target: String) = out.add(SettingsSearchHit(title, "设置分类", target))
        fun item(title: String, path: String, target: String) = out.add(SettingsSearchHit(title, path, target))

        cat("通用", PAGE_GENERAL)
        cat("定制", PAGE_CUSTOM)
        cat("隐私", PAGE_PRIVACY)
        cat("高级", PAGE_ADVANCED)
        cat("脚本", PAGE_SCRIPTS)
        cat("关于", PAGE_ABOUT)

        item("同步", "通用", PAGE_GENERAL)
        item("浏览器标识", "通用", PAGE_GENERAL)
        item("清除数据", "通用", PAGE_GENERAL)
        item("广告拦截", "通用", PAGE_ADBLOCK)
        item("网站设定", "通用", PAGE_SITES)
        item("密码管理器", "通用", PAGE_GENERAL)
        item("夜间模式", "通用", PAGE_NIGHT)
        item("阅读模式", "通用", PAGE_READER)
        item("工具栏设置", "通用", PAGE_TOOLBAR)
        item("定制菜单", "通用", PAGE_MENU)
        item("定制长按菜单", "通用", PAGE_CTX_MENU)
        item("语言", "通用", PAGE_GENERAL)
        item("主页", "通用", PAGE_GENERAL)
        item("搜索设置", "通用", PAGE_SEARCH)
        item("AI 设置", "通用", PAGE_GENERAL)
        item("屏幕方向", "通用", PAGE_GENERAL)
        item("下载目录", "通用", PAGE_GENERAL)
        item("下载器", "通用", PAGE_GENERAL)
        item("外置视频播放器", "通用", PAGE_GENERAL)
        item("退出时清除数据", "通用", PAGE_GENERAL)
        item("字体", "通用", PAGE_GENERAL)
        item("操作设定", "通用", PAGE_ACTIONS)
        item("导入/导出书签", "通用", PAGE_GENERAL)
        item("导入数据", "通用", PAGE_GENERAL)
        item("导出数据", "通用", PAGE_GENERAL)
        item("启动时恢复未关闭标签", "通用", PAGE_GENERAL)
        item("显示撤销关闭标签的提示", "通用", PAGE_GENERAL)
        item("设置默认浏览器", "通用", PAGE_GENERAL)

        // 通用 → 广告拦截
        item("内建过滤规则", "通用 → 广告拦截", PAGE_ADBLOCK)
        item("自定义过滤规则", "通用 → 广告拦截", PAGE_ADBLOCK)
        item("规则订阅", "通用 → 广告拦截", PAGE_ADBLOCK)
        item("拦截统计", "通用 → 广告拦截", PAGE_ADBLOCK)
        // 通用 → 搜索设置
        item("默认搜索引擎", "通用 → 搜索设置", PAGE_SEARCH)
        item("搜索建议", "通用 → 搜索设置", PAGE_SEARCH)
        item("清除搜索历史", "通用 → 搜索设置", PAGE_SEARCH)
        // 通用 → 夜间模式
        item("网页夜间模式", "通用 → 夜间模式", PAGE_NIGHT)
        item("应用主题", "通用 → 夜间模式", PAGE_NIGHT)
        // 通用 → 阅读模式
        item("字体大小", "通用 → 阅读模式", PAGE_READER)
        item("开启阅读模式需要二次确认", "通用 → 阅读模式", PAGE_READER)
        // 通用 → 工具栏设置
        item("工具栏位置", "通用 → 工具栏设置", PAGE_TOOLBAR)
        item("全屏模式", "通用 → 工具栏设置", PAGE_TOOLBAR)
        // 通用 → 定制菜单
        item("定制菜单项", "通用 → 定制菜单", PAGE_MENU_EDITOR)
        item("菜单排序", "通用 → 定制菜单", PAGE_MENU_EDITOR)
        item("长按菜单", "通用 → 定制菜单", PAGE_CTX_MENU)
        item("用户脚本", "通用 → 定制菜单", PAGE_MENU)
        // 通用 → 网站设定
        item("默认电脑模式", "通用 → 网站设定", PAGE_SITES)
        item("JavaScript", "通用 → 网站设定", PAGE_SITES)
        item("加载图片", "通用 → 网站设定", PAGE_SITES)
        item("Cookies", "通用 → 网站设定", PAGE_COOKIES)
        item("拦截第三方 Cookies", "通用 → 网站设定", PAGE_COOKIES)
        for (host in prefs.siteHosts()) item(host, "通用 → 网站设定", PAGE_SITES)
        // 通用 → 操作设定
        item("滑动屏幕前进后退", "通用 → 操作设定", PAGE_ACTIONS)
        item("音量键翻页", "通用 → 操作设定", PAGE_ACTIONS)
        item("视频播放器手势", "通用 → 操作设定", PAGE_VIDEO_GESTURES)
        item("键盘快捷键", "通用 → 操作设定", PAGE_KEYBOARD)
        item("悬浮球", "通用 → 操作设定", PAGE_ACTIONS)

        // 定制
        item("主页样式", "定制", PAGE_CUSTOM)
                
        item("不跟踪", "隐私", PAGE_PRIVACY)
        item("不跟踪 (DNT)", "隐私", PAGE_PRIVACY)
        item("禁用 WebRTC", "隐私", PAGE_PRIVACY)
        item("不出售或分享数据", "隐私", PAGE_PRIVACY)
        item("不出售或分享数据 (GPC)", "隐私", PAGE_PRIVACY)
                
        item("强制缩放", "高级", PAGE_ADVANCED)
        item("自动展示嗅探按钮", "高级", PAGE_ADVANCED)
        item("允许调试网页", "高级", PAGE_ADVANCED)
        if (PrivacySettingsStore.predictiveBackSupported(this)) item("禁用预测返回手势", "高级", PAGE_ADVANCED)
        item("禁用 Custom Tabs", "高级", PAGE_ADVANCED)
        item("忽略 SSL 证书警告", "高级", PAGE_ADVANCED)
        // 脚本
        item("启用用户脚本", "脚本", PAGE_SCRIPTS)
        item("管理用户脚本", "脚本", PAGE_SCRIPTS)
        for (s in scripts.scripts) {
            if (s.name.isNotBlank()) item(s.name, "脚本", PAGE_SCRIPTS)
        }
        // 关于
        item("关于 Vela", "关于", PAGE_ABOUT)
        MiniGame.entries.forEach { item(it.title, "关于", PAGE_ABOUT) }
        item("开源许可", "关于", PAGE_ABOUT)
        return out
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderGeneral() {
        addRow("同步") {
            notAvailable("同步", "同步暂未提供：Vela 当前不包含云同步或账户同步功能，设置与数据仅保存在本机。")
        }
        addRow("浏览器标识", uaName()) { chooseUa() }
        addRow("清除数据") { showClearDataSheet() }
                
        addRow("广告拦截") { renderPage(PAGE_ADBLOCK) }
        addRow("网站设定") { openSiteSettings() }
        addRow("密码管理器") {
            notAvailable("密码管理器", "密码管理器暂未提供：Vela 当前未内置密码库，可使用系统的自动填充服务保存和填写密码。")
        }
        addRow("夜间模式") { renderPage(PAGE_NIGHT) }
        addRow("阅读模式") { renderPage(PAGE_READER) }
        addRow("工具栏设置") { renderPage(PAGE_TOOLBAR) }
        addRow("定制菜单") { renderPage(PAGE_MENU) }
        addRow("定制长按菜单") {
            openMenuEditor(PAGE_CTX_MENU, PAGE_GENERAL)
        }
        addRow("语言", "跟随系统") {
            notAvailable("语言", "当前仅提供简体中文界面并跟随系统语言，暂不支持切换其他语言。")
        }
        addRow("主页", homepageSummary()) { chooseHomepage() }
        addRow("搜索设置") { renderPage(PAGE_SEARCH) }
        addRow("AI 设置") {
            notAvailable("AI 设置", "AI 设置暂未提供：Vela 当前不包含 AI 摘要、AI 问答或 AI 搜索等功能。")
        }
        addRow("屏幕方向", orientationLabel(orientationMode())) { chooseOrientation() }
        addRow("下载目录", "内部存储/Download/Vela") {
            notAvailable("下载目录", "下载文件保存在「内部存储/Download/Vela」，由系统下载管理器管理，暂不支持更改下载目录。")
        }
        addRow("下载器", "系统下载管理器") {
            notAvailable("下载器", "Vela 使用系统下载管理器（Android DownloadManager）下载文件，暂不支持切换其他下载器。")
        }
        addRow("外置视频播放器", "系统分享") {
            notAvailable("外置视频播放器", "外置视频播放器选择暂未提供：当前视频由系统默认方式打开或分享，无法指定第三方播放器。")
        }
        addRow("退出时清除数据", onOff(prefs.clearOnExit)) {
            prefs.clearOnExit = !prefs.clearOnExit
            renderContent()
            toastToggle("退出时清除数据", prefs.clearOnExit)
        }
        addRow("字体", "${prefs.textZoom}%") { chooseFontSize() }
        addRow("操作设定", "手势，快捷方式，功能键") { renderPage(PAGE_ACTIONS) }
        addRow("导入/导出书签") { showBookmarkSheet() }
        addRow("导入数据") { pickImportFile() }
        addRow("导出数据", "导出书签、设置、脚本和广告规则") { exportAllData() }
        addRow("启动时恢复未关闭标签", "重新打开上次未关闭的网页") {
            prefs.restoreTabs = !prefs.restoreTabs
            renderContent()
            toastToggle("启动时恢复未关闭标签", prefs.restoreTabs)
        }
        addRow("显示撤销关闭标签的提示", onOff(undoCloseToastEnabled())) {
            val next = !undoCloseToastEnabled()
            setUndoCloseToastEnabled(next)
            renderContent()
            toastToggle("显示撤销关闭标签的提示", next)
        }
        addRow("设置默认浏览器", if (isDefaultBrowser()) "已是默认浏览器" else "未设置") {
            requestDefaultBrowser()
        }
    }

    // =====================================================================================
    // 广告拦截 sub page
    // =====================================================================================
    private fun renderAdblock() {
        addRow("广告拦截", onOff(prefs.adblockEnabled)) {
            prefs.adblockEnabled = !prefs.adblockEnabled
            adblock.reload()
            renderContent()
            toastToggle("广告拦截", prefs.adblockEnabled)
        }
        addRow("内建过滤规则", onOff(prefs.builtinFilters)) {
            prefs.builtinFilters = !prefs.builtinFilters
            adblock.reload()
            renderContent()
            toastToggle("内建过滤规则", prefs.builtinFilters)
        }
        val customCount = prefs.customFilters.lines().count {
            it.isNotBlank() && !it.trimStart().startsWith("!")
        }
        addRow("自定义过滤规则", if (customCount > 0) "$customCount 条自定义规则" else "每行一条 Adblock Plus 风格规则") {
            appInputDialog(
                title = "自定义过滤规则",
                initial = prefs.customFilters,
                hint = "例如：||ads.example.com^\n/ad/banner/",
                positive = "保存",
                multiline = true
            ) { text ->
                prefs.customFilters = text
                adblock.reload()
                renderContent()
                toast("自定义过滤规则已保存")
            }
        }
        addRow("规则订阅", "${adblock.subscriptions().size} 个订阅") { showSubscriptions() }
        val blocked = prefs.adblockBlocked
        addRow("拦截统计", adblockSummary()) {
            confirm(
                "拦截统计",
                "已拦截 $blocked 个广告/跟踪请求，约节省 ${prefs.adblockSaved.bytesText()} 流量。\n\n要重置统计吗？",
                "重置"
            ) {
                prefs.adblockBlocked = 0
                prefs.adblockSaved = 0
                renderContent()
                toast("拦截统计已重置")
            }
        }
    }

    private fun adblockSummary(): String =
        "已拦截 ${prefs.adblockBlocked} 个请求，约节省 ${prefs.adblockSaved.bytesText()}"

    // =====================================================================================
    // 搜索设置 sub page
    // =====================================================================================
    private fun renderSearch() {
        addRow("默认搜索引擎", currentEngineName()) { chooseEngine() }
        addRow("搜索建议", onOff(prefs.searchSuggestions)) {
            prefs.searchSuggestions = !prefs.searchSuggestions
            renderContent()
            toastToggle("搜索建议", prefs.searchSuggestions)
        }
        addRow("清除搜索历史", "${prefs.searchHistory.size} 条记录") {
            confirm("清除搜索历史", "确定清空全部搜索历史吗？", "清除") {
                prefs.searchHistory = mutableListOf()
                renderContent()
                toast("搜索历史已清空")
            }
        }
    }

    private fun currentEngineName(): String =
        if (prefs.searchEngine == "custom" && prefs.customSearch.isNotBlank()) "自定义"
        else SearchEngines.byId(prefs.searchEngine).name

    private fun chooseEngine() {
        val items = SearchEngines.ALL.map { it.name to it.template } +
            ("自定义" to "使用自定义的搜索地址（含 %s）")
        val current = if (prefs.searchEngine == "custom") SearchEngines.ALL.size
        else SearchEngines.ALL.indexOfFirst { it.id == prefs.searchEngine }
        appChoiceSheet("默认搜索引擎", items, current = current) { i ->
            if (i == SearchEngines.ALL.size) {
                appInputDialog(
                    title = "自定义搜索引擎",
                    initial = prefs.customSearch,
                    hint = "https://example.com/search?q=%s",
                    positive = "保存"
                ) { text ->
                    if (!text.contains("%s")) {
                        toast("地址中需要包含 %s 作为关键词占位符")
                        return@appInputDialog
                    }
                    prefs.customSearch = text.trim()
                    prefs.searchEngine = "custom"
                    renderContent()
                    toast("默认搜索引擎：自定义")
                }
            } else {
                prefs.searchEngine = SearchEngines.ALL[i].id
                renderContent()
                toast("默认搜索引擎：${SearchEngines.ALL[i].name}")
            }
        }
    }

    // =====================================================================================
    // 夜间模式 sub page (web night mode + app theme)
    // =====================================================================================
    private fun renderNight() {
        addRow("网页夜间模式", nightModeLabel()) { chooseNightMode() }
        addRow("应用主题", themeLabel()) {
            val items = listOf<Pair<String, String?>>(
                "跟随系统" to "跟随系统的深浅色外观",
                "浅色" to null,
                "深色" to null
            )
            appChoiceSheet("应用主题", items, current = prefs.theme) { i ->
                prefs.theme = i
                recreate()
            }
        }
    }

    private fun nightModeLabel(): String = when (prefs.nightMode) {
        1 -> "开启"
        2 -> "跟随系统"
        else -> "关闭"
    }

    private fun themeLabel(): String = when (prefs.theme) {
        1 -> "浅色"
        2 -> "深色"
        else -> "跟随系统"
    }

    private fun chooseNightMode() {
        val items = listOf<Pair<String, String?>>(
            "关闭" to "关闭网页夜间滤镜",
            "开启" to "始终启用网页夜间滤镜",
            "跟随系统" to "跟随系统的深色模式"
        )
        appChoiceSheet("网页夜间模式", items, current = prefs.nightMode) { i ->
            prefs.nightMode = i
            renderContent()
            toast("网页夜间模式：${nightModeLabel()}")
        }
    }

    // =====================================================================================
    // 阅读模式 sub page
    // =====================================================================================
    private fun renderReader() {
        addRow("字体大小", "${prefs.readerFont} sp") { chooseReaderFont() }
        addRow("开启阅读模式需要二次确认", onOff(prefs.readerConfirm)) {
            prefs.readerConfirm = !prefs.readerConfirm
            renderContent()
            toastToggle("阅读模式二次确认", prefs.readerConfirm)
        }
    }

    private fun chooseReaderFont() {
        val sizes = listOf(14, 16, 18, 20, 22, 24)
        appChoiceSheet(
            "字体大小",
            sizes.map { "$it sp" to null },
            current = sizes.indexOf(prefs.readerFont)
        ) { i ->
            prefs.readerFont = sizes[i]
            renderContent()
            toast("阅读模式字号：${sizes[i]} sp")
        }
    }

    // =====================================================================================
    // 工具栏设置 sub page
    // =====================================================================================
    private fun renderToolbar() {
        addRow("工具栏位置", if (prefs.toolbarBottom) "底部" else "顶部") {
            val items = listOf<Pair<String, String?>>(
                "工具栏在上" to "地址栏与导航栏显示在屏幕顶部",
                "工具栏在下" to "地址栏与导航栏显示在屏幕底部"
            )
            appChoiceSheet("工具栏位置", items, current = if (prefs.toolbarBottom) 1 else 0) { i ->
                prefs.toolbarBottom = i == 1
                renderContent()
                toast("工具栏位置：${if (prefs.toolbarBottom) "底部" else "顶部"}")
            }
        }
        addRow("全屏模式", onOff(prefs.fullscreen)) {
            prefs.fullscreen = !prefs.fullscreen
            renderContent()
            toastToggle("全屏模式", prefs.fullscreen)
        }
    }

    // =====================================================================================
    // 定制 / 隐私 / 高级 / 脚本 / 关于 category pages
    // =====================================================================================
    private fun renderCustom() {
        addRow("主页", homepageSummary()) { chooseHomepage() }
        addRow("主页样式", "Logo、搜索框、背景、收藏与高级") {
            startActivity(Intent(this@SettingsActivity, HomeStyleActivity::class.java))
        }
        addRow("定制菜单", "菜单项的显示、隐藏与排序") { renderPage(PAGE_MENU) }
    }

    private fun renderPrivacy() {
                
        addRow("不跟踪", onOff(privacy.doNotTrack)) {
            privacy.doNotTrack = !privacy.doNotTrack
            renderContent()
            toastToggle("不跟踪", privacy.doNotTrack)
        }
        addRow("禁用 WebRTC", onOff(privacy.disableWebRtc)) {
            privacy.disableWebRtc = !privacy.disableWebRtc
            renderContent()
            toastToggle("禁用 WebRTC", privacy.disableWebRtc)
        }
        addRow("不出售或分享数据", "${onOff(privacy.gpc)} · 请求网站不出售或分享我的数据以保护隐私 (实验性)") {
            privacy.gpc = !privacy.gpc
            renderContent()
            toastToggle("不出售或分享数据", privacy.gpc)
        }
        content.addView(
            appSettingNote(
                "「不跟踪」与「不出售或分享数据」通过主文档请求头 DNT: 1 / Sec-GPC: 1 生效（系统 WebView 不提供逐个子资源改写）；" +
                    "「禁用 WebRTC」在页面脚本中移除 RTCPeerConnection 等接口，页面需启用 JavaScript，已打开的页面返回后即时注入。"
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun renderAdvanced() {

        addRow("强制缩放", onOff(privacy.forceZoom)) {
            privacy.forceZoom = !privacy.forceZoom
            renderContent()
            toastToggle("强制缩放", privacy.forceZoom)
        }
        addRow("自动展示嗅探按钮", onOff(privacy.autoShowSniffer)) {
            privacy.autoShowSniffer = !privacy.autoShowSniffer
            renderContent()
            toastToggle("自动展示嗅探按钮", privacy.autoShowSniffer)
        }
        addRow("允许调试网页", onOff(privacy.webDebug)) {
            privacy.webDebug = !privacy.webDebug
            try { WebView.setWebContentsDebuggingEnabled(privacy.webDebug) } catch (_: Exception) { }
            renderContent()
            toastToggle("允许调试网页", privacy.webDebug)
        }
        if (PrivacySettingsStore.predictiveBackSupported(this)) {
            addRow("禁用预测返回手势", onOff(privacy.disablePredictiveBack)) {
                privacy.disablePredictiveBack = !privacy.disablePredictiveBack
                renderContent()
                toastToggle("禁用预测返回手势", privacy.disablePredictiveBack)
            }
        }
        addRow("禁用 Custom Tabs", "${onOff(privacy.disableCustomTabs)} · 跳过第三方应用通过 Custom Tabs 打开链接时的中转页") {
            privacy.disableCustomTabs = !privacy.disableCustomTabs
            renderContent()
            toastToggle("禁用 Custom Tabs", privacy.disableCustomTabs)
        }
        addRow("忽略 SSL 证书警告", "请小心，忽略 SSL 证书警告可能会使网站的连接不安全") { openSslIgnore() }
    }

    private fun renderCookies() {
        addRow("Cookies", if (privacy.cookiesEnabled) "允许网站保存和读取 Cookie 数据" else "已禁止") {
            privacy.cookiesEnabled = !privacy.cookiesEnabled
            // CookieManager.setAcceptCookie is process-wide, so take effect before leaving.
            try { CookieManager.getInstance().setAcceptCookie(privacy.cookiesEnabled) } catch (_: Exception) { }
            renderContent()
            toastToggle("Cookies", privacy.cookiesEnabled)
        }
        addRow("拦截第三方 Cookies", onOff(!privacy.thirdPartyCookies)) {
            if (!privacy.cookiesEnabled) {
                toast("请先开启 Cookies")
                return@addRow
            }
            privacy.thirdPartyCookies = !privacy.thirdPartyCookies
            renderContent()
            toastToggle("拦截第三方 Cookies", !privacy.thirdPartyCookies)
        }
    }

    private fun renderSslIgnore() {
        for ((bit, title) in PrivacySettingsStore.SSL_ERRORS) {
            val on = privacy.ignoredSslMask and bit != 0
            addRow(title, onOff(on)) {
                privacy.ignoredSslMask = privacy.ignoredSslMask xor bit
                renderContent()
                toast(if (!on) "已忽略：$title" else "不再忽略：$title")
            }
        }
        content.addView(
            appSettingNote(
                "请小心，忽略 SSL 证书警告可能会使网站的连接不安全。\n" +
                    "SSL 证书用于验证网站身份和加密连接。这就像是把信放在信封中再寄出，只有你和网站可以拆开这封信。"
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun openSslIgnore() {
        if (privacy.ignoredSslMask != 0) {
            renderPage(PAGE_SSL)
            return
        }
        appAlert(
            title = "忽略 SSL 证书警告",
            message = "SSL 证书用于验证网站身份和加密连接。这就像是把信放在信封中再寄出，只有你和网站可以拆开这封信。\n\n" +
                "请小心，忽略 SSL 证书警告可能会使网站的连接不安全。\n我了解这可能导致连接不安全。",
            positive = "确定",
            negative = "取消",
            onPositive = { renderPage(PAGE_SSL) }
        )
    }

    private fun renderScripts() {
        addRow("启用用户脚本", onOff(prefs.scriptsEnabled)) {
            prefs.scriptsEnabled = !prefs.scriptsEnabled
            renderContent()
            toastToggle("启用用户脚本", prefs.scriptsEnabled)
        }
        val installed = scripts.scripts.toList()
        for (s in installed) {
            val name = s.name.ifBlank { "未命名脚本" }
            val state = if (s.enabled) "已启用" else "已禁用"
            val summary = if (s.version.isNotBlank()) "$state · v${s.version}" else state
            addRow(name, summary) {
                val next = !s.enabled
                scripts.setEnabled(s.id, next)
                renderContent()
                toast("${name}已${if (next) "启用" else "禁用"}")
            }
        }
        if (installed.isEmpty()) {
            addRow("还没有用户脚本", "新建、导入或从网址安装用户脚本") {
                startActivity(Intent(this, ScriptsActivity::class.java))
            }
        }
        addRow("管理用户脚本", "${installed.size} 个脚本") {
            startActivity(Intent(this, ScriptsActivity::class.java))
        }
        content.addView(
            appSettingNote("点按脚本可快速启用或禁用；新建、导入、编辑与从网址安装请在用户脚本管理中操作。"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun renderAbout() {
        addRow("关于 Vela", "版本 1.0.0") {
            appAlert(
                title = "Vela",
                message = "Vela 1.0.0\n\n" +
                    "一款轻量的 Android 浏览器。\n\n" +
                    "基于 Kotlin 与系统 WebView 构建，无第三方运行时依赖，设置与数据仅保存在本机。",
                positive = "知道了"
            )
        }
        MiniGame.entries.forEach { game ->
            addRow(game.title, "离线小游戏") { showGame(game) }
        }
        addRow("开源许可", "Kotlin · Android SDK · 过滤规则") {
            appAlert(
                title = "开源许可",
                message = "Vela 使用 Kotlin 与 Android SDK 构建。\n\n" +
                    "广告过滤规则来自公开的 Adblock Plus 规则列表，用户可自行管理订阅。\n\n" +
                    "其余代码为独立实现。",
                positive = "知道了"
            )
        }
        content.addView(
            appSettingNote("Vela 1.0.0 · 轻量、简洁的本地浏览器。"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderMenu() {
        val store = MenuConfigStore(this)
        val main = AppMenuRules.load(store)
        addRow("定制菜单", "已显示 ${main.displayed.size} 项 · 已隐藏 ${main.hidden.size} 项") {
            openMenuEditor(PAGE_MENU_EDITOR, PAGE_MENU)
        }
        val (ctxShown, ctxHidden) = AppMenuRules.contextCounts(store)
        addRow("定制长按菜单", "已显示 $ctxShown 项 · 已隐藏 $ctxHidden 项") {
            openMenuEditor(PAGE_CTX_MENU, PAGE_MENU)
        }
        addRow("用户脚本", "${scripts.scripts.size} 个脚本 · ${scripts.scripts.count { it.enabled }} 个已启用") {
            startActivity(Intent(this, ScriptsActivity::class.java))
        }
        content.addView(
            appSettingNote("「定制菜单」在 5 列网格中点击显示/隐藏、按住拖动排序；「定制长按菜单」开关长按链接或图片时出现的动作（仅列出 Vela 已接入的动作，共 ${AppMenuRules.contextEditorItems().size} 项）。修改会自动保存，编辑页右上角可重置。"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun openSiteSettings() {
        startActivity(Intent(this, SiteSettingsActivity::class.java))
    }

    // =====================================================================================
    // 操作设定 sub page
    // =====================================================================================
    private fun renderActions() {

        // The bottom-bar gesture panel is already implemented by BottomBarGestures and is not
        // duplicated here; the floating-button row is shown but its feature is not available.
        fun switchRow(title: String, value: Boolean, onChange: (Boolean) -> Unit) {
            content.addView(
                appSwitchSettingRow(title, null, value, true, onChange),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
        switchRow("滑动屏幕前进后退", prefs.backGesture) {
            prefs.backGesture = it
            renderContent()
            toastToggle("滑动屏幕前进后退", it)
        }
        switchRow("使用音量键翻页", prefs.volumeKeyScroll) {
            prefs.volumeKeyScroll = it
            renderContent()
            toastToggle("使用音量键翻页", it)
        }
        addRow("视频播放器手势") { renderPage(PAGE_VIDEO_GESTURES) }
        addRow("键盘快捷键") { renderPage(PAGE_KEYBOARD) }
        addRow("悬浮球", "向上、下、左、右拖动悬浮球可设置对应动作") {
            notAvailable("悬浮球", "当前版本暂未提供悬浮球功能。")
        }
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderVideoGestures() {
        val enabled = gestureSettings.videoGesturesEnabled
        fun switchRow(title: String, summary: String?, value: Boolean, rowEnabled: Boolean, onChange: (Boolean) -> Unit) {
            content.addView(
                appSwitchSettingRow(title, summary, value, rowEnabled, onChange),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
                
        switchRow(
            "启用视频播放器手势",
            "如果可能，在全屏播放视频时允许滑动屏幕以调整视频进度、屏幕亮度、设备音量",
            enabled, true
        ) { value ->
            gestureSettings.videoGesturesEnabled = value
            renderContent()
        }
                
        content.addView(
            appGestureSectionLabel("手势"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
                
        for (gesture in AppVideoGesture.values()) {
            switchRow(
                gesture.label, null,
                gestureSettings.isVideoGestureEnabled(gesture.flag), enabled
            ) { value ->
                gestureSettings.setVideoGestureEnabled(gesture.flag, value)
                renderContent()
            }
        }
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderKeyboardShortcuts() {
        for (entry in AppKeyboardShortcuts.ENTRIES) {
            content.addView(
                appShortcutRow(entry.keys, entry.label),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
    }

    // =====================================================================================
    // Simple pickers shared by the settings pages
    // =====================================================================================
    private fun uaName(): String = if (prefs.uaPreset < 0) "自定义" else UaPresets.byId(prefs.uaPreset).name

    private fun chooseUa() {
        val items = UaPresets.LIST.map {
            it.name to (if (it.id == 0) "系统默认" else it.ua.take(60) + "…")
        } + ("自定义" to prefs.customUa.ifBlank { "手动输入 User-Agent" })
        val current = if (prefs.uaPreset < 0) UaPresets.LIST.size
        else UaPresets.LIST.indexOfFirst { it.id == prefs.uaPreset }.let { if (it < 0) 0 else it }
        appChoiceSheet("浏览器标识", items, current = current) { i ->
            if (i == UaPresets.LIST.size) {
                appInputDialog(
                    title = "自定义浏览器标识",
                    initial = prefs.customUa,
                    hint = "Mozilla/5.0 …",
                    positive = "保存"
                ) { text ->
                    if (text.isNotBlank()) {
                        prefs.customUa = text.trim()
                        prefs.uaPreset = -1
                        renderContent()
                        toast("浏览器标识已设为自定义")
                    }
                }
            } else {
                prefs.uaPreset = UaPresets.LIST[i].id
                renderContent()
                toast("浏览器标识：${UaPresets.LIST[i].name}")
            }
        }
    }

    private fun homepageSummary(): String = prefs.homepage.ifBlank { "默认" }

    private fun chooseHomepage() {
        val custom = prefs.homepage
        val items = listOf<Pair<String, String?>>(
            "默认" to "使用 Vela 原生主页",
            "自定义" to (if (custom.isBlank()) "未设置" else custom)
        )
        appChoiceSheet("主页", items, current = if (custom.isBlank()) 0 else 1) { i ->
            if (i == 0) {
                prefs.homepage = ""
                renderContent()
                toast("主页：默认")
            } else {
                appInputDialog(
                    title = "自定义主页",
                    initial = custom,
                    hint = "https://example.com",
                    positive = "保存"
                ) { text ->
                    var t = text.trim()
                    if (t.isNotEmpty() && !t.contains("://")) t = "https://$t"
                    if (t.isNotEmpty() && !UrlTools.isHttp(t)) {
                        toast("请输入有效的网址")
                        return@appInputDialog
                    }
                    prefs.homepage = t
                    renderContent()
                    toast(if (t.isEmpty()) "主页：默认" else "主页已保存")
                }
            }
        }
    }

    private fun chooseFontSize() {
        val sizes = listOf(80, 90, 100, 110, 120, 130, 150, 170, 200)
        appChoiceSheet(
            "字体大小",
            sizes.map { "$it%" to null },
            current = sizes.indexOf(prefs.textZoom)
        ) { i ->
            prefs.textZoom = sizes[i]
            renderContent()
            toast("字体大小：${sizes[i]}%")
        }
    }

    // =====================================================================================
    // 屏幕方向 — persisted in vela_settings ("screen_orientation": 0 system / 1 portrait / 2 landscape)
    // =====================================================================================
    private fun settingsSp() = getSharedPreferences(SP_NAME, MODE_PRIVATE)

    private fun orientationMode(): Int = settingsSp().getInt(KEY_SCREEN_ORIENTATION, 0)

    private fun orientationLabel(mode: Int): String = when (mode) {
        1 -> "竖屏"
        2 -> "横屏"
        else -> "跟随系统"
    }

    private fun applyOrientationPreference() {
        requestedOrientation = when (orientationMode()) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun chooseOrientation() {
        val items = listOf<Pair<String, String?>>(
            "跟随系统" to "自动旋转",
            "竖屏" to "锁定为竖屏",
            "横屏" to "锁定为横屏"
        )
        appChoiceSheet("屏幕方向", items, current = orientationMode()) { i ->
            settingsSp().edit().putInt(KEY_SCREEN_ORIENTATION, i).apply()
            requestedOrientation = when (i) {
                1 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                2 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            renderContent()
            toast("屏幕方向：${orientationLabel(i)}")
        }
    }

    // =====================================================================================
    // 显示撤销关闭标签的提示 — Prefs has no field and must stay untouched, so read/write the
    // shared vela_settings store directly ("undo_close_toast", default on).
    // =====================================================================================
    private fun undoCloseToastEnabled(): Boolean = settingsSp().getBoolean(KEY_UNDO_CLOSE_TOAST, true)

    private fun setUndoCloseToastEnabled(enabled: Boolean) {
        settingsSp().edit().putBoolean(KEY_UNDO_CLOSE_TOAST, enabled).apply()
    }

    // =====================================================================================
    // 设置默认浏览器
    // =====================================================================================
    private fun isDefaultBrowser(): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val role = getSystemService(RoleManager::class.java)
            role != null && role.isRoleAvailable(RoleManager.ROLE_BROWSER) && role.isRoleHeld(RoleManager.ROLE_BROWSER)
        } catch (_: Exception) {
            false
        }
    }

    private fun requestDefaultBrowser() {
        if (Build.VERSION.SDK_INT < 29) {
            toast("请在系统设置中选择默认浏览器")
            return
        }
        val role = getSystemService(RoleManager::class.java)
        if (role == null || !role.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
            toast("当前系统不支持通过应用申请默认浏览器")
            return
        }
        if (role.isRoleHeld(RoleManager.ROLE_BROWSER)) {
            toast("Vela 已是默认浏览器")
            return
        }
        try {
            startActivityForResult(role.createRequestRoleIntent(RoleManager.ROLE_BROWSER), REQ_DEFAULT_BROWSER)
        } catch (_: Exception) {
            toast("无法打开默认浏览器设置")
        }
    }

    // =====================================================================================
    // 清除数据 sheet (browsing data + reset to default settings)
    // =====================================================================================
    private fun showClearDataSheet() {
        val s = showAppSheet(surface = palette().dialog)
        appSheetHeader(s, "清除数据")
        s.settingRow("浏览历史", "${library.history.size} 条记录") {
            s.dismiss()
            confirm("清除浏览历史", "确定清除全部浏览历史吗？", "清除") {
                library.clearHistory()
                renderContent()
                toast("浏览历史已清除")
            }
        }
        s.settingRow("Cookies 与网站数据", "Cookies、本地存储、表单与 HTTP 认证") {
            s.dismiss()
            confirm("清除 Cookies 与网站数据", "将清除全部 Cookies、网站数据、表单记录与 HTTP 认证信息。", "清除") {
                clearCookiesAndSiteData()
                renderContent()
                toast("Cookies 与网站数据已清除")
            }
        }
        s.settingRow("缓存", "网页缓存与离线资源") {
            s.dismiss()
            confirm("清除缓存", "确定清除网页缓存吗？", "清除") {
                clearCache()
                renderContent()
                toast("缓存已清除")
            }
        }
        s.settingRow("清除全部浏览数据", "历史、Cookies、缓存与网站数据") {
            s.dismiss()
            confirm(
                "清除浏览数据",
                "将清除浏览历史、Cookies、缓存与网站存储。收藏夹、书签、脚本和下载文件会保留。",
                "清除"
            ) {
                library.clearHistory()
                clearCookiesAndSiteData()
                clearCache()
                renderContent()
                toast("浏览数据已清除")
            }
        }
        s.settingRow("恢复默认设置", "重置全部设置、网站设定与过滤规则") {
            s.dismiss()
            confirm(
                "重置为默认设置",
                "将清除全部设置、网站设定、脚本和书签过滤规则，且无法撤销。收藏夹和历史不受影响。",
                "重置"
            ) {
                prefs.clear()
                privacy.reset()
                adblock.reload()
                toast("已恢复默认设置")
                recreate()
            }
        }
    }

    private fun clearCookiesAndSiteData() {
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            WebViewDatabase.getInstance(this).clearFormData()
            WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword()
        } catch (_: Exception) {
        }
    }

    private fun clearCache() {
        SiteIcons.clear(this)
        try {
            // A bare WebView keeps the default WebViewClient (returns false from
            // onRenderProcessGone) and would abort the process if the shared Chromium renderer
            // died while it was alive. Keep the helper isolated and destroy it immediately.
            val wv = WebView(this)
            wv.webViewClient = object : android.webkit.WebViewClient() {
                override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean = true
            }
            wv.clearCache(true)
            wv.destroy()
        } catch (_: Exception) {
        }
    }

    // =====================================================================================
    // 导入/导出书签 sheet
    // =====================================================================================
    private fun showBookmarkSheet() {
        val s = showAppSheet(surface = palette().dialog)
        appSheetHeader(s, "导入/导出书签")
        s.settingRow("备份书签", "导出为 Netscape 书签 HTML") {
            s.dismiss()
            exportBookmarks()
        }
        s.settingRow("导入书签", "从 HTML 或 Vela 备份文件导入") {
            s.dismiss()
            pickImportFile()
        }
    }

    private fun exportBookmarks() {
        val rec = downloads.saveBytes(
            "vela-bookmarks-${dateStamp()}.html",
            "text/html",
            library.exportBookmarksHtml().toByteArray(Charsets.UTF_8),
            "",
            "书签备份"
        )
        toast(if (rec != null) "书签已导出到 内部存储/Download/Vela/${rec.fileName}" else "导出失败")
    }

    private fun exportAllData() {
        val rec = downloads.saveBytes(
            "vela-backup-${dateStamp()}.json",
            "application/json",
            exportData().toByteArray(Charsets.UTF_8),
            "",
            "Vela 数据备份"
        )
        toast(if (rec != null) "数据已导出到 内部存储/Download/Vela/${rec.fileName}" else "导出失败")
    }

    // =====================================================================================
    // 规则订阅 sheet
    // =====================================================================================
    private fun showSubscriptions() {
        val s = showAppSheet(surface = palette().dialog)
        renderSubscriptions(s)
    }

    private fun renderSubscriptions(s: AppSheet) {
        val pal = s.pal
        s.body.removeAllViews()
        appSheetHeader(s, "规则订阅", "添加订阅") { addSubscriptionDialog(s) }
        val subs = adblock.subscriptions()
        if (subs.isEmpty()) {
            s.body.addView(TextView(this).apply {
                text = "还没有订阅规则"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.muted)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(28), dp(16), dp(28))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        for (o in subs) {
            val title = o.optString("title").ifBlank { "规则订阅" }
            val url = o.optString("url")
            val rules = o.optString("content").lines().count { it.isNotBlank() && !it.startsWith("!") }
            s.settingRow(title, "$rules 条规则 · $url") {
                val actions = listOf<Pair<String, String?>>(
                    "更新订阅" to "重新下载此订阅的过滤规则",
                    "删除订阅" to "移除该订阅及其过滤规则"
                )
                appChoiceSheet(title, actions) { i ->
                    if (i == 0) {
                        updateSubscription(url, title)
                    } else {
                        adblock.removeSubscription(url)
                        toast("已删除订阅")
                        renderSubscriptions(s)
                    }
                }
            }
        }
        s.settingRow("更新全部订阅", "重新下载所有订阅规则") {
            s.dismiss()
            updateAllSubscriptions()
        }
        s.body.addView(
            appSettingNote("订阅 Adblock Plus 格式的过滤规则列表；更新订阅需要联网下载规则。"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun addSubscriptionDialog(sheet: AppSheet) {
        appInputDialog(
            title = "添加规则订阅",
            hint = "规则列表地址（http/https）",
            positive = "添加"
        ) { text ->
            val u = text.trim()
            if (!u.startsWith("http://") && !u.startsWith("https://")) {
                toast("请输入有效的 HTTP(S) 地址")
                return@appInputDialog
            }
            val title = Uri.parse(u).host ?: "规则订阅"
            toast("正在下载规则…")
            Thread {
                val text2 = Net.fetchText(u, 25000)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (text2.isNullOrBlank()) {
                        toast("下载规则失败")
                    } else {
                        adblock.addSubscription(title, u, text2)
                        toast("订阅已添加：${text2.lines().count { it.isNotBlank() }} 条规则")
                        if (sheet.dialog.isShowing) renderSubscriptions(sheet)
                    }
                }
            }.start()
        }
    }

    private fun updateSubscription(url: String, title: String) {
        toast("正在更新 $title …")
        Thread {
            val text = Net.fetchText(url, 25000)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (text.isNullOrBlank()) {
                    toast("更新失败：$title")
                } else {
                    adblock.updateSubscriptionContent(url, text)
                    toast("订阅已更新：${text.lines().count { it.isNotBlank() }} 条规则")
                }
            }
        }.start()
    }

    private fun updateAllSubscriptions() {
        val subs = adblock.subscriptions()
        if (subs.isEmpty()) {
            toast("没有可更新的订阅")
            return
        }
        toast("正在更新 ${subs.size} 个订阅…")
        Thread {
            var ok = 0
            for (o in subs) {
                val url = o.optString("url")
                val text = Net.fetchText(url, 25000)
                if (!text.isNullOrBlank()) {
                    adblock.updateSubscriptionContent(url, text)
                    ok++
                }
            }
            val done = ok
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                toast("订阅规则更新完成（$done/${subs.size}）")
            }
        }.start()
    }

    // =====================================================================================
    // Import / export data
    // =====================================================================================
    private fun dateStamp(): String {
        val f = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
        return f.format(java.util.Date())
    }

    private fun pickImportFile() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/html", "application/json", "text/plain", "application/octet-stream"))
            }
            startActivityForResult(intent, REQ_IMPORT)
        } catch (_: Exception) {
            toast("无法打开文件选择器")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data?.data == null) return
        try {
            val text = contentResolver.openInputStream(data.data!!)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return
            importText(text)
        } catch (e: Exception) {
            toast("导入失败：${e.localizedMessage ?: ""}")
        }
    }

    private fun importText(text: String) {
        val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (trimmed.startsWith("{")) {
            try {
                val o = JSONObject(trimmed)
                var bookmarks = 0
                var history = 0
                var scriptCount = 0
                val bs = o.optJSONArray("bookmarks") ?: JSONArray()
                val exportedFavorites = o.optJSONArray("favorites")
                fun importFavorite(b: JSONObject, index: Int) {
                    val url = b.optString("url")
                    if (!UrlTools.isHttp(url)) return
                    val title = b.optString("title").ifBlank { url }
                    val existing = library.findFavorite(url)
                    if (existing == null) {
                        val now = System.currentTimeMillis()
                        library.homeFavorites.add(0, Bookmark(
                            now + index, title, url, "root", true,
                            b.optLong("created", now), now
                        ))
                        bookmarks++
                    } else if (title.isNotBlank() && existing.title != title) {
                        existing.title = title
                        existing.updated = System.currentTimeMillis()
                        bookmarks++
                    }
                }
                for (i in 0 until bs.length()) {
                    val b = bs.getJSONObject(i)
                    val url = b.optString("url")
                    if (!UrlTools.isHttp(url)) continue
                    val existing = library.findBookmark(url)
                    if (existing == null) {
                        library.bookmarks.add(
                            0,
                            Bookmark(
                                System.currentTimeMillis() + i,
                                b.optString("title").ifBlank { url },
                                url,
                                "root",
                                false,
                                b.optLong("created", System.currentTimeMillis()),
                                System.currentTimeMillis()
                            )
                        )
                        bookmarks++
                    }
                    // Backups made before favorites were split encoded them as bookmark.favorite.
                    if (exportedFavorites == null && b.optBoolean("favorite", false)) importFavorite(b, i)
                }
                if (exportedFavorites != null) {
                    for (i in 0 until exportedFavorites.length()) importFavorite(exportedFavorites.getJSONObject(i), i)
                }
                if (bookmarks > 0) library.saveBookmarks()
                val hs = o.optJSONArray("history") ?: JSONArray()
                for (i in 0 until hs.length()) {
                    val h = hs.getJSONObject(i)
                    val url = h.optString("url")
                    if (!UrlTools.isHttp(url)) continue
                    val title = h.optString("title")
                    if (library.history.none { it.url == url }) {
                        library.history.add(
                            HistoryEntryLike(
                                System.currentTimeMillis() + i,
                                url,
                                title,
                                h.optLong("time", System.currentTimeMillis())
                            )
                        )
                        history++
                    }
                }
                library.saveHistory()
                val sh = o.optJSONArray("searchHistory")
                if (sh != null) {
                    val merged = prefs.searchHistory.toMutableList()
                    for (i in 0 until sh.length()) {
                        val q = sh.optString(i)
                        if (q.isNotBlank() && !merged.contains(q)) merged.add(q)
                    }
                    prefs.searchHistory = merged
                }
                val ss = o.optJSONArray("scripts") ?: JSONArray()
                for (i in 0 until ss.length()) {
                    val s = ss.getJSONObject(i)
                    val code = s.optString("code")
                    if (code.isBlank()) continue
                    if (scripts.scripts.none { it.code == code }) {
                        scripts.add(code)
                        scriptCount++
                    }
                }
                val keys = o.optJSONArray("settings_keys")
                val vals = o.optJSONArray("settings_values")
                // settings are merged only for the small whitelist kept in exportData()
                if (keys != null && vals != null) {
                    val sp = getSharedPreferences(SP_NAME, MODE_PRIVATE).edit()
                    for (i in 0 until minOf(keys.length(), vals.length())) {
                        val k = keys.optString(i)
                        when (k) {
                            "theme" -> sp.putInt(k, vals.optInt(i, 0))
                            "night_mode" -> sp.putInt(k, vals.optInt(i, 0))
                            "search_engine" -> sp.putString(k, vals.optString(i, "bing"))
                            "text_zoom" -> sp.putInt(k, vals.optInt(i, 100))
                            "restore_tabs" -> sp.putBoolean(k, vals.optBoolean(i, true))
                            "adblock" -> sp.putBoolean(k, vals.optBoolean(i, true))
                            "adblock_blocked" -> { }
                        }
                    }
                    sp.apply()
                }
                toast("导入完成：书签 $bookmarks 条，历史 $history 条，脚本 $scriptCount 个")
                recreate()
                return
            } catch (e: Exception) {
                // fall through to HTML import
            }
        }
        val count = library.importBookmarksHtml(text)
        if (count > 0) {
            toast("已导入 $count 个书签")
            renderContent()
        } else {
            toast("导入失败：未识别到书签")
        }
    }

    private fun HistoryEntryLike(id: Long, url: String, title: String, time: Long): com.vela.browser.data.HistoryEntry =
        com.vela.browser.data.HistoryEntry(id, url, title.ifBlank { url }, time, 1)

    private fun exportData(): String {
        val o = JSONObject()
        o.put("format", "vela-backup")
        o.put("version", 1)
        o.put("exported", System.currentTimeMillis())
        val bs = JSONArray()
        for (b in library.bookmarks) {
            val x = JSONObject()
            x.put("title", b.title)
            x.put("url", b.url)
            x.put("favorite", false)
            x.put("created", b.created)
            x.put("folder", b.folderId)
            bs.put(x)
        }
        o.put("bookmarks", bs)
        val favs = JSONArray()
        for (b in library.homeFavorites) {
            val x = JSONObject()
            x.put("title", b.title)
            x.put("url", b.url)
            x.put("favorite", true)
            x.put("created", b.created)
            favs.put(x)
        }
        o.put("favorites", favs)
        val hs = JSONArray()
        for (h in library.history) {
            val x = JSONObject()
            x.put("url", h.url)
            x.put("title", h.title)
            x.put("time", h.time)
            hs.put(x)
        }
        o.put("history", hs)
        o.put("searchHistory", JSONArray(prefs.searchHistory))
        val ss = JSONArray()
        for (s in scripts.scripts) {
            val x = JSONObject()
            x.put("name", s.name)
            x.put("code", s.code)
            x.put("enabled", s.enabled)
            ss.put(x)
        }
        o.put("scripts", ss)
        val keys = listOf("theme", "night_mode", "search_engine", "text_zoom", "restore_tabs", "adblock")
        val vals = JSONArray()
        for (k in keys) when (k) {
            "theme" -> vals.put(prefs.theme)
            "night_mode" -> vals.put(prefs.nightMode)
            "search_engine" -> vals.put(prefs.searchEngine)
            "text_zoom" -> vals.put(prefs.textZoom)
            "restore_tabs" -> vals.put(prefs.restoreTabs)
            "adblock" -> vals.put(prefs.adblockEnabled)
        }
        o.put("settings_keys", JSONArray(keys))
        o.put("settings_values", vals)
        return o.toString(1)
    }
}
