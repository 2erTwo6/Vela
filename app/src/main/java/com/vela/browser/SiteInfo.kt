package com.vela.browser

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.net.http.SslCertificate
import android.os.Build
import android.text.Html
import android.webkit.CookieManager
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.DateFormat
import java.util.Locale

internal fun formatCertificateInfo(context: Context, cert: SslCertificate?): CharSequence {
    if (cert == null) return "该网站无证书。"

    val dateFormat = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.LONG)
    val issuedTo = cert.issuedTo
    val issuedBy = cert.issuedBy
        
    fun dash(value: String?): String = if (value.isNullOrEmpty()) " - " else value
    fun date(value: java.util.Date?): String = value?.let { dateFormat.format(it) } ?: " - "

    val basic = String.format(
        Locale.getDefault(),
        "<b>颁发对象</b><br /> <b>公用名 (CN)</b><br /> %1\$s <br />" +
            "<b>组织 (O)</b><br /> %2\$s <br />" +
            "<b>组织单位 (OU)</b><br /> %3\$s <br /><br />" +
            "<b>颁发者</b><br /> <b>公用名 (CN)</b><br /> %4\$s <br />" +
            "<b>组织 (O)</b><br /> %5\$s <br /><br />" +
            "<b>有效期</b><br /> <b>颁发日期</b><br /> %6\$s <br />" +
            "<b>截止日期</b><br /> %7\$s <br />",
        dash(issuedTo?.cName),
        dash(issuedTo?.oName),
        dash(issuedTo?.uName),
        dash(issuedBy?.cName),
        dash(issuedBy?.oName),
        date(cert.validNotBeforeDate),
        date(cert.validNotAfterDate)
    )

    val x509 = x509CertificateOf(cert)
    val html = if (x509 == null) basic else {
        val certFp = sha256Upper(x509.encoded)
        val keyFp = try { sha256Upper(x509.publicKey?.encoded) } catch (_: Throwable) { "" }
        val fingerprints = String.format(
            Locale.getDefault(),
            "<b>SHA-256 指纹</b><br /> <b>证书</b><br /> %1\$s <br />" +
                "<b>公钥</b><br /> %2\$s <br />",
            dash(certFp),
            dash(keyFp)
        )
        basic + "\n" + fingerprints
    }
    return Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
}

internal fun Activity.showCertificateInfo(cert: SslCertificate?) {
    appAlert(
        title = "证书信息",
        message = formatCertificateInfo(this, cert),
        positive = "确定"
    )
}

internal fun Activity.showSiteCookies(url: String, host: String) {
    val label = host.ifBlank { url }
    val title = "$label 的 Cookies"
    val cookies = try {
        CookieManager.getInstance().getCookie(url)
    } catch (_: Throwable) {
        null
    }
    if (cookies.isNullOrBlank()) {
        appAlert(title = title, message = "无 Cookies。", positive = "确定")
        return
    }
    appAlert(
        title = title,
        message = cookies,
        positive = "复制",
        negative = "取消",
        neutral = "删除",
        onPositive = {
            try {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Cookies", cookies))
                toast("已复制文本")
            } catch (_: Exception) {
                toast("复制失败")
            }
        },
        onNeutral = {
            if (clearSiteCookies(url)) toast("已置空 $label 的 Cookies")
            else toast("清除 Cookies 失败")
        }
    )
}

private fun x509CertificateOf(cert: SslCertificate): X509Certificate? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        try {
            cert.x509Certificate?.let { return it }
        } catch (_: Throwable) {
            // Fall through to the saveState parser used by older Android versions.
        }
    }
    return try {
        val encoded = SslCertificate.saveState(cert)?.getByteArray("x509-certificate") ?: return null
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(encoded)) as? X509Certificate
    } catch (_: Throwable) {
        null
    }
}

private fun sha256Upper(bytes: ByteArray?): String {
    if (bytes == null || bytes.isEmpty()) return ""
    return try {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = StringBuilder(digest.size * 2)
        for (b in digest) out.append(String.format(Locale.ROOT, "%02X", b))
        out.toString()
    } catch (_: Throwable) {
        ""
    }
}

private fun clearSiteCookies(url: String): Boolean {
    val cm = CookieManager.getInstance()
    val current = try { cm.getCookie(url) } catch (_: Throwable) { null }
    if (current.isNullOrBlank()) return false
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: return false

    val domains = ArrayList<String>()
    var domain = host
    while (true) {
        domains.add(domain)
        val dot = domain.indexOf('.')
        if (dot < 0 || dot == domain.lastIndex) break
        domain = domain.substring(dot + 1)
    }
    domains.addAll(domains.toList().map { ".$it" })
    domains.add("")

    val paths = ArrayList<String>()
    paths.add("")
    val pathBuilder = StringBuilder()
    for (segment in (uri.pathSegments ?: emptyList())) {
        pathBuilder.append('/').append(segment)
        paths.add(pathBuilder.toString())
    }

    try {
        for (part in current.split(';')) {
            val name = part.substringBefore('=').trim()
            if (name.isEmpty()) continue
            for (d in domains) {
                for (p in paths) {
                    @Suppress("DEPRECATION")
                    cm.setCookie(url, "$name=;Domain=$d;Path=$p;Max-Age=0", null)
                }
            }
            @Suppress("DEPRECATION")
            cm.setCookie(url, "$name=;Path=/;Max-Age=0", null)
        }
        cm.flush()
        return true
    } catch (_: Throwable) {
        return false
    }
}
