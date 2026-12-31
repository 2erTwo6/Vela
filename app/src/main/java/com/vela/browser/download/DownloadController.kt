package com.vela.browser.download

import android.app.Activity
import android.content.pm.PackageManager
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import com.vela.browser.AppDialogBox
import com.vela.browser.AppToast
import com.vela.browser.MainActivity
import com.vela.browser.PageScripts
import com.vela.browser.appAlert
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.UrlTools
import com.vela.browser.data.bytesText
import com.vela.browser.tabs.BrowserTab
import com.vela.browser.toast

internal fun Activity.confirmDownload(
    url: String,
    name: String,
    length: Long = -1,
    onCancel: (() -> Unit)? = null,
    onDownload: (Int) -> Unit
): AppDialogBox {
    val host = UrlTools.rawHost(url)
    val size = if (length > 0) length.bytesText() else "未知大小"
    val threads = ThreadSelector(this)
    return appAlert(
        "下载文件？", "$name\n$host\n$size", positive = "下载", negative = "取消",
        extraView = threads, onPositive = { onDownload(threads.count) },
        onNegative = onCancel, onDismiss = onCancel
    )
}

internal fun downloadMime(name: String, mime: String?): String {
    if (!mime.isNullOrBlank()) return mime
    val ext = name.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}

/**
 * Handles page-initiated downloads (normal HTTP/HTTPS, data: and blob: URLs), storage
 * permission hand-off and "save page as HTML".
 */
class DownloadController(private val activity: MainActivity) {

    private var pendingDownloadAction: (() -> Unit)? = null

    private fun showDownload(status: String, fileName: String) {
        AppToast.showDownload(activity, status, fileName) { activity.openLibrary("downloads") }
    }

    fun onDownloadRequest(
        tab: BrowserTab,
        url: String,
        userAgent: String,
        disposition: String?,
        mime: String?,
        length: Long
    ) {
        if (url.startsWith("blob:", true)) {
            val name = DownloadStore.guessName("download", disposition, mime)
            tab.evaluate(PageScripts.blobFetchJs(url, name))
            return
        }
        if (url.startsWith("data:", true)) {
            val rec = activity.downloads.saveDataUrl(url, mime ?: "", DownloadStore.guessName("data", disposition, mime))
            if (rec != null) showDownload("已保存", rec.fileName) else activity.toast("保存失败")
            return
        }
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            activity.toast("仅支持下载 HTTP/HTTPS 链接"); return
        }
        if (!activity.downloads.hasStoragePermission(activity)) {
            pendingDownloadAction = { confirmAndDownload(tab, url, userAgent, disposition, mime, length) }
            activity.requestPermissions(
                arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
                MainActivity.REQ_STORAGE
            )
            return
        }
        confirmAndDownload(tab, url, userAgent, disposition, mime, length)
    }

    private fun confirmAndDownload(
        tab: BrowserTab,
        url: String,
        userAgent: String,
        disposition: String?,
        mime: String?,
        length: Long
    ) {
        val name = DownloadStore.guessName(url, disposition, mime)
        activity.confirmDownload(url, name, length) { threads ->
            val cookie = try { CookieManager.getInstance().getCookie(url) } catch (_: Exception) { null }
            val rec = activity.downloads.enqueue(
                url, name, downloadMime(name, mime),
                userAgent.ifBlank { tab.effectiveUa(tab.url) },
                tab.url, cookie ?: "", tab.title, threads
            )
            if (rec != null) showDownload("开始下载", rec.fileName)
        }
    }

    fun onBlobDownload(tab: BrowserTab, mime: String, base64: String, name: String) {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            var m = mime
            var fileName = UrlTools.fileSafe(name)
            if (m.isBlank()) {
                val ext = fileName.substringAfterLast('.', "").lowercase()
                m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            }
            if (!fileName.contains('.')) {
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(m)
                if (!ext.isNullOrBlank()) fileName = "$fileName.$ext"
            }
            val rec = activity.downloads.saveBytes(fileName, m, bytes, "blob:", tab.title)
            if (rec != null) showDownload("已保存", rec.fileName)
        } catch (e: Exception) {
            activity.toast("保存失败：${e.localizedMessage ?: ""}")
        }
    }

    fun savePage() {
        val tab = activity.current ?: return
        if (tab.isHome) { activity.toast("请先打开网页"); return }
        tab.evaluate(PageScripts.SOURCE_JS) { raw ->
            val source = BrowserTab.decodeJsString(raw)
            activity.runOnUiThread {
                if (source.isBlank()) { activity.toast("无法获取网页内容"); return@runOnUiThread }
                val name = UrlTools.fileSafe(tab.title.ifBlank { "网页" }) + ".html"
                val bytes = source.toByteArray(Charsets.UTF_8)
                val rec = activity.downloads.saveBytes(name, "text/html", bytes, tab.url, tab.title)
                if (rec != null) showDownload("网页已保存", rec.fileName) else activity.toast("保存失败")
            }
        }
    }

    /** Returns true when the request code belongs to the storage permission flow. */
    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != MainActivity.REQ_STORAGE) return false
        val action = pendingDownloadAction
        pendingDownloadAction = null
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED && action != null) action()
        else activity.toast("需要存储权限才能保存文件")
        return true
    }
}
