package com.vela.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.Prefs
import com.vela.browser.data.PrivacySettingsStore
import com.vela.browser.data.SiteConfig
import com.vela.browser.data.SiteConfigStore
import com.vela.browser.data.permLabel
import com.vela.browser.data.uaLabel
import com.vela.browser.tabs.UaPresets

class SiteSettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private val privacy: PrivacySettingsStore by lazy { PrivacySettingsStore(this) }
    private lateinit var store: SiteConfigStore
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private var page = 0   

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        store = prefs.siteConfigs
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
        applySystemBars()
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(root)
        root.applyInsets(true)
        installAppBackHandler { handleBack() }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::root.isInitialized) render()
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
        if (page == 1) { page = 0; render() } else finish()
    }

    private fun bump() {
        // Tell MainActivity that global defaults changed so it reloads open tabs on return.
        store.bumpRevision()
    }

    private fun render() {
        val pal = palette()
        root.removeAllViews()
        root.setBackgroundColor(pal.bg)
        val toolbar = buildAppToolbar(if (page == 0) "网站设定" else "所有网站") { handleBack() }
        if (page == 1) {
            (toolbar.getChildAt(0) as? LinearLayout)?.addView(
                textButton("新建", pal.accent) { showAddHostDialog() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = ScrollView.OVER_SCROLL_NEVER
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(24))
        }
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (page == 0) renderGlobal() else renderSiteList()
    }

    private fun addSection(title: String) {
        val pal = palette()
        content.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(pal.muted)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(14), dp(16), dp(4))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun addRow(title: String, summary: String?, onClick: (() -> Unit)? = null): LinearLayout {
        val row = appSettingRow(title, summary, onClick = onClick)
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun onOff(v: Boolean): String = if (v) "打开" else "关闭"

    private fun allowedLabel(v: Boolean): String = if (v) "允许" else "已禁止"

    private fun policyLabel(v: Int): String = when (v) {
        1 -> "允许"
        2 -> "禁止"
        3 -> "优先询问"
        else -> "允许"
    }

    private fun askFirstLabel(v: Boolean): String = if (v) "优先询问" else "已禁止"

    private fun renderGlobal() {
        addRow("所有网站", null) { page = 1; render() }
        addSection("内容")
        addRow("字体大小", "${prefs.textZoom}%") { showGlobalTextSizeDialog() }
        addRow("浏览器标识", globalUaDisplay()) { showGlobalUaDialog() }
        addRow("电脑模式", onOff(prefs.desktopDefault)) { showTwoChoice("电脑模式", "打开", !prefs.desktopDefault) { prefs.desktopDefault = it } }
        addRow("图像", globalImagesSummary()) { showGlobalImagesDialog() }
        addSection("基本")
        addRow("广告拦截", onOff(prefs.adblockEnabled)) { showTwoChoice("广告拦截", "打开", prefs.adblockEnabled) { prefs.adblockEnabled = it } }
        addSection("权限")
        addRow("麦克风", askFirstLabel(prefs.microphoneAskFirst)) {
            appChoiceSheet("麦克风", listOf("优先询问" to "网站需先询问并得到许可才能使用麦克风", "已禁用" to "禁止网站使用麦克风"), if (prefs.microphoneAskFirst) 0 else 1) { i ->
                prefs.microphoneAskFirst = i == 0; bump(); render()
            }
        }
        addRow("摄像头", askFirstLabel(prefs.cameraAskFirst)) {
            appChoiceSheet("摄像头", listOf("优先询问" to "网站需先询问并得到许可才能使用摄像头", "已禁用" to "禁止网站使用摄像头"), if (prefs.cameraAskFirst) 0 else 1) { i ->
                prefs.cameraAskFirst = i == 0; bump(); render()
            }
        }
        addRow("剪贴板", policyLabel(prefs.clipboardPolicy)) { showPolicyDialog("剪贴板", prefs.clipboardPolicy) { prefs.clipboardPolicy = it } }
        addRow("打开应用", policyLabel(prefs.openAppPolicy)) { showPolicyDialog("打开应用", prefs.openAppPolicy) { prefs.openAppPolicy = it } }
        addRow("页面重定向", if (prefs.redirectAskFirst) "重定向到非同源页面前先询问" else "允许") {
            appChoiceSheet("页面重定向", listOf("允许" to null, "重定向到非同源页面前先询问" to null), if (prefs.redirectAskFirst) 1 else 0) { i ->
                prefs.redirectAskFirst = i == 1; bump(); render()
            }
        }
        addRow("位置信息", askFirstLabel(prefs.locationAskFirst)) {
            appChoiceSheet("位置信息", listOf("优先询问" to "网站需先询问并得到许可才能使用位置信息", "已禁用" to "禁止网站使用位置信息"), if (prefs.locationAskFirst) 0 else 1) { i ->
                prefs.locationAskFirst = i == 0; bump(); render()
            }
        }
        addSection("高级")
        addRow("JavaScript", allowedLabel(prefs.jsEnabled)) { showTwoChoice("JavaScript", "打开", prefs.jsEnabled) { prefs.jsEnabled = it } }
        addRow("Cookies", cookiesSummary()) {
            appChoiceSheet("Cookies", listOf("允许" to null, "允许（第三方除外）" to null, "已禁止" to null), cookiesIndex()) { i ->
                when (i) {
                    0 -> { privacy.cookiesEnabled = true; privacy.thirdPartyCookies = true }
                    1 -> { privacy.cookiesEnabled = true; privacy.thirdPartyCookies = false }
                    2 -> privacy.cookiesEnabled = false
                }
                try { CookieManager.getInstance().setAcceptCookie(privacy.cookiesEnabled) } catch (_: Exception) { }
                bump(); render()
            }
        }
        addRow("弹出式窗口", if (prefs.popupAskFirst) "优先询问" else "允许") {
            appChoiceSheet("弹出式窗口", listOf("允许" to null, "优先询问" to null), if (prefs.popupAskFirst) 1 else 0) { i ->
                prefs.popupAskFirst = i == 1; bump(); render()
            }
        }
        addRow("返回不重载", onOff(prefs.smartBack)) { showTwoChoice("返回不重载", "打开", prefs.smartBack) { prefs.smartBack = it } }
    }

    /** Open/Close choice; [on] is the current value and [apply] receives the new one. */
    private fun showTwoChoice(title: String, onLabel: String, current: Boolean, apply: (Boolean) -> Unit) {
        val offLabel = if (onLabel == "打开") "关闭" else "关闭"
        appChoiceSheet(title, listOf(onLabel to null, offLabel to null), if (current) 0 else 1) { i ->
            apply(i == 0); bump(); render()
        }
    }

    private fun showPolicyDialog(title: String, current: Int, apply: (Int) -> Unit) {
        val values = listOf(1, 2, 3)
        appChoiceSheet(title, listOf("允许" to null, "禁止" to null, "优先询问" to null), values.indexOf(current).coerceAtLeast(0)) { i ->
            apply(values[i]); bump(); render()
        }
    }

    private fun globalImagesSummary(): String = when {
        prefs.hideImagesOnlyWifi -> "仅在 Wi-Fi 连接时允许"
        prefs.imagesEnabled -> "允许"
        else -> "已禁止"
    }

    private fun showGlobalImagesDialog() {
        val current = when { prefs.hideImagesOnlyWifi -> 1; prefs.imagesEnabled -> 0; else -> 2 }
        appChoiceSheet("图像", listOf("允许" to null, "仅在 Wi-Fi 连接时允许" to null, "已禁止" to null), current) { i ->
            when (i) {
                0 -> { prefs.imagesEnabled = true; prefs.hideImagesOnlyWifi = false }
                1 -> { prefs.imagesEnabled = true; prefs.hideImagesOnlyWifi = true }
                2 -> { prefs.imagesEnabled = false; prefs.hideImagesOnlyWifi = false }
            }
            bump(); render()
        }
    }

    private fun cookiesIndex(): Int = when {
        !privacy.cookiesEnabled -> 2
        !privacy.thirdPartyCookies -> 1
        else -> 0
    }

    private fun cookiesSummary(): String = when {
        !privacy.cookiesEnabled -> "已禁止"
        !privacy.thirdPartyCookies -> "允许（第三方除外）"
        else -> "允许"
    }

    private fun globalUaDisplay(): String = when {
        prefs.uaPreset < 0 -> prefs.customUa.trim().ifEmpty { "自定义" }
        prefs.uaPreset == 0 -> "默认"
        else -> uaLabel(-prefs.uaPreset)
    }

    private fun showGlobalUaDialog() {
        val items = UaPresets.LIST.map { p ->
            (if (p.id == 0) "默认" else uaLabel(-p.id)) to (if (p.id == 0) "跟随系统" else p.ua.take(58) + "…")
        } + ("自定义" to prefs.customUa.takeIf { it.isNotBlank() })
        val current = if (prefs.uaPreset < 0) UaPresets.LIST.size else UaPresets.LIST.indexOfFirst { it.id == prefs.uaPreset }.coerceAtLeast(0)
        appChoiceSheet("浏览器标识", items, current) { i ->
            if (i == UaPresets.LIST.size) {
                appInputDialog("自定义浏览器标识", prefs.customUa, "Mozilla/5.0 …") { text ->
                    prefs.customUa = text.trim(); prefs.uaPreset = -1; bump(); render()
                }
            } else {
                prefs.uaPreset = UaPresets.LIST[i].id
                bump(); render()
            }
        }
    }

    private fun showGlobalTextSizeDialog() {
        val pal = palette()
        val (dialog, box, _) = buildAppDialog()
        box.addView(TextView(this).apply {
            text = "字体大小"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.text)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val preview = TextView(this).apply {
            text = "却记从来意，翻疑梦里游。"
            gravity = Gravity.CENTER
            setTextColor(pal.text)
            minHeight = dp(76)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * prefs.textZoom / 100f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        box.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val seek = SeekBar(this).apply {
            max = 30
            progress = ((prefs.textZoom - 50) / 5).coerceIn(0, 30)
            setPadding(dp(16), 0, dp(16), 0)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * ((value * 5 + 50) / 100f))
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) { }
            override fun onStopTrackingTouch(seekBar: SeekBar?) { }
        })
        box.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(Space(this), LinearLayout.LayoutParams(0, dp(12)))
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
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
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
        button("重置") { dialog.dismiss(); prefs.textZoom = 100; bump(); render() }
        button("确定") { dialog.dismiss(); prefs.textZoom = (seek.progress * 5) + 50; bump(); render() }
        box.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun renderSiteList() {
        val hosts = store.hosts()
        if (hosts.isEmpty()) {
            content.addView(appSettingNote("还没有网站设定。点击右上角「新建」，输入网站域名后即可为该网站单独配置。"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }
        for (host in hosts) {
            val c = store.get(host)
            val row = addRow(host, c?.summary(prefs)) {
                startActivity(android.content.Intent(this, SiteConfigActivity::class.java)
                    .putExtra(SiteConfigActivity.EXTRA_DOMAIN, host))
            }
            row.isLongClickable = true
            row.setOnLongClickListener { showHostMenu(host); true }
        }
        content.addView(Space(this), LinearLayout.LayoutParams(0, dp(12)))
        addRow("删除全部网站设定", "删除全部 ${hosts.size} 个域名的网站设定") {
            appAlert(
                title = "删除全部网站设定",
                message = "将删除全部 ${hosts.size} 个域名的网站设定，全部网站将恢复使用默认设置。",
                positive = "删除", negative = "取消",
                onPositive = {
                    store.clearAll()
                    render()
                    toast("已删除全部网站设定")
                }
            )
        }
    }

    private fun showAddHostDialog() {
        appInputDialog(title = "新建", initial = "", hint = "www.example.com", positive = "确定") { text ->
            val h = SiteConfig.normalizeHost(text)
            if (h.isEmpty()) { toast("请输入有效的网站域名"); return@appInputDialog }

            startActivity(android.content.Intent(this, SiteConfigActivity::class.java)
                .putExtra(SiteConfigActivity.EXTRA_DOMAIN, h))
        }
    }

    private fun showHostMenu(host: String) {
        appChoiceSheet(host, listOf("编辑域名" to null, "重置网站设定" to null, "删除网站设定" to null)) { i ->
            when (i) {
                0 -> appInputDialog(title = "编辑域名", initial = host, hint = "www.example.com", positive = "确定") { text ->
                    val h = SiteConfig.normalizeHost(text)
                    if (h.isEmpty() || h == host) return@appInputDialog
                    if (store.rename(host, h)) render()
                    else toast("$h 的网站设定已存在。")
                }
                1 -> appAlert(
                    title = "重置", message = "这将重置 $host 的站点设定。",
                    positive = "重置", negative = "取消",
                    onPositive = { store.remove(host); render(); toast("已重置 $host 的站点设定") }
                )
                2 -> appAlert(
                    title = "删除网站设定", message = "确定删除 $host 的网站设定吗？",
                    positive = "删除", negative = "取消",
                    onPositive = { store.remove(host); render(); toast("已删除 $host 的网站设定") }
                )
            }
        }
    }
}
