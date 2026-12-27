package com.vela.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.Prefs
import com.vela.browser.data.SiteConfig
import com.vela.browser.data.SiteConfigStore
import com.vela.browser.data.permLabel
import com.vela.browser.data.uaLabel

class SiteConfigActivity : Activity() {
    companion object {
        const val EXTRA_DOMAIN = "domain"
        const val EXTRA_FLAGS = "flags"
    }

    private lateinit var prefs: Prefs
    private lateinit var store: SiteConfigStore
    private lateinit var content: LinearLayout
    private lateinit var host: String
    private lateinit var cfg: SiteConfig

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        store = prefs.siteConfigs
        host = SiteConfig.normalizeHost(intent.getStringExtra(EXTRA_DOMAIN) ?: intent.data?.toString())
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
        applySystemBars()
        if (host.isEmpty()) { toast("无效的网站"); finish(); return }
        val stored = store.get(host)
        cfg = stored ?: SiteConfig()
                
        if (stored == null && (intent.getIntExtra(EXTRA_FLAGS, 0) and 4) != 0) cfg.setEnabled(true)

        val pal = palette()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pal.bg) }
        setContentView(root)
        root.applyInsets(true)

        val toolbar = buildAppToolbar("网站设定") { finish() }
        (toolbar.getChildAt(0) as? LinearLayout)?.addView(
            textButton("重置", pal.accent) { confirmReset() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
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

        installAppBackHandler { finish() }
        render()
    }

    override fun onDestroy() {
        removeAppBackHandler()
        super.onDestroy()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finish()
    }

    // ------------------------------------------------------------------ row rendering
    private fun render() {
        content.removeAllViews()
        val status = when {
            cfg.isEnabled() -> "已启用"
            store.get(host) == null -> "未配置"
            else -> "已停用"
        }
        addSwitchRow(
            title = "启用 \"$host\" 的网站设定",
            summary = status,
            checked = cfg.isEnabled()
        ) { checked ->
            cfg.setEnabled(checked)
            commit()
            render()
        }

        addSection("内容")
        addRow("布局缩放", "${cfg.layoutZoom}%") {
            showLayoutZoomSheet(host, cfg.layoutZoom) { value ->
                cfg.layoutZoom = value
                commit()
                render()
            }
        }
        addRow("字体大小", textSizeSummary()) { showTextSizeDialog() }
        addRow("浏览器标识", uaSummary()) { showUaDialog() }
        addRow("电脑模式", onOff(cfg.boolValue(SiteConfig.DESKTOP, prefs.desktopDefault), !cfg.override(SiteConfig.DESKTOP))) { showDesktopDialog() }
        addRow("图像", imagesSummary()) { showImagesDialog() }

        addSection("基本")
        addRow("广告拦截", onOff(cfg.boolValue(SiteConfig.ADBLOCK, prefs.adblockEnabled), !cfg.override(SiteConfig.ADBLOCK))) { showAdblockDialog() }

        addSection("权限")
        addRow("麦克风", permissionSummary(cfg.microphone(), if (prefs.microphoneAskFirst) "优先询问" else "已禁止")) { showPermissionDialog("麦克风", SiteConfig.MICROPHONE, SiteConfig.MICROPHONE_ASK, if (prefs.microphoneAskFirst) 3 else 2) { cfg.setMicrophone(it) } }
        addRow("摄像头", permissionSummary(cfg.camera(), if (prefs.cameraAskFirst) "优先询问" else "已禁止")) { showPermissionDialog("摄像头", SiteConfig.CAMERA, SiteConfig.CAMERA_ASK, if (prefs.cameraAskFirst) 3 else 2) { cfg.setCamera(it) } }
        addRow("剪贴板", permissionSummary(cfg.clipboard(), permLabel(prefs.clipboardPolicy))) { showPermissionDialog("剪贴板", SiteConfig.CLIPBOARD, SiteConfig.CLIPBOARD_ASK, prefs.clipboardPolicy) { cfg.setClipboard(it) } }
        addRow("打开应用", permissionSummary(cfg.openApp(), permLabel(prefs.openAppPolicy))) { showPermissionDialog("打开应用", SiteConfig.OPEN_APP, SiteConfig.OPEN_APP_ASK, prefs.openAppPolicy) { cfg.setOpenApp(it) } }
        addRow(
            "页面重定向",
            run {
                val allowed = cfg.redirectAllowed(!prefs.redirectAskFirst)
                val label = if (allowed) "允许" else "重定向到非同源页面前先询问"
                if (cfg.override(SiteConfig.PAGE_REDIRECT)) label else "$label（默认）"
            }
        ) { showRedirectDialog() }
        addRow("位置信息", permissionSummary(cfg.location(), if (prefs.locationAskFirst) "优先询问" else "已禁止")) { showPermissionDialog("位置信息", SiteConfig.LOCATION, SiteConfig.LOCATION_ASK, if (prefs.locationAskFirst) 3 else 2) { cfg.setLocation(it) } }

        addSection("高级")
        addRow("JavaScript", allowBlock(cfg.boolValue(SiteConfig.JAVASCRIPT, prefs.jsEnabled), !cfg.override(SiteConfig.JAVASCRIPT))) { showJsDialog() }
        addRow("返回不重载", onOff(cfg.boolValue(SiteConfig.SMART_BACK, prefs.smartBack), !cfg.override(SiteConfig.SMART_BACK))) { showSmartBackDialog() }
    }

    private fun commit() {
        store.put(host, cfg)
    }

    private fun resetCfg() {
        cfg = SiteConfig()
    }

    private fun confirmReset() {
        appAlert(
            title = "重置",
            message = "这将重置 $host 的站点设定。",
            positive = "重置",
            negative = "取消",
            onPositive = {
                store.remove(host)
                resetCfg()
                render()
                toast("已重置 $host 的站点设定")
            }
        )
    }

    // ------------------------------------------------------------------ summary strings
    private fun onOff(value: Boolean, isDefault: Boolean): String =
        (if (value) "打开" else "关闭") + if (isDefault) "（默认）" else ""

    private fun allowBlock(value: Boolean, isDefault: Boolean): String =
        (if (value) "允许" else "已禁止") + if (isDefault) "（默认）" else ""

    private fun textSizeSummary(): String {
        val eff = cfg.textZoom(prefs.textZoom)
        return "$eff%" + if (eff != cfg.textZoom(0)) "（默认）" else ""
    }

    private fun imagesSummary(): String {
        if (cfg.override(SiteConfig.IMAGES)) return if (cfg.flagValue(SiteConfig.IMAGES)) "允许" else "已禁止"
        val g = when {
            prefs.hideImagesOnlyWifi -> "仅在 Wi-Fi 连接时允许"
            prefs.imagesEnabled -> "允许"
            else -> "已禁止"
        }
        return "$g（默认）"
    }

    private fun uaSummary(): String {
        return when (cfg.uaChoice) {
            SiteConfig.DEFAULT_UA -> {
                val name = when {
                    prefs.uaPreset < 0 -> prefs.customUa.trim().ifEmpty { "自定义" }
                    prefs.uaPreset == 0 -> "默认"
                    else -> uaLabel(-prefs.uaPreset)
                }
                "$name（默认）"
            }
            SiteConfig.CUSTOM_UA -> cfg.customUa.orEmpty()
            else -> uaLabel(cfg.uaChoice)
        }
    }

    private fun permissionSummary(state: Int, globalLabel: String): String {
        if (state == 0) return "$globalLabel（默认）"
        return when (state) {
            1 -> "允许"
            2 -> "已禁止"
            3 -> "优先询问"
            else -> globalLabel
        }
    }

    // ------------------------------------------------------------------ row builders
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

    private fun addRow(title: String, summary: String?, onClick: () -> Unit) {
        content.addView(
            appSettingRow(title, summary, enabled = cfg.isEnabled(), onClick = if (cfg.isEnabled()) onClick else null),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun addSwitchRow(title: String, summary: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
        val pal = palette()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(12))
            foreground = ripple(false)
            isClickable = true
            setOnClickListener { }
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.text)
            maxLines = 2
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!summary.isNullOrEmpty()) column.addView(TextView(this).apply {
            text = summary
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(pal.muted)
            setPadding(0, dp(2), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(makeSwitch(checked, pal) { onChange(it) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // ------------------------------------------------------------------ dialogs
    private fun showDesktopDialog() {
        val g = prefs.desktopDefault
        val items = listOf("${if (g) "打开" else "关闭"}（默认）" to null, "打开" to null, "关闭" to null)
        val current = if (!cfg.override(SiteConfig.DESKTOP)) 0 else if (cfg.flagValue(SiteConfig.DESKTOP)) 1 else 2
        appChoiceSheet("电脑模式", items, current) { i ->
            when (i) {
                0 -> cfg.clearOverride(SiteConfig.DESKTOP)
                1 -> cfg.setDesktop(true)
                2 -> cfg.setDesktop(false)
            }
            commit(); render()
        }
    }

    private fun showImagesDialog() {
        val g = if (prefs.hideImagesOnlyWifi) "仅在 Wi-Fi 连接时允许" else if (prefs.imagesEnabled) "允许" else "已禁止"
        val items = listOf("$g（默认）" to null, "允许" to null, "禁止" to null)
        val current = if (!cfg.override(SiteConfig.IMAGES)) 0 else if (cfg.flagValue(SiteConfig.IMAGES)) 1 else 2
        appChoiceSheet("图像", items, current) { i ->
            when (i) {
                0 -> cfg.clearOverride(SiteConfig.IMAGES)
                1 -> cfg.setImages(true)
                2 -> cfg.setImages(false)
            }
            commit(); render()
        }
    }

    private fun showAdblockDialog() {
        val g = prefs.adblockEnabled
        val items = listOf("${if (g) "打开" else "关闭"}（默认）" to null, "打开" to null, "关闭" to null)
        val current = if (!cfg.override(SiteConfig.ADBLOCK)) 0 else if (cfg.flagValue(SiteConfig.ADBLOCK)) 1 else 2
        appChoiceSheet("广告拦截", items, current) { i ->
            when (i) {
                0 -> cfg.clearOverride(SiteConfig.ADBLOCK)
                1 -> cfg.setAdblock(true)
                2 -> cfg.setAdblock(false)
            }
            commit(); render()
        }
    }

    private fun showJsDialog() {
        val g = prefs.jsEnabled
        val items = listOf("${if (g) "允许" else "禁止"}（默认）" to null, "允许" to null, "禁止" to null)
        val current = if (!cfg.override(SiteConfig.JAVASCRIPT)) 0 else if (cfg.flagValue(SiteConfig.JAVASCRIPT)) 1 else 2
        appChoiceSheet("JavaScript", items, current) { i ->
            when (i) {
                0 -> cfg.clearOverride(SiteConfig.JAVASCRIPT)
                1 -> cfg.setJs(true)
                2 -> cfg.setJs(false)
            }
            commit(); render()
        }
    }

    private fun showSmartBackDialog() {
        val g = prefs.smartBack
        val items = listOf("${if (g) "打开" else "关闭"}（默认）" to null, "打开" to null, "关闭" to null)
        val current = if (!cfg.override(SiteConfig.SMART_BACK)) 0 else if (cfg.flagValue(SiteConfig.SMART_BACK)) 1 else 2
        appChoiceSheet("返回不重载", items, current) { i ->
            when (i) {
                0 -> cfg.clearOverride(SiteConfig.SMART_BACK)
                1 -> cfg.setSmartBack(true)
                2 -> cfg.setSmartBack(false)
            }
            commit(); render()
        }
    }

    private fun showRedirectDialog() {
        val g = if (prefs.redirectAskFirst) "重定向到非同源页面前先询问" else "允许"
        val items = listOf("$g（默认）" to null, "允许" to null, "重定向到非同源页面前先询问" to null)
        val current = if (!cfg.override(SiteConfig.PAGE_REDIRECT)) 0 else if (cfg.redirectAllowed(false)) 1 else 2
        appChoiceSheet("页面重定向", items, current) { i ->
            when (i) {
                0 -> cfg.clearOverride(SiteConfig.PAGE_REDIRECT)
                1 -> cfg.setRedirectAllowed(true)
                2 -> cfg.setRedirectAllowed(false)
            }
            commit(); render()
        }
    }

    private fun showPermissionDialog(
        title: String,
        enableBit: Int,
        askBit: Int,
        globalState: Int,
        apply: (Int) -> Unit
    ) {
        val items = listOf(
            "${permLabel(globalState)}（默认）" to null,
            "允许" to null,
            "禁止" to null,
            "优先询问" to null
        )
        appChoiceSheet(title, items, cfg.permissionState(enableBit, askBit)) { i ->
            apply(i)
            commit(); render()
        }
    }

    private fun showUaDialog() {
        val custom = cfg.customUa.orEmpty()
        val items = ArrayList<Pair<String, String?>>()
        items.add("${globalUaDisplay()}（默认）" to null)
        items.add("默认" to null)
        for (id in 1..8) items.add(uaLabel(-id) to null)
        items.add("自定义" to custom.ifBlank { null })
        val current = when (val c = cfg.uaChoice) {
            SiteConfig.DEFAULT_UA -> 0
            SiteConfig.CUSTOM_UA -> 10
            else -> if (c == 0) 1 else (-c).coerceIn(1, 8) + 1
        }
        appChoiceSheet("浏览器标识", items, current) { i ->
            when {
                i == 10 -> appInputDialog(
                    title = "自定义",
                    initial = custom,
                    hint = "浏览器标识",
                    onOk = { text ->
                        cfg.customUa = text.trim().ifEmpty { null }
                        cfg.uaChoice = SiteConfig.CUSTOM_UA
                        commit(); render()
                    }
                )
                i == 0 -> { cfg.uaChoice = SiteConfig.DEFAULT_UA; commit(); render() }
                i == 1 -> { cfg.uaChoice = 0; commit(); render() }
                else -> { cfg.uaChoice = -(i - 1); commit(); render() }
            }
        }
    }

    private fun globalUaDisplay(): String = when {
        prefs.uaPreset < 0 -> prefs.customUa.trim().ifEmpty { "自定义" }
        prefs.uaPreset == 0 -> "默认"
        else -> uaLabel(-prefs.uaPreset)
    }

    private fun showTextSizeDialog() {
        val pal = palette()
        val (dialog, root, _) = buildAppDialog()
        val eff = cfg.textZoom(prefs.textZoom)
        val hasExplicit = cfg.textSize > 0

        root.addView(TextView(this).apply {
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * eff / 100f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        root.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val seek = SeekBar(this).apply {
            max = 30
            progress = ((eff - 50) / 5).coerceIn(0, 30)
            setPadding(dp(16), 0, dp(16), 0)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * ((value * 5 + 50) / 100f))
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) { }
            override fun onStopTrackingTouch(seekBar: SeekBar?) { }
        })
        root.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(Space(this), LinearLayout.LayoutParams(0, dp(12)))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, 0, dp(8), 0)
        }
        fun addButton(label: String, action: () -> Unit) {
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
        addButton("取消") { dialog.dismiss() }
        if (hasExplicit) addButton("重置") {
            dialog.dismiss()
            cfg.textSize = 0
            commit(); render()
        }
        addButton("确定") {
            dialog.dismiss()
            cfg.textSize = (seek.progress * 5) + 50
            commit(); render()
        }
        root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}
