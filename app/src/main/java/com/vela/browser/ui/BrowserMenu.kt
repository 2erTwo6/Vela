package com.vela.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.vela.browser.*
import com.vela.browser.data.SiteConfig
import com.vela.browser.data.SiteConfigStore
import com.vela.browser.data.UrlTools
import com.vela.browser.tabs.BrowserTab
import com.vela.browser.tabs.UaPresets

/**
 * Primary browser menu, its paged grid, the tools sheet and the actions it dispatches.
 * Also hosts the link/image long-press context menu that shares the same action set.
 */
class BrowserMenu(private val activity: MainActivity) {

    private data class MenuTile(val icon: Int, val label: String, val active: Boolean = false, val tint: Int? = null, val action: () -> Unit)

    private data class AppMenuVisual(val icon: Int, val label: String, val active: Boolean = false, val enabled: Boolean = true)

    private fun appMenuVisual(id: Int): AppMenuVisual? {
        val tab = activity.current
        val prefs = activity.prefs
        val library = activity.library
        val nightOn = if (tab == null || tab.isHome) prefs.nightMode == 1 else tab.effectiveNight()
        val incognitoOn = prefs.incognito || (tab?.incognito == true)
        val desktopOn = tab != null && !tab.isHome && tab.effectiveDesktop()
        val imageOn = if (tab == null || tab.isHome) prefs.imagesEnabled else tab.effectiveImages()
        val bookmarked = tab != null && !tab.isHome && library.findBookmark(tab.url) != null
        val favorite = tab != null && !tab.isHome && library.findFavorite(tab.url) != null

        val onHome = tab == null || tab.isHome
        val disabledOnHome = onHome && id in intArrayOf(12, 14, 29, 33, AppMenuCatalog.PAGE_INFO_ID)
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
            14 -> if (tab?.page?.translation?.active == true) item(R.drawable.ic_ui_menu_translate, "原文", true)
                else item(R.drawable.ic_ui_menu_translate, "翻译")
            15 -> AppMenuVisual(R.drawable.ic_ui_menu_source, "源码")
            AppMenuCatalog.PAGE_INFO_ID -> item(R.drawable.ic_ui_ctx_page_info, "页面信息")
            16 -> if (prefs.fullscreen) AppMenuVisual(R.drawable.ic_ui_menu_fullscreen_exit, "关闭全屏", true) else AppMenuVisual(R.drawable.ic_ui_menu_fullscreen, "全屏")
            17 -> if (imageOn) AppMenuVisual(R.drawable.ic_ui_menu_image_mode, "有图模式", true) else AppMenuVisual(R.drawable.ic_ui_menu_image_mode, "无图模式")
            18 -> AppMenuVisual(R.drawable.ic_ui_menu_resource, "资源嗅探")
            19 -> AppMenuVisual(R.drawable.ic_ui_menu_useragent, "浏览器标识")
            24 -> AppMenuVisual(R.drawable.ic_ui_reload, "刷新网页")
            25 -> AppMenuVisual(R.drawable.ic_ui_menu_scan, "扫描二维码")
            26 -> AppMenuVisual(R.drawable.ic_ui_menu_site_conf, "网站设定")
            27 -> AppMenuVisual(R.drawable.ic_ui_menu_scripts, "脚本")
            28 -> if (prefs.adblockEnabled) AppMenuVisual(R.drawable.ic_ui_menu_adblock, "关闭拦截", true) else AppMenuVisual(R.drawable.ic_ui_menu_adblock, "广告拦截")
            29 -> item(R.drawable.ic_ui_menu_font_size, "字体大小")
            AppMenuCatalog.LAYOUT_ZOOM_ID -> AppMenuVisual(
                R.drawable.ic_ui_menu_layout_zoom, "布局缩放", enabled = tab?.layoutZoomHost() != null
            )
            30 -> AppMenuVisual(R.drawable.ic_ui_menu_rotation, "屏幕方向")
            31 -> AppMenuVisual(R.drawable.ic_ui_menu_clear_data, "清除数据")
            32 -> AppMenuVisual(R.drawable.ic_ui_menu_print, "打印/PDF")
            33 -> item(R.drawable.ic_ui_menu_read_aloud, "朗读网页")
            34 -> AppMenuVisual(R.drawable.ic_ui_menu_add_to_home, "添加到桌面")
            35 -> AppMenuVisual(R.drawable.ic_ui_menu_customize, "定制菜单")
            36 -> AppMenuVisual(R.drawable.ic_ui_menu_reader, "阅读模式")
            37 -> AppMenuVisual(R.drawable.ic_ui_menu_open_with, "其它应用打开")
            40 -> if (favorite) AppMenuVisual(R.drawable.ic_ui_menu_add_favorite_on, "已添加", true) else AppMenuVisual(R.drawable.ic_ui_menu_add_favorite, "添加主页收藏")
            else -> null
        }
    }

    fun showMainMenu() {
        val tab = activity.current ?: return
        activity.privacyPolicy.dismissSiteInfo(immediate = true)
        activity.tabSwitcher.dismiss(immediate = true)
        if (activity.suggestions.editing) activity.suggestions.endEditing()

        val displayed = MenuConfigStore(activity).displayedMenus()
            .filter { AppMenuCatalog.find(it) != null }
            .distinct()
        val items = displayed.mapNotNull { id -> appMenuVisual(id)?.let { id to it } }
        val pages = kotlin.math.ceil(items.size / 10.0).toInt().coerceAtLeast(1)
        val pal = activity.palette()

        // 5x2 grid, page dots and a 48dp footer with Space/customize/close weights 3:1:1.
        val topMenu = !activity.prefs.toolbarBottom
        val s = activity.showPlainSheet(
            surface = appMenuSurface(pal),
            top = topMenu,
            widthPx = AppMotion.menuSheetWidth(activity, topMenu)
        )
        var page = 0
        val pageWidth = AppMotion.menuSheetWidth(activity, topMenu) ?: activity.resources.displayMetrics.widthPixels
        val dots = mutableListOf<View>()
        fun updateDots() {
            for ((i, d) in dots.withIndex()) {
                (d.background as? android.graphics.drawable.GradientDrawable)?.setColor(
                    if (i == page) pal.dotActive else pal.dotInactive
                )
            }
        }
        lateinit var pager: android.widget.HorizontalScrollView
        var snapAnimator: android.animation.ValueAnimator? = null
        fun cancelSnapAnimation() {
            val a = snapAnimator ?: return
            snapAnimator = null
            a.cancel()
        }
        fun snapTo(p: Int, smooth: Boolean = true) {
            val target = p.coerceIn(0, pages - 1)
            if (target != page) {
                page = target
                updateDots()
            }
            val widthNow = if (pager.width > 0) pager.width else pageWidth
            val targetX = target * widthNow
            cancelSnapAnimation()
            val fromX = pager.scrollX
            if (!smooth || fromX == targetX) {
                if (pager.scrollX != targetX) pager.scrollTo(targetX, 0)
                return
            }
            // Ease into the settle instead of letting a fixed-speed scroller (or a fling that
            // races the delayed snap) throw the grid across the remaining distance.
            val distancePages = kotlin.math.abs(targetX - fromX).toFloat() / widthNow.coerceAtLeast(1)
            val duration = (180f + 120f * distancePages).toLong().coerceIn(180L, 420L)
            val anim = android.animation.ValueAnimator.ofFloat(fromX.toFloat(), targetX.toFloat())
            anim.duration = duration
            anim.interpolator = AppInterpolators.GentleSettle
            anim.addUpdateListener { a ->
                val x = (a.animatedValue as Float).toInt()
                if (pager.scrollX != x) pager.scrollTo(x, 0)
            }
            anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (snapAnimator === animation) {
                        snapAnimator = null
                        if (pager.scrollX != targetX) pager.scrollTo(targetX, 0)
                    }
                }
            })
            snapAnimator = anim
            anim.start()
        }
        fun makePage(p: Int): LinearLayout {
            val pageCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(pageWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val chunk = items.drop(p * 10).take(10)

            // Column by column: top 0..4, bottom 5..9.
            for (row in 0 until 2) {
                val rowView = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                for (col in 0 until 5) {
                    val idx = row * 5 + col
                    val item = chunk.getOrNull(idx)
                    val tile = TextView(activity).apply {
                        gravity = Gravity.CENTER
                        textSize = 11f
                        setTextColor(pal.text)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setLines(2)
                        setPadding(activity.dp(5), activity.dp(15), activity.dp(5), activity.dp(15))
                        includeFontPadding = false
                        foreground = activity.ripple(false)
                        if (item != null) {
                            val v = item.second
                            text = v.label
                            contentDescription = v.label
                            alpha = if (v.enabled) 1f else 0.35f
                            isEnabled = v.enabled
                            val d = activity.tintedDrawable(v.icon, pal.icon, 26)
                            setCompoundDrawables(null, d, null, null)
                            compoundDrawablePadding = activity.dp(2)
                            if (v.enabled) setOnClickListener {
                                if (item.first == 9) {
                                    // Tools advances the paged grid (wrapping to page 0).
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
        val pagesRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in 0 until pages) pagesRow.addView(makePage(p))

        pager = object : android.widget.HorizontalScrollView(activity) {
            private var releaseVelocity = 0

            private fun settleAfterRelease(scrollX: Int, velocityX: Int) {
                if (width <= 0) return
                val w = width
                val nearest = ((scrollX + w / 2) / w).coerceIn(0, pages - 1)
                // A slow drag settles to the nearest page. A quick flick advances by exactly one
                // page only when it exceeds a deliberate velocity.
                val flickVelocity = activity.dp(420).toFloat()
                val target = when {
                    velocityX > flickVelocity && scrollX < (pages - 1) * w ->
                        (scrollX / w + 1).coerceAtMost(pages - 1)
                    velocityX < -flickVelocity && scrollX > 0 ->
                        ((scrollX - 1) / w).coerceAtLeast(0)
                    else -> nearest
                }
                snapTo(target)
            }

            override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
                val action = ev.actionMasked
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    cancelSnapAnimation()
                    releaseVelocity = 0
                }
                val handled = super.dispatchTouchEvent(ev)
                if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                    val velocity = if (action == android.view.MotionEvent.ACTION_CANCEL) 0 else releaseVelocity
                    releaseVelocity = 0
                    settleAfterRelease(scrollX, velocity)
                }
                return handled
            }

            override fun fling(velocityX: Int) {
                // Only capture release velocity; platform fling would fight our settle animation.
                releaseVelocity = velocityX
            }
        }.apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(pagesRow, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            setOnScrollChangeListener { _, scrollX, _, _, _ ->
                if (width > 0 && snapAnimator == null) {
                    val np = ((scrollX + width / 2) / width).coerceIn(0, pages - 1)
                    if (np != page) {
                        page = np
                        updateDots()
                    }
                }
            }
        }
        val pagerLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (topMenu) activity.dp(12) else activity.dp(10)
        }

        val indicator = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, activity.dp(4), 0, activity.dp(2))
        }
        for (i in 0 until pages) {
            val dot = View(activity).apply {
                background = activity.roundBg(pal.dotInactive, activity.dp(2f))
                layoutParams = LinearLayout.LayoutParams(activity.dp(4), activity.dp(4)).apply {
                    leftMargin = activity.dp(2); rightMargin = activity.dp(2)
                }
            }
            dots.add(dot)
            indicator.addView(dot)
        }
        updateDots()
        val indicatorLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        val footer = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        footer.addView(Space(activity), LinearLayout.LayoutParams(0, activity.dp(48), 3f))
        val customize = ImageView(activity).apply {
            setImageResource(R.drawable.ic_ui_footer_customize); setColorFilter(pal.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13)); scaleType = ImageView.ScaleType.FIT_CENTER
            setForeground(activity.ripple(true)); contentDescription = "定制菜单"
            setOnClickListener { s.dismiss(); openMenuCustomizer() }
        }
        footer.addView(customize, LinearLayout.LayoutParams(0, activity.dp(48), 1f))
        val close = ImageView(activity).apply {
            setImageResource(R.drawable.ic_ui_footer_collapse); setColorFilter(pal.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13)); scaleType = ImageView.ScaleType.FIT_CENTER
            setForeground(activity.ripple(true)); contentDescription = "关闭"
            rotation = if (topMenu) 180f else 0f
            setOnClickListener { s.dismiss() }
        }
        footer.addView(close, LinearLayout.LayoutParams(0, activity.dp(48), 1f))
        val footerLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(48))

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
        val tab = activity.current
        val prefs = activity.prefs
        when (id) {
            1 -> toggleNight()
            2 -> activity.navigation.openLibrary("bookmarks")
            3 -> activity.navigation.openLibrary("history")
            4 -> activity.navigation.openLibrary("downloads")
            5 -> if (prefs.incognito || tab?.incognito == true) activity.incognitoManager.exitIncognito() else activity.incognitoManager.enterIncognito()
            6 -> sharePage()
            7 -> openBookmarkDialogForCurrent()
            8 -> toggleDesktop()
            9 -> showToolsSheet()
            10 -> activity.startActivity(Intent(activity, SettingsActivity::class.java))
            11 -> activity.showFind()
            12 -> activity.downloadController.savePage()
            14 -> translatePage()
            15 -> if (tab != null && !tab.isHome) tab.viewSource() else activity.toast("请先打开网页")
            AppMenuCatalog.PAGE_INFO_ID -> showPageInfo()
            16 -> activity.setFullscreenMode(!prefs.fullscreen)
            17 -> toggleImages()
            18 -> showMediaSniffer()
            19 -> chooseUserAgentForCurrent()
            24 -> activity.reloadOrStop()
            25 -> activity.qrController.launchQrScanner()
            26 -> showSiteSettings()
            27 -> activity.startActivity(Intent(activity, ScriptsActivity::class.java))
            28 -> toggleAdblockForCurrent()
            29 -> chooseFontSizeForCurrent()
            AppMenuCatalog.LAYOUT_ZOOM_ID -> showLayoutZoom()
            30 -> chooseOrientation()
            31 -> activity.privacyPolicy.confirmClearBrowsingData()
            32 -> printPage()
            33 -> activity.startOrStopTts()
            34 -> addToHomeScreen()
            35 -> openMenuCustomizer()
            36 -> toggleReader()
            37 -> openExternal()
            40 -> toggleFavorite()
        }
    }

    private fun openMenuCustomizer() {
        activity.startActivity(
            Intent(activity, SettingsActivity::class.java)
                .putExtra(SettingsActivity.KEY_PAGE, SettingsActivity.PAGE_MENU_EDITOR)
        )
    }

    fun openBookmarkDialogForCurrent() {
        val tab = activity.current
        val normal = tab != null && !tab.isHome && UrlTools.isHttp(tab.url)
        val existing = if (normal) activity.library.findBookmark(tab!!.url) else null
        activity.showAppBookmarkDialog(
            library = activity.library,
            bookmark = existing,
            initialTitle = existing?.title ?: if (normal) tab!!.title else "",
            initialUrl = existing?.url ?: if (normal) tab!!.url else "https://",
            initialFolderId = existing?.folderId ?: "root",
            onSaved = { _, favorite ->
                if (favorite && tab != null) activity.upgradeFavoriteIcon(tab)
                activity.homeView.refresh()
                activity.updateChrome()
            },
            onDeleted = { activity.homeView.refresh(); activity.updateChrome() }
        )
    }

    private fun toggleImages() {
        val tab = activity.current ?: return
        if (tab.isHome) {
            activity.prefs.imagesEnabled = !activity.prefs.imagesEnabled
            activity.toast(if (activity.prefs.imagesEnabled) "已开启图片加载" else "已关闭图片加载")
            return
        }
        val host = UrlTools.host(tab.url)
        val target = !tab.effectiveImages()
        activity.prefs.siteConfigs.update(host) { it.setEnabled(true); it.setImages(target) }
        tab.applySettings(tab.url)
        tab.reload()
        activity.toast(if (target) "已为此网站开启图片" else "已为此网站关闭图片")
    }

    private fun chooseUserAgentForCurrent() {
        val tab = activity.current ?: return
        if (tab.isHome) { activity.toast("请先打开网页"); return }
        val host = UrlTools.host(tab.url)
        if (host.isEmpty()) { activity.toast("请先打开网页"); return }
        val items = UaPresets.LIST.map { it.name to (if (it.id == 0) "跟随默认设置" else it.ua.take(54) + "…") } + ("自定义" to "手动输入 User-Agent")
        val choice = activity.prefs.siteConfigs.get(host)?.uaChoice ?: SiteConfig.DEFAULT_UA
        val cur = when {
            choice == SiteConfig.CUSTOM_UA -> UaPresets.LIST.size
            choice == SiteConfig.DEFAULT_UA -> 0
            choice == 0 -> 0
            else -> UaPresets.LIST.indexOfFirst { it.id == -choice }.let { if (it < 0) 0 else it }
        }
        activity.pickSheet("浏览器标识", items, current = cur) { i ->
            if (i == UaPresets.LIST.size) {
                activity.inputDialog("自定义浏览器标识", activity.prefs.siteConfigs.get(host)?.customUa ?: "", "Mozilla/5.0 …") { text ->
                    if (text.isNotBlank()) {
                        activity.prefs.siteConfigs.update(host) {
                            it.setEnabled(true); it.uaChoice = SiteConfig.CUSTOM_UA; it.customUa = text.trim()
                            it.setBoth(SiteConfig.DESKTOP, false)
                        }
                        tab.applySettings(tab.url); tab.reload()
                    }
                }
            } else {
                val ip = UaPresets.LIST[i]
                activity.prefs.siteConfigs.update(host) {
                    it.setEnabled(true); it.customUa = null
                    if (ip.id == 0) {
                        it.uaChoice = SiteConfig.DEFAULT_UA
                    } else {
                        it.uaChoice = -ip.id
                        it.setBoth(SiteConfig.DESKTOP, ip.id == UaPresets.WINDOWS_CHROME_ID)
                    }
                }
                tab.applySettings(tab.url); tab.reload()
                activity.toast("浏览器标识：${ip.name}")
            }
        }
    }

    private fun toggleAdblockForCurrent() {
        val tab = activity.current ?: return
        if (tab.isHome) {
            activity.prefs.adblockEnabled = !activity.prefs.adblockEnabled
            activity.toast(if (activity.prefs.adblockEnabled) "已开启广告拦截" else "已关闭广告拦截")
            activity.adblock.reload()
            return
        }
        val host = UrlTools.host(tab.url)
        if (host.isEmpty()) return
        val target = !tab.effectiveAdblock(tab.url)
        activity.prefs.siteConfigs.update(host) { it.setEnabled(true); it.setAdblock(target) }
        tab.reload()
        activity.toast(if (target) "已为此网站开启广告拦截" else "已为此网站关闭广告拦截")
    }

    private fun chooseFontSizeForCurrent() {
        val tab = activity.current ?: return
        if (tab.isHome) return
        val host = UrlTools.host(tab.url)
        if (host.isEmpty()) return
        val options = listOf("跟随全局" to null, "80%" to 80, "90%" to 90, "100%" to 100, "110%" to 110, "120%" to 120, "130%" to 130, "150%" to 150)
        val cur = activity.prefs.siteConfigs.get(host)?.textSize?.takeIf { it > 0 }
        activity.pickSheet("字体大小", options.map { it.first to null }, current = options.indexOfFirst { it.second == cur }) { i ->
            val v = options[i].second
            activity.prefs.siteConfigs.update(host) {
                if (v == null) it.textSize = 0 else { it.textSize = v; it.setEnabled(true) }
            }
            tab.applySettings(tab.url)
            activity.toast("字体大小已保存")
        }
    }

    private fun addToHomeScreen() {
        val tab = activity.current ?: return
        if (tab.isHome || tab.url.isBlank()) { activity.toast("请先打开网页"); return }
        try {
            val sc = activity.getSystemService(android.content.pm.ShortcutManager::class.java)
            if (sc == null || !sc.isRequestPinShortcutSupported) { activity.toast("系统不支持添加桌面快捷方式"); return }
            val intent = Intent(activity, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(tab.url)
            }
            val info = android.content.pm.ShortcutInfo.Builder(activity, "vela-" + System.currentTimeMillis())
                .setShortLabel(tab.title.ifBlank { UrlTools.displayName("", tab.url) }.take(12))
                .setIcon(android.graphics.drawable.Icon.createWithResource(activity, R.drawable.ic_ui_logo))
                .setIntent(intent)
                .build()
            sc.requestPinShortcut(info, null)
            activity.toast("已请求添加到桌面")
        } catch (e: Exception) { activity.toast("无法添加到桌面：${e.localizedMessage ?: ""}") }
    }

    private fun BrowserTab.layoutZoomHost(): String? {
        if (isHome || readerMode || internalPage || isErrorPage || !UrlTools.isHttp(url)) return null
        return UrlTools.host(url).takeIf { it.isNotEmpty() }
    }

    private fun layoutZoomJsEnabled(host: String): Boolean {
        // Layout zoom persists through the site config, so judge JavaScript as it will be after
        // the site config is enabled rather than only the currently active configuration.
        val config = activity.prefs.siteConfigs.get(host)
        return if (config != null && config.override(SiteConfig.JAVASCRIPT)) {
            config.flagValue(SiteConfig.JAVASCRIPT)
        } else {
            activity.prefs.jsEnabled
        }
    }

    private fun showLayoutZoom() {
        val host = activity.current?.layoutZoomHost() ?: return activity.toast("请先打开网页")
        val store = activity.prefs.siteConfigs
        val activeJs = store.effectiveJs(host)
        if (!activeJs || !layoutZoomJsEnabled(host)) {
            val config = store.get(host)
            val enablesSiteConfig = config != null && !config.isEnabled() && !config.appEmpty()
            val message = buildString {
                append("布局缩放需要启用 JavaScript 才能重排页面。\n\n")
                if (activeJs) {
                    append("启用该网站的站点设定后 JavaScript 将被关闭，")
                } else {
                    append("当前网站已关闭 JavaScript，")
                }
                append("是否为 $host 开启 JavaScript 并继续？")
                if (enablesSiteConfig) append("\n\n开启后会同时启用该网站的站点设定。")
            }
            activity.appAlert(
                title = "需要 JavaScript",
                message = message,
                positive = "开启并继续",
                negative = "取消",
                onPositive = {
                    val current = store.get(host) ?: SiteConfig()
                    current.setEnabled(true)
                    current.setJs(true)
                    store.put(host, current)
                    for (other in activity.tabs) {
                        if (other.page != null && other.layoutZoomHost() == host) {
                            other.applySettings(other.url)
                        }
                    }
                    showLayoutZoomDialog(host, store)
                }
            )
            return
        }
        showLayoutZoomDialog(host, store)
    }

    private fun showLayoutZoomDialog(host: String, store: SiteConfigStore) {
        val config = store.get(host) ?: SiteConfig()
        activity.showLayoutZoomDialog(
            host, store.effectiveLayoutZoom(host),
            confirmEnable = !config.isEnabled() && !config.appEmpty(),
            preview = { value ->
                activity.current?.takeIf { it.layoutZoomHost() == host }?.page?.previewLayoutZoom(value)
            }
        ) { value ->
            val current = store.get(host) ?: SiteConfig()
            val enablingOverrides = !current.isEnabled() && !current.appEmpty()
            current.layoutZoom = value
            current.setEnabled(true)
            // Zoom alone takes effect live, without triggering a reload on resume.
            store.put(host, current, bump = enablingOverrides)
            for (other in activity.tabs) {
                if (other.page != null && other.layoutZoomHost() == host) {
                    if (enablingOverrides) other.applySettings(other.url)
                    else other.page?.applyLayoutZoom()
                }
            }
        }
    }

    private fun showPageInfo() {
        val tab = activity.current?.takeUnless { it.isHome } ?: return activity.toast("请先打开网页")
        tab.requestPageInfo { json -> if (activity.current === tab) activity.onPageInfo(json) }
    }

    private fun showToolsSheet() {
        val s = activity.showSheet("工具箱")
        val pal = s.pal
        fun add(icon: Int, label: String, sub: String? = null, action: () -> Unit) {
            s.body.addView(activity.rowView(activity.iconCircle(icon, 38, pal.text, pal.chip, 20), label, sub, activity.chevron(pal), RowOpts(onClick = { s.dismiss(); action() })),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        add(R.drawable.ic_ui_menu_layout_zoom, "布局缩放") { showLayoutZoom() }
        add(R.drawable.ic_headphones, if (activity.ttsBar.visibility == View.VISIBLE) "停止朗读" else "朗读网页") { activity.startOrStopTts() }
        add(R.drawable.ic_phone, "屏幕方向", "自动 / 竖屏 / 横屏") { chooseOrientation() }
        add(R.drawable.ic_info, "页面信息") { showPageInfo() }
        add(R.drawable.ic_code, "查看源码") { activity.current?.takeIf { !it.isHome }?.viewSource() ?: activity.toast("请先打开网页") }
        add(R.drawable.ic_save, "保存网页") { activity.downloadController.savePage() }
        add(R.drawable.ic_print, "打印 / 保存为 PDF") { printPage() }
        add(R.drawable.ic_translate, if (activity.current?.page?.translation?.active == true) "恢复原文" else "翻译网页") { translatePage() }
        add(R.drawable.ic_globe, "网站设定") { showSiteSettings() }
        s.body.addView(Space(activity), LinearLayout.LayoutParams(1, activity.dp(4)))
    }

    private fun chooseOrientation() {
        val labels = listOf("自动旋转" to "跟随系统", "竖屏锁定" to "Portrait", "横屏锁定" to "Landscape")
        activity.pickSheet("屏幕方向", labels) { i ->
            activity.setBrowserOrientation(i)
            activity.toast("屏幕方向：${labels[i].first}")
        }
    }

    private fun toggleFavorite() {
        val tab = activity.current ?: return
        if (tab.isHome || tab.url.isBlank()) { activity.toast("请先打开网页"); return }
        val now = activity.library.toggleFavorite(tab.title, tab.url)
        if (now) activity.upgradeFavoriteIcon(tab)
        activity.homeView.refresh()
        activity.toast(if (now) "已添加到主页收藏" else "已取消主页收藏")
    }

    private fun toggleNight() {
        val tab = activity.current ?: return
        val prefs = activity.prefs
        if (tab.isHome) {
            prefs.nightMode = if (prefs.nightMode == 1) 0 else 1
            activity.toast(if (prefs.nightMode == 1) "已开启夜间模式" else "已关闭夜间模式")
            for (t in activity.tabs) if (!t.isHome) t.applyNight()
            return
        }
        val host = UrlTools.host(tab.url)
        val target = !tab.effectiveNight()
        prefs.siteConfigs.update(host) { it.night = if (target) 1 else 0 }
        tab.applyNight(target)
        activity.toast(if (target) "已为此网站开启夜间模式" else "已为此网站关闭夜间模式")
    }

    private fun toggleDesktop() {
        val tab = activity.current ?: return
        val prefs = activity.prefs
        if (tab.isHome) {
            prefs.desktopDefault = !prefs.desktopDefault
            activity.toast(if (prefs.desktopDefault) "默认使用电脑模式" else "默认使用手机模式")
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
        activity.toast(if (target) "已为此网站开启电脑模式" else "已为此网站关闭电脑模式")
    }

    fun toggleReader() {
        val tab = activity.current ?: return
        if (tab.isHome) { activity.toast("请先打开网页"); return }
        if (tab.readerMode) {
            val original = tab.originalUrl
            tab.loadUrl(original)
            activity.toast("已退出阅读模式")
        } else tab.enterReader()
    }

    fun shareText(title: String, url: String) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, if (title.isBlank()) url else "$title\n$url")
            }
            activity.startActivity(Intent.createChooser(send, "分享"))
        } catch (_: Exception) { activity.toast("没有可用于分享的应用") }
    }

    private fun sharePage() {
        val tab = activity.current ?: return
        if (tab.isHome || tab.url.isBlank()) { activity.toast("请先打开网页"); return }
        shareText(tab.title, tab.url)
    }

    private fun openExternal() {
        val tab = activity.current ?: return
        if (tab.isHome || tab.url.isBlank()) { activity.toast("请先打开网页"); return }
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tab.url)))
        } catch (_: Exception) { activity.toast("没有可用于打开此链接的应用") }
    }

    private fun printPage() {
        val tab = activity.current ?: return
        if (tab.isHome) { activity.toast("请先打开网页"); return }
        try {
            val pm = activity.getSystemService(PrintManager::class.java)
            val adapter = tab.webView.createPrintDocumentAdapter("Vela-" + UrlTools.fileSafe(tab.title.ifBlank { "page" }))
            pm.print("Vela", adapter, PrintAttributes.Builder().build())
        } catch (e: Exception) {
            activity.toast("无法打印：${e.localizedMessage ?: ""}")
        }
    }

    private fun translatePage() {
        val tab = activity.current ?: return
        if (tab.isHome || tab.isErrorPage || tab.internalPage || !UrlTools.isHttp(tab.url)) {
            activity.toast("请先打开网页")
            return
        }
        tab.page?.translation?.toggle()
    }

    fun showMediaSniffer() = activity.showMediaSheet()

    fun showSiteSettings() {
        val tab = activity.current ?: return
        if (tab.isHome || UrlTools.host(tab.url).isEmpty()) { activity.toast("请先打开网页"); return }
        activity.startActivity(Intent(activity, SiteConfigActivity::class.java)
            .putExtra(SiteConfigActivity.EXTRA_DOMAIN, UrlTools.host(tab.url)))
    }

    private fun copyText(label: String, text: String) {
        try {
            activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
            activity.toast("已复制$label")
        } catch (_: Exception) {
            activity.toast("复制失败")
        }
    }

    private fun showFreeCopy(linkText: String) = with(activity) {
        val (dialog, root, pal) = buildAppDialog()
        root.addView(TextView(activity).apply {
            text = "长按文字，拖动两端选择要复制的内容"
            setTextColor(pal.muted)
            textSize = 14f
            setPadding(dp(16), dp(6), dp(16), dp(8))
        })
        val content = TextView(activity).apply {
            setTextIsSelectable(true)
            text = linkText
            textSize = 18f
            setTextColor(pal.text)
            setLineSpacing(0f, 1.2f)
            setPadding(dp(16), dp(12), dp(16), dp(16))
            maxHeight = resources.displayMetrics.heightPixels / 2
            isVerticalScrollBarEnabled = true
        }
        root.addView(content)
        val buttons = LinearLayout(activity).apply {
            gravity = Gravity.END
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        buttons.addView(textButton("关闭", pal.muted) { dialog.dismiss() })
        buttons.addView(textButton("复制选中内容", pal.accent) {
            val start = minOf(content.selectionStart, content.selectionEnd)
            val end = maxOf(content.selectionStart, content.selectionEnd)
            if (start < 0 || start == end) {
                toast("请先长按选择文字")
            } else {
                copyText("选中内容", linkText.substring(start, end))
                dialog.dismiss()
            }
        })
        root.addView(buttons)
    }

    fun handleLongPress(tab: BrowserTab): Boolean {
        if (tab !== activity.current || tab.isHome) return false
        val hit = tab.webView.hitTestResult ?: return false
        val extra = hit.extra ?: return false
        val type = hit.type
        val isImage = type == android.webkit.WebView.HitTestResult.IMAGE_TYPE || type == android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        val isLink = type == android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE
        if (!isImage && !isLink) return false

        val store = MenuConfigStore(activity)
        val customized = store.contextMenusCustomized()
        val visible = if (customized) {
            AppMenuRules.visibleContextItems(
                store,
                if (isImage) AppMenuCatalog.CTX_TARGET_IMAGE else AppMenuCatalog.CTX_TARGET_LINK
            )
        } else emptyList()
        if (customized && visible.isEmpty()) return false
        // Both text actions use the same anchor captured before the sheet takes focus.
        var linkText = ""
        if (isLink && (!customized || visible.any {
                it.id == AppMenuCatalog.CTX_COPY_LINK_TEXT || it.id == AppMenuCatalog.CTX_FREE_COPY
            })) {
            val handler = Handler(Looper.getMainLooper()) { message ->
                linkText = message.data.getString("title").orEmpty().trim()
                true
            }
            tab.webView.requestFocusNodeHref(handler.obtainMessage())
        }
        val s = activity.showSheet(if (isImage) "图片" else "链接")
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        s.body.addView(ScrollView(activity).apply { addView(rows) })
        fun add(icon: Int, label: String, sub: String?, action: () -> Unit) {
            val row = activity.rowView(activity.iconCircle(icon, 36, s.pal.text, s.pal.chip, 20), label, sub, null, RowOpts(onClick = { s.dismiss(); action() }))
            rows.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val copy = { copyText(if (isImage) "图片地址" else "链接", extra) }
        fun withLinkText(action: (String) -> Unit) {
            if (linkText.isEmpty()) activity.toast("没有可复制的链接文本")
            else action(linkText)
        }
        val copyLinkText = { withLinkText { copyText("链接文本", it) } }
        val freeCopy = { withLinkText(::showFreeCopy) }
        if (customized) {
            for (item in visible) {
                when (item.id) {
                    0 -> add(item.icon, item.title, null) { activity.tabManager.newTab(extra, select = false) } // 后台打开
                    1 -> add(item.icon, item.title, extra) { activity.tabManager.newTab(extra) } // 新标签打开
                    2 -> add(item.icon, item.title, extra) { // 查看图片
                        if (UrlTools.isHttp(extra)) activity.tabManager.newTab(extra) else activity.toast("无法打开此图片")
                    }
                    3 -> add(item.icon, item.title, null, copy) // 复制链接
                    AppMenuCatalog.CTX_COPY_LINK_TEXT -> add(item.icon, item.title, null, copyLinkText)
                    AppMenuCatalog.CTX_FREE_COPY -> add(item.icon, item.title, null, freeCopy)
                    6, 38 -> add(item.icon, item.title, null) { // 保存图片 / 下载图片
                        activity.downloadController.onDownloadRequest(tab, extra, tab.effectiveUa(tab.url), null, null, -1)
                    }
                    7 -> add(item.icon, item.title, "Google Lens") { // 以图搜图
                        if (UrlTools.isHttp(extra)) activity.tabManager.newTab("https://lens.google.com/uploadbyurl?url=" + Uri.encode(extra))
                        else activity.toast("仅支持网络图片")
                    }
                    22 -> add(item.icon, item.title, null) { // 页面信息
                        tab.requestPageInfo { json -> activity.onPageInfo(json) }
                    }
                    31 -> add(item.icon, item.title, null) { shareText(tab.title, extra) } // 分享
                    33 -> add(item.icon, item.title, null) { shareText("图片", extra) } // 分享图片
                    34 -> add(item.icon, item.title, null) {
                        if (isImage) activity.qrController.scanImageForQr(extra) else activity.qrController.showQrDialog(extra)
                    }
                    39 -> add(item.icon, item.title, null, copy) // 复制图片（现有实现复制图片地址）
                }
            }
            return true
        }
        if (isLink) {
            add(R.drawable.ic_add, "在新标签页打开", extra) { activity.tabManager.newTab(extra) }
            add(R.drawable.ic_copy, "复制链接", null, copy)
            add(R.drawable.ic_ui_ctx_copy_link_text, "复制链接文本", null, copyLinkText)
            add(R.drawable.ic_ui_ctx_select_text, "自由复制", null, freeCopy)
            add(R.drawable.ic_share, "分享链接", null) { shareText(tab.title, extra) }
        } else {
            add(R.drawable.ic_image, "查看图片", extra) { if (UrlTools.isHttp(extra)) activity.tabManager.newTab(extra) else activity.toast("无法打开此图片") }
            add(R.drawable.ic_copy, "复制图片地址", null, copy)
            add(R.drawable.ic_download, "下载图片", null) {
                activity.downloadController.onDownloadRequest(tab, extra, tab.effectiveUa(tab.url), null, null, -1)
            }
            add(R.drawable.ic_search, "以图搜图", "Google Lens") {
                if (UrlTools.isHttp(extra)) activity.tabManager.newTab("https://lens.google.com/uploadbyurl?url=" + Uri.encode(extra)) else activity.toast("仅支持网络图片")
            }
            add(R.drawable.ic_share, "分享图片地址", null) { shareText("图片", extra) }
        }
        return true
    }
}
