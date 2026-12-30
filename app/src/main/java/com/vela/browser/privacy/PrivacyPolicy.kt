package com.vela.browser.privacy

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.vela.browser.*
import com.vela.browser.data.UrlTools
import com.vela.browser.tabs.BrowserTab
import com.vela.browser.ui.AppInterpolators

/**
 * Privacy-related browser policy that used to live in MainActivity: website permission
 * prompts, clearing browsing data, and the per-site security/info panel (certificate,
 * cookies, site settings and scripts).
 */
class PrivacyPolicy(private val activity: MainActivity) {

    private var pendingPermission: PermissionRequest? = null
    private var pendingLocalNetwork: ((Boolean) -> Unit)? = null
    private var siteInfoOverlay: View? = null
    private var siteInfoPanel: View? = null

    val isSiteInfoShowing: Boolean get() = siteInfoOverlay != null

    // ------------------------------------------------------------------------------------
    // Permissions
    // ------------------------------------------------------------------------------------
    fun onPermissionRequest(tab: BrowserTab, request: PermissionRequest) {
        val resources = request.resources.toList()
        val wantsVideo = resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        val wantsAudio = resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (!wantsVideo && !wantsAudio) { request.deny(); return }
        val site = UrlTools.host(tab.url)

        val micPolicy = activity.prefs.siteConfigs.effectiveMicrophone(site)
        val camPolicy = activity.prefs.siteConfigs.effectiveCamera(site)
        val policies = buildList {
            if (wantsVideo) add(camPolicy)
            if (wantsAudio) add(micPolicy)
        }
        if (policies.any { it == 2 }) { request.deny(); return }
        val label = when { wantsVideo && wantsAudio -> "摄像头和麦克风"; wantsVideo -> "摄像头"; else -> "麦克风" }
        val grantNow = {
            val needed = mutableListOf<String>()
            if (wantsVideo && activity.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) needed.add(android.Manifest.permission.CAMERA)
            if (wantsAudio && activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) needed.add(android.Manifest.permission.RECORD_AUDIO)
            if (needed.isEmpty()) { request.grant(request.resources) }
            else { pendingPermission = request; activity.requestPermissions(needed.toTypedArray(), MainActivity.REQ_MEDIA) }
        }
        if (policies.any { it == 3 }) {
            activity.appAlert("网站权限", "${UrlTools.rawHost(tab.url)} 请求使用$label。", positive = "允许", negative = "拒绝",
                onPositive = { grantNow() }, onNegative = { request.deny() }, onDismiss = { request.deny() })
        } else {
            grantNow()
        }
    }

    fun requestLocalNetwork(tab: BrowserTab, onResult: (Boolean) -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 37 || activity.current !== tab ||
            activity.isFinishing || activity.isDestroyed || pendingPermission != null || pendingLocalNetwork != null) {
            onResult(false)
            return
        }
        pendingLocalNetwork = { granted -> onResult(granted && activity.current === tab) }
        activity.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_LOCAL_NETWORK), MainActivity.REQ_LOCAL_NETWORK)
    }

    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode == MainActivity.REQ_LOCAL_NETWORK) {
            val result = pendingLocalNetwork
            pendingLocalNetwork = null
            result?.invoke(grantResults.singleOrNull() == PackageManager.PERMISSION_GRANTED)
            return true
        }
        if (requestCode != MainActivity.REQ_MEDIA) return false
        val p = pendingPermission
        pendingPermission = null
        if (p != null) {
            val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            if (granted) p.grant(p.resources) else p.deny()
        }
        return true
    }

    // ------------------------------------------------------------------------------------
    // Clear browsing data
    // ------------------------------------------------------------------------------------
    fun confirmClearBrowsingData() {
        activity.confirm("清除浏览数据", "将清除浏览历史、Cookies、缓存与网站数据。书签、脚本和下载文件会保留。", "清除") {
            val cleared = activity.library.clearHistory()
            try {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                WebViewDatabase.getInstance(activity).clearFormData()
                WebViewDatabase.getInstance(activity).clearHttpAuthUsernamePassword()
                SiteIcons.clear(activity)
                activity.current?.webView?.clearCache(true)
            } catch (_: Exception) { }
            activity.homeView.refresh()
            if (cleared) activity.toast("浏览数据已清除")
        }
    }

    // ------------------------------------------------------------------------------------
    // Site security / info panel
    // ------------------------------------------------------------------------------------
    fun showSiteInfo() {
        val tab = activity.current ?: return
        val url = tab.url.trim()
        val host = UrlTools.host(url)
        if (tab.isHome || host.isEmpty() || !UrlTools.isHttp(url)) {
            if (tab.isHome) activity.suggestions.startEditing() else activity.toast("请先打开网页")
            return
        }
        dismissSiteInfo(immediate = true)
        activity.tabSwitcher.dismiss(immediate = true)
        if (activity.suggestions.editing) activity.suggestions.endEditing()
        val pal = activity.palette()
        val certificate = try { tab.webView.certificate } catch (_: Throwable) { null }

        // The certificate accessor may be unavailable when the sandboxed renderer dies.
        // Keep the HTTPS presentation even when the certificate itself is missing.
        val secure = url.startsWith("https://", ignoreCase = true)
        val siteEnabled = activity.prefs.siteConfigs.get(host)?.isEnabled() == true
        val readerMode = tab.readerMode

        val overlay = android.widget.FrameLayout(activity).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            setOnClickListener { dismissSiteInfo() }
        }
        // The scrim fades independently from the sheet's own alpha/translationY animation.
        val scrim = View(activity).apply {
            setBackgroundColor(0x1F000000)
            isClickable = false
        }
        overlay.addView(scrim, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = AppPanelDrawable(pal.sheet, 0f, activity.dp(AppDims.SHEET_RADIUS_DP).toFloat())
            isClickable = true
            setOnClickListener { /* consume taps on the sheet */ }
        }

        val header = RelativeLayout(activity)
        val qrIcon = ImageView(activity).apply {
            id = View.generateViewId()
            contentDescription = "二维码"
            setImageResource(R.drawable.ic_ui_site_qrcode)
            setColorFilter(pal.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = activity.ripple(false)
            setOnClickListener {
                dismissSiteInfo()
                activity.qrController.showQrDialog(url)
            }
        }
        header.addView(qrIcon, RelativeLayout.LayoutParams(activity.dp(48), activity.dp(48)).apply {
            addRule(RelativeLayout.ALIGN_PARENT_END)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })

        val historyIcon = ImageView(activity).apply {
            id = View.generateViewId()
            contentDescription = "历史"
            setImageResource(R.drawable.ic_ui_menu_history)
            setColorFilter(pal.icon)
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = activity.ripple(false)
            setOnClickListener {
                dismissSiteInfo()
                activity.navigation.openLibrary("history", host)
            }
        }
        header.addView(historyIcon, RelativeLayout.LayoutParams(activity.dp(48), activity.dp(48)).apply {
            addRule(RelativeLayout.LEFT_OF, qrIcon.id)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })

        val urlView = TextView(activity).apply {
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
            setLineSpacing(activity.dp(2).toFloat(), 1f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPaddingRelative(activity.dp(4), activity.dp(2), activity.dp(4), activity.dp(2))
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
                    activity.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("链接", shownUrl))
                    activity.toast("已复制文本")
                } catch (_: Exception) { }
                true
            }
        }
        header.addView(urlView, RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.LEFT_OF, historyIcon.id)
            marginStart = activity.dp(12)
            bottomMargin = activity.dp(8)
        })

        val titleView = TextView(activity).apply {
            id = View.generateViewId()
            text = tab.title.trim().ifEmpty { "无标题" }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(pal.text)
            setLineSpacing(activity.dp(2).toFloat(), 1f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = true
            setPaddingRelative(activity.dp(16), activity.dp(12), activity.dp(4), activity.dp(2))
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
            val row = TextView(activity).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.accent)
                setLines(1)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextDirection(View.TEXT_DIRECTION_LOCALE)
                setPaddingRelative(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12))
                background = activity.ripple(false)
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
        if (secure) addRow("查看证书") { activity.showCertificateInfo(certificate) }
        addRow("查看 Cookies") { activity.showSiteCookies(url, host) }
        addRow(if (siteEnabled) "网站设定 (已启用)" else "网站设定") { activity.browserMenu.showSiteSettings() }
        if (activity.prefs.scriptsEnabled) addRow("查看脚本") {
            activity.startActivity(Intent(activity, ScriptsActivity::class.java).putExtra("site_url", url))
        }
        if (readerMode) addRow("关闭阅读模式") { activity.browserMenu.toggleReader() }

        overlay.addView(panel, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
        ))

        // Inset the overlay between the toolbar and bottom bar so neither bar is covered/dimmed.
        activity.root.addView(overlay, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ).apply {
            topMargin = activity.dp(48)
            bottomMargin = activity.dp(48)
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

    fun dismissSiteInfo(immediate: Boolean = false) {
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
}
