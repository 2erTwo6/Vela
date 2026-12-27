package com.vela.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.Library
import com.vela.browser.data.Prefs
import java.io.File
import java.io.FileOutputStream

class HomeStyleActivity : Activity() {

    private lateinit var store: HomeStyleStore
    private lateinit var library: Library
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var preview: WebView
    /** The emulator's TCG WebView renderer can die; keep the page alive and stop previewing. */
    private var previewGone = false
    private lateinit var toolbarTitle: TextView

    /** -1 = section chooser; otherwise one of [SECTION_LOGO]..[SECTION_ADVANCED]. */
    private var section = -1

    companion object {
        private const val KEY_SECTION = "home_style_section"
        private const val REQ_LOGO_IMAGE = 701
        private const val REQ_BG_PICK_IMAGE = 702

        private const val SECTION_LOGO = 0
        private const val SECTION_SEARCH = 1
        private const val SECTION_BACKGROUND = 2
        private const val SECTION_FAVORITES = 3
        private const val SECTION_ADVANCED = 4

        private val LOGO_CHOICES = listOf(
            "默认" to "使用内置 Vela 标识",
            "图片" to "从本地选择一张图片",
            "文字" to "以文字作为 Logo",
            "HTML 代码" to "输入自定义 HTML",
            "无" to "不显示 Logo"
        )

        private val BACKGROUND_COLORS = listOf(
            -13928247 to "Classic blue",
            -13287859 to "Indigo",
            -7707309 to "Leather",
            -4162752 to "Walnut",
            -1919870 to "Birch",
            -11776948 to "Limestone",
            -3848376 to "Red",
            -482746 to "Orange",
            -79799 to "Yellow",
            -4931980 to "Green",
            -9780028 to "Cyan",
            -10391622 to "Blue",
            -6592854 to "Purple",
            -3432857 to "Brown",
            -6578261 to "Light grey",
            -9876171 to "Maroon",
            -6801101 to "Light Pink",
            -2519416 to "Carnation",
            -2121393 to "Hay",
            -10790341 to "Tawny",
            -4480632 to "Light brown",
            -10727322 to "Deep purple"
        )
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        store = HomeStyleStore(this)
        library = (application as VelaApp).library
        prefs = Prefs(this)
        section = savedInstanceState?.getInt(KEY_SECTION, -1) ?: -1
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
        applySystemBars()
        val pal = palette()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        setContentView(root)
        root.applyInsets(true)

        val toolbar = buildAppToolbar("定制") { handleBack() }
        toolbarTitle = toolbar.findViewWithTag("ui_toolbar_title") ?: TextView(this)
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val previewHolder = FrameLayout(this).apply {
            setBackgroundColor(pal.bg)
            clipChildren = true
        }
        preview = WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            setBackgroundColor(pal.bg)
            isClickable = false
            isFocusable = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            scaleX = 0.95f
            scaleY = 0.95f
            webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: android.webkit.RenderProcessGoneDetail?
                ): Boolean {
                    // A dead renderer cannot be reused. Returning true tells the framework the
                    // crash is handled so the rest of the style editor (native rows) keeps working.
                    previewGone = true
                    return true
                }
            }
        }
        previewHolder.addView(
            preview,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        root.addView(
            previewHolder,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(236))
        )
        root.addView(
            View(this).apply { setBackgroundColor(pal.divider) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(AppDims.TOOLBAR_DIVIDER_DP))
        )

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

        installAppBackHandler { handleBack() }
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SECTION, section)
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) render()
    }

    override fun onDestroy() {
        removeAppBackHandler()
        if (::preview.isInitialized) {
            preview.stopLoading()
            (preview.parent as? ViewGroup)?.removeView(preview)
            preview.destroy()
        }
        super.onDestroy()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
        if (section != -1) {
            section = -1
            render()
        } else {
            finish()
        }
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================
    private fun sectionTitle(): String = when (section) {
        SECTION_LOGO -> "Logo"
        SECTION_SEARCH -> "搜索框"
        SECTION_BACKGROUND -> "背景"
        SECTION_FAVORITES -> "收藏"
        SECTION_ADVANCED -> "高级"
        else -> "定制"
    }

    private fun render() {
        if (!::content.isInitialized) return
        toolbarTitle.text = sectionTitle()
        content.removeAllViews()
        when (section) {
            SECTION_LOGO -> renderLogo()
            SECTION_SEARCH -> renderSearch()
            SECTION_BACKGROUND -> renderBackground()
            SECTION_FAVORITES -> renderFavorites()
            SECTION_ADVANCED -> renderAdvanced()
            else -> renderMain()
        }
        content.addView(Space(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)))
        refreshPreview()
    }

    private fun row(title: String, summary: String? = null, onClick: (() -> Unit)? = null) {
        content.addView(
            appSettingRow(title, summary, onClick = onClick),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun note(text: String) {
        content.addView(
            appSettingNote(text),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun changed() {
        render()
    }

    private fun refreshPreview() {
        if (!::preview.isInitialized || previewGone) return
        try {
            val html = VelaHomePage.build(this, library, prefs, isDarkTheme())
            preview.loadDataWithBaseURL(
                "file://" + filesDir.absolutePath + "/",
                html,
                "text/html",
                "utf-8",
                null
            )
        } catch (_: Exception) { }
    }

    // =====================================================================================
    // Section chooser
    // =====================================================================================
    private fun renderMain() {
        val s = store.snapshot()
        row("Logo", logoChoiceLabel(s.logoChoice)) { openSection(SECTION_LOGO) }
        row("搜索框", "圆角、不透明度、描边与样式") { openSection(SECTION_SEARCH) }
        row("背景", backgroundSummary(s)) { openSection(SECTION_BACKGROUND) }
        row("收藏", "尺寸、圆角与图标样式") { openSection(SECTION_FAVORITES) }
        row("高级", "搜索行为、自定义 CSS 与重置") { openSection(SECTION_ADVANCED) }
        row("恢复默认设置", "恢复全部主页样式") { confirmReset() }
        note("主页样式修改后立即写入，返回主页即生效。")
    }

    private fun openSection(value: Int) {
        section = value
        render()
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun logoChoiceLabel(choice: Int): String = when (choice) {
        0 -> "默认"
        1 -> "图片"
        2 -> "文字"
        3 -> "HTML 代码"
        4 -> "无"
        else -> "默认"
    }

    private fun fontStyleLabel(s: HomeStyleSnapshot): String = when {
        s.logoBold && s.logoItalic -> "粗体 斜体"
        s.logoBold -> "粗体"
        s.logoItalic -> "斜体"
        else -> "默认"
    }

    private fun renderLogo() {
        val s = store.snapshot()
        row("Logo", logoChoiceLabel(s.logoChoice)) {
            appChoiceSheet("Logo", LOGO_CHOICES, current = s.logoChoice) { i -> pickLogo(i) }
        }
        when (s.logoChoice) {
            0, 1 -> {
                row("宽度", if (s.logoWidth == 0) "自动" else "${s.logoWidth}px") {
                    sliderDialog("宽度", 10, 127, if (s.logoWidth == 0) 10 else s.logoWidth, "px") { v ->
                        store.setLogoInfo(
                            HomeStyleSnapshot.withBits(s.logoInfo, 0, 7, if (v == 10) 0 else v)
                        )
                        changed()
                    }
                }
                row("高度", "${if (s.logoHeight == 0) 72 else s.logoHeight}px") {
                    sliderDialog("高度", 10, 127, if (s.logoHeight == 0) 72 else s.logoHeight, "px") { v ->
                        store.setLogoInfo(
                            HomeStyleSnapshot.withBits(s.logoInfo, 7, 7, v)
                        )
                        changed()
                    }
                }
                row("圆角值", "${s.logoRadiusPercent}%") {
                    sliderDialog("圆角值", 0, 100, s.logoRadiusPercent, "%") { v ->
                        store.setLogoInfo(HomeStyleSnapshot.withBits(s.logoInfo, 14, 7, v))
                        changed()
                    }
                }
                note("图片 Logo 默认以 80×80、圆角 100% 显示；宽度设为自动时不额外输出尺寸规则。")
            }
            2 -> {
                row("字体大小", "${s.logoFontSize.coerceIn(10, 63)}px") {
                    sliderDialog("字体大小", 10, 63, s.logoFontSize.coerceIn(10, 63), "px") { v ->
                        store.setLogoInfo(HomeStyleSnapshot.withBits(s.logoInfo, 21, 6, v))
                        changed()
                    }
                }
                val items = listOf(
                    "默认" to "正常字重，非斜体",
                    "粗体" to "font-weight: bold",
                    "斜体" to "font-style: italic",
                    "粗体 + 斜体" to "同时使用粗体与斜体"
                )
                val current = when {
                    s.logoBold && s.logoItalic -> 3
                    s.logoBold -> 1
                    s.logoItalic -> 2
                    else -> 0
                }
                row("字体风格", fontStyleLabel(s)) {
                    appChoiceSheet("字体风格", items, current = current) { i ->
                        var raw = store.snapshot().logoInfo
                        raw = HomeStyleSnapshot.withBits(raw, 27, 1, if (i == 1 || i == 3) 1 else 0)
                        raw = HomeStyleSnapshot.withBits(raw, 28, 1, if (i == 2 || i == 3) 1 else 0)
                        store.setLogoInfo(raw)
                        changed()
                    }
                }
                note("文字、HTML 与图片 Logo 共用 .logo 的字体大小与粗体/斜体样式。")
            }
        }
    }

    private fun pickLogo(index: Int) {
        val s = store.snapshot()
        when (index) {
            0 -> {
                                
                store.setLogoChoice(0)
                store.setLogoHtml(null)
                var raw = s.logoInfo
                raw = HomeStyleSnapshot.withBits(raw, 7, 7, 72)
                raw = HomeStyleSnapshot.withBits(raw, 0, 7, 0)
                raw = HomeStyleSnapshot.withBits(raw, 14, 7, 0)
                store.setLogoInfo(raw)
                changed()
            }
            1 -> pickImage(REQ_LOGO_IMAGE)
            2 -> appInputDialog(
                title = "文字",
                initial = if (s.logoChoice == 2) s.logoHtml.orEmpty() else "",
                positive = "确定"
            ) { text ->
                store.setLogoChoice(2)
                store.setLogoHtml(text.trim().ifEmpty { "<br>" })
                changed()
            }
            3 -> appInputDialog(
                title = "HTML 代码",
                initial = if (s.logoChoice == 3) s.logoHtml.orEmpty() else "",
                positive = "确定",
                multiline = true
            ) { text ->
                store.setLogoChoice(3)
                store.setLogoHtml(text.trim().ifEmpty { "<br>" })
                changed()
            }
            4 -> {
                                
                store.setLogoChoice(4)
                store.setLogoHtml("<br>")
                changed()
            }
        }
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderSearch() {
        val s = store.snapshot()
        row("圆角值", "${s.searchRadiusPercent}%") {
            sliderDialog("圆角值", 0, 100, s.searchRadiusPercent, "%") { v ->
                store.setSearchInfo(HomeStyleSnapshot.withBits(s.searchInfo, 0, 7, v)); changed()
            }
        }
        row("不透明度", "${s.searchOpacityPercent}%") {
            sliderDialog("不透明度", 0, 100, s.searchOpacityPercent, "%") { v ->
                store.setSearchInfo(HomeStyleSnapshot.withBits(s.searchInfo, 7, 7, v)); changed()
            }
        }
        row("描边粗细", "${s.searchStrokeWidth}px") {
            sliderDialog("描边粗细", 0, 7, s.searchStrokeWidth, "px") { v ->
                store.setSearchInfo(HomeStyleSnapshot.withBits(s.searchInfo, 21, 3, v)); changed()
            }
        }
        row("描边不透明度", "${s.searchStrokeOpacityPercent}%") {
            sliderDialog("描边不透明度", 0, 100, s.searchStrokeOpacityPercent, "%") { v ->
                store.setSearchInfo(HomeStyleSnapshot.withBits(s.searchInfo, 14, 7, v)); changed()
            }
        }
        row("搜索框样式", if (s.searchUsingLine) "线条" else "矩形") {
            store.setSearchInfo(
                HomeStyleSnapshot.withBits(s.searchInfo, 24, 1, if (s.searchUsingLine) 0 else 1)
            )
            changed()
        }
        if (s.searchUsingLine) {
            note("「线条」样式下，搜索框只绘制底边，不透明度与圆角滑杆不参与渲染。")
        }
        note("搜索框的显示、位置与模糊效果位于「高级」。")
    }

    // =====================================================================================
    // Background (ib + jb)
    // =====================================================================================
    private fun backgroundSummary(s: HomeStyleSnapshot): String = when {
        !s.bgImage.isNullOrEmpty() -> "图片"
        s.bgColor == HomeStyleSnapshot.NO_COLOR -> "默认"
        else -> BACKGROUND_COLORS.firstOrNull { it.first == s.bgColor }?.second ?: "自定义颜色"
    }

    private fun renderBackground() {
        val s = store.snapshot()
        row("背景", backgroundSummary(s)) {
            val items = ArrayList<Pair<String, String?>>()
            items.add("默认" to "跟随应用主题背景")
            items.add("图片" to "从本地选择一张图片")
            for ((c, name) in BACKGROUND_COLORS) {
                items.add(name to String.format("#%06x", c and 0xFFFFFF))
            }
            val current = when {
                !s.bgImage.isNullOrEmpty() -> 1
                s.bgColor == HomeStyleSnapshot.NO_COLOR -> 0
                else -> BACKGROUND_COLORS.indexOfFirst { it.first == s.bgColor }.let { if (it < 0) -1 else it + 2 }
            }
            appChoiceSheet("背景", items, current = current) { i ->
                when (i) {
                    0 -> {
                        store.setBgImage(null); store.setBgColor(HomeStyleSnapshot.NO_COLOR); changed()
                    }
                    1 -> pickImage(REQ_BG_PICK_IMAGE)
                    else -> {
                        store.setBgImage(null)
                        store.setBgColor(BACKGROUND_COLORS[i - 2].first)
                        changed()
                    }
                }
            }
        }
        if (s.hasBackground) {
            row("移除背景", "恢复为跟随应用主题的背景") {
                store.setBgImage(null)
                store.setBgColor(HomeStyleSnapshot.NO_COLOR)
                changed()
            }
        }
        note("背景颜色或图片会写入主页样式，并用于预览与主页渲染。")
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderFavorites() {
        val s = store.snapshot()
        row("宽度", if (s.favRawWidth == 0) "自适应" else "${s.favRawWidth}px") {
            sliderDialog("宽度", 24, 80, if (s.favRawWidth == 0) 24 else s.favRawWidth, "px") { v ->
                store.setFavInfo(HomeStyleSnapshot.withBits(s.favInfo, 0, 7, if (v == 24) 0 else v)); changed()
            }
        }
        note("宽度或高度设为 24px 时表示「自适应」。")
        row("高度", if (s.favRawHeight == 0) "自适应" else "${s.favRawHeight}px") {
            sliderDialog("高度", 24, 80, if (s.favRawHeight == 0) 24 else s.favRawHeight, "px") { v ->
                store.setFavInfo(HomeStyleSnapshot.withBits(s.favInfo, 7, 7, if (v == 24) 0 else v)); changed()
            }
        }
        row("圆角值", "${s.favRadiusPercent}%") {
            sliderDialog("圆角值", 0, 100, s.favRadiusPercent, "%") { v ->
                store.setFavInfo(HomeStyleSnapshot.withBits(s.favInfo, 14, 7, v)); changed()
            }
        }
        row("图标样式", if (s.favIconDisabled) "文字" else "图标优先") {
            store.setFavInfo(
                HomeStyleSnapshot.withBits(s.favInfo, 21, 1, if (s.favIconDisabled) 0 else 1)
            )
            changed()
        }
        row("图标色彩", if (s.favColorDisabled) "透明" else "多彩") {
            store.setFavInfo(
                HomeStyleSnapshot.withBits(s.favInfo, 22, 1, if (s.favColorDisabled) 0 else 1)
            )
            changed()
        }
        note("「多彩」为收藏首字母生成彩色底；「透明」去掉底色。「图标优先/文字」用于站点图标显示，当前收藏数据尚未缓存站点图标，暂只保存设置。")
    }

    // =====================================================================================
        
    // =====================================================================================
    private fun renderAdvanced() {
        val s = store.snapshot()
        row("搜索位置", if (s.searchOnHomepage) "主页" else "地址栏") {
            store.setCustomInfo(
                HomeStyleSnapshot.withBits(s.customInfo, 9, 1, if (s.searchOnHomepage) 0 else 1)
            )
            changed()
        }
        row("搜索框效果", if (s.usingBlur) "透明" else "模糊") {
            store.setCustomInfo(
                HomeStyleSnapshot.withBits(s.customInfo, 0, 1, if (s.usingBlur) 0 else 1)
            )
            changed()
        }
        row("搜索区域", if (s.searchHidden) "隐藏" else "展示") {
            store.setCustomInfo(
                HomeStyleSnapshot.withBits(s.customInfo, 1, 1, if (s.searchHidden) 0 else 1)
            )
            changed()
        }
        row("自定义 CSS", s.customCss?.takeIf { it.isNotEmpty() }?.let { if (it.length > 24) "已设置（${it.length} 字符）" else it } ?: "未设置") {
            appInputDialog(
                title = "自定义 CSS",
                initial = s.customCss.orEmpty(),
                hint = "例如：body { background: #f5f5f5; }",
                positive = "保存",
                multiline = true
            ) { text ->
                store.setCustomCss(text.trim().ifEmpty { null })
                changed()
            }
        }
        row("恢复默认设置", "恢复 Logo、搜索框、背景、收藏与高级样式") { confirmReset() }
        note("「搜索位置」控制主页输入框还是地址栏触发搜索；「搜索框效果」切换透明模糊与半透明背景；隐藏「搜索区域」后主页内容会自动上移。")
    }

    // =====================================================================================
    // Shared dialogs / pickers
    // =====================================================================================
    private fun confirmReset() {
        appAlert(
            title = "重置为默认设置",
            message = "你确定继续吗？",
            positive = "确定",
            negative = "取消"
        ) {
            store.reset()
            changed()
            toast("已恢复默认主页样式")
        }
    }

    private fun sliderDialog(
        title: String,
        min: Int,
        max: Int,
        initial: Int,
        unit: String,
        onOk: (Int) -> Unit
    ) {
        val (dialog, root, pal) = buildAppDialog()
        root.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(pal.text)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val valueView = TextView(this).apply {
            text = "$initial$unit"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(pal.accent)
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        root.addView(valueView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val seek = SeekBar(this).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (initial - min).coerceIn(0, max - min)
            contentDescription = title
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                valueView.text = "${min + progress}$unit"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        root.addView(
            seek,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(4); bottomMargin = dp(4)
            }
        )
        root.addView(Space(this), LinearLayout.LayoutParams(0, dp(8)))
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, 0, dp(8), 0)
        }
        fun button(label: String, action: () -> Unit) {
            buttons.addView(TextView(this).apply {
                text = label.uppercase()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.accent)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                isAllCaps = true
                isSingleLine = true
                minHeight = dp(56)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                isClickable = true
                isFocusable = true
                foreground = ripple(true)
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        button("取消") { dialog.dismiss() }
        button("确定") {
            val v = min + seek.progress
            dialog.dismiss()
            onOk(v)
        }
        root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun pickImage(requestCode: Int) {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, requestCode)
        } catch (_: Exception) {
            toast("无法打开图片选择器")
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_LOGO_IMAGE -> {
                val bmp = decodeSampled(uri, 256) ?: run { toast("无法读取图片"); return }
                val file = try { savePng(bmp, "logo_custom") } catch (_: Exception) { null }
                if (file == null) { toast("无法保存图片"); return }
                val s = store.snapshot()
                var raw = s.logoInfo
                                
                raw = HomeStyleSnapshot.withBits(raw, 7, 7, 80)
                raw = HomeStyleSnapshot.withBits(raw, 0, 7, 80)
                raw = HomeStyleSnapshot.withBits(raw, 14, 7, 100)
                store.setLogoInfo(raw)
                store.setLogoChoice(1)
                store.setLogoHtml("<img class=\"smaller\" src=\"file://${file.absolutePath}\" />")
                changed()
            }
            REQ_BG_PICK_IMAGE -> {
                val bmp = decodeSampled(uri, 1600) ?: run { toast("无法读取图片"); return }
                val file = try { savePng(bmp, "home_bg") } catch (_: Exception) { null }
                if (file == null) { toast("无法保存图片"); return }
                                
                val pixel = try { bmp.getPixel(0, 0) } catch (_: Exception) { 0 }
                store.setBgImage(file.absolutePath)
                store.setBgColor(if (pixel == 0) Color.BLACK else pixel)
                store.setBgInfo(HomeStyleSnapshot.BACKGROUND_DEFAULT)
                changed()
            }
        }
    }

    private fun decodeSampled(uri: Uri, maxDimension: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (_: Exception) {
        null
    }

    /** Uses a timestamped file so a re-picked image can never be served from WebView's cache. */
    private fun savePng(bitmap: Bitmap, prefix: String): File {
        filesDir.listFiles()?.forEach { f ->
            if (f.name.startsWith(prefix + "_") && f.name.endsWith(".png")) f.delete()
        }
        val file = File(filesDir, prefix + "_" + System.currentTimeMillis() + ".png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

}
