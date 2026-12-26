package com.vela.browser.qr

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vela.browser.*
import com.vela.browser.data.Net
import com.vela.browser.data.UrlTools

/**
 * QR flows launched from the browser shell: scanning with the camera / image picker,
 * handling scanned text, rendering a QR dialog for the current link and decoding QR codes
 * embedded in images.
 */
class QrController(private val activity: MainActivity) {

    fun launchQrScanner() {
        if (activity.suggestions.editing) activity.suggestions.endEditing()
        try {
            activity.startActivityForResult(Intent(activity, QrScanActivity::class.java), MainActivity.REQ_SCAN)
        } catch (_: Exception) {
            activity.toast("无法启动扫码")
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != MainActivity.REQ_SCAN) return false
        if (resultCode == Activity.RESULT_OK) {
            val text = data?.getStringExtra(QrScanActivity.EXTRA_RESULT)?.trim()
            if (!text.isNullOrEmpty()) handleScanResult(text)
        }
        return true
    }

    /** Entry point for text returned by the scanner / image recognition. */
    fun handleScanResult(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        if (UrlTools.isHttp(text)) {
            val tab = activity.current
            if (tab == null || tab.isHome) activity.navigation.openInput(text) else activity.tabManager.newTab(text)
            return
        }
        // Only plain http(s) URLs and bare hosts are opened directly. Other schemes (for example
        // javascript:, file: or intent:) from an untrusted QR code are searched as text instead.
        val canOpen = UrlTools.scheme(text).isEmpty() && UrlTools.looksLikeUrl(text)
        val shown = if (text.length > 400) text.take(400) + "…" else text
        activity.appAlert(
            title = "扫描结果",
            message = shown,
            positive = if (canOpen) "打开" else "搜索",
            negative = "复制",
            neutral = "关闭",
            onPositive = {
                if (canOpen) activity.navigation.openInput(text)
                else activity.navigation.openInput(activity.navigation.currentSearchEngine().search(text))
            },
            onNegative = {
                copyText("扫描结果", text)
                activity.toast("已复制扫描结果")
            }
        )
    }

    private fun copyText(label: String, text: String) {
        try {
            activity.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Exception) {
        }
    }

    fun showQrDialog(qrText: String, title: String? = null) {
        val content = qrText.trim()
        if (content.isEmpty()) return
        if (content.length > 1024) {
            showQrTooLong(content)
            return
        }
        val dp = { n: Int -> activity.dp(n) }
        val dialogWidth = minOf(
            dp(AppDims.DIALOG_MAX_WIDTH_DP),
            activity.resources.displayMetrics.widthPixels - dp(AppDims.DIALOG_EDGE_DP)
        ).coerceAtLeast(dp(200))
        val qrSize = (dialogWidth - dp(56)).coerceAtMost(dp(240)).coerceAtLeast(dp(140))
        val bitmap = QrCode.encode(content, qrSize)
        if (bitmap == null) {
            showQrTooLong(content)
            return
        }
        val (dialog, dialogRoot, pal) = activity.buildAppDialog()
        val pad = dp(16)
        dialogRoot.addView(
            TextView(activity).apply {
                text = title ?: "扫描二维码"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(pal.text)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(pad, dp(4), pad, dp(2))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        dialogRoot.addView(
            ImageView(activity).apply {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "二维码"
                background = activity.roundBg(Color.WHITE, dp(16))
                setPadding(dp(10), dp(10), dp(10), dp(10))
            },
            LinearLayout.LayoutParams(qrSize + dp(20), qrSize + dp(20)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(10)
            }
        )
        val caption = UrlTools.prettyUrl(content).ifBlank { content }
        dialogRoot.addView(
            TextView(activity).apply {
                text = if (caption.length > 120) caption.take(117) + "…" else caption
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(pal.muted)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(pad, dp(8), pad, dp(4))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), dp(4))
        }
        buttons.addView(
            activity.textButton("复制链接", pal.accent) {
                copyText("链接", content)
                activity.toast("已复制链接")
                dialog.dismiss()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        buttons.addView(
            activity.textButton("关闭", pal.accent) { dialog.dismiss() },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        dialogRoot.addView(
            buttons,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun showQrTooLong(text: String) {
        AppToast.show(activity, "链接太长，无法生成二维码", 3500L, "复制链接") {
            copyText("链接", text)
            activity.toast("已复制文本")
        }
    }

    /** Decode a QR code found in a long-pressed image without leaving the browser. */
    fun scanImageForQr(url: String) {
        val raw = url.trim()
        if (raw.isEmpty()) return
        if (raw.startsWith("data:", true)) {
            val bytes = try {
                val comma = raw.indexOf(',')
                if (comma <= 0) null else {
                    val meta = raw.substring(0, comma)
                    val payload = raw.substring(comma + 1)
                    if (meta.contains(";base64", true)) Base64.decode(payload, Base64.DEFAULT)
                    else Uri.decode(payload).toByteArray(Charsets.UTF_8)
                }
            } catch (_: Exception) {
                null
            }
            val text = bytes?.let { QrCode.decodeBytes(it) }
            if (text != null) handleScanResult(text) else activity.toast("未在图片中识别到二维码")
            return
        }
        if (!UrlTools.isHttp(raw)) {
            activity.toast("仅支持识别网络图片中的二维码")
            return
        }
        val tab = activity.current
        val headers = mutableMapOf(
            "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
        )
        try {
            tab?.let { headers["User-Agent"] = it.effectiveUa(it.url) }
            CookieManager.getInstance().getCookie(raw)?.let {
                if (it.isNotBlank()) headers["Cookie"] = it
            }
            if (tab != null && !tab.isHome && UrlTools.isHttp(tab.url)) headers["Referer"] = tab.url
        } catch (_: Exception) {
        }
        AppToast.show(activity, "正在识别图片中的二维码…", 5000L)
        Thread({
            val bytes = Net.fetchBytes(raw, headers, 20000)
            val text = bytes?.let { QrCode.decodeBytes(it) }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (text != null) handleScanResult(text)
                else activity.toast("未在图片中识别到二维码")
            }
        }, "vela-qr-image").start()
    }
}
