package com.vela.browser.download

import android.content.Intent
import java.net.URI

internal data class ExternalDownload(val url: String, val mime: String?) {
    companion object {
        const val ACTION_DOWNLOAD = "com.vela.browser.action.DOWNLOAD"
        private val sharedLink = Regex("""(?<![a-z0-9+.-])https?://[^\s<>"“”【】。，、！？）]+""", RegexOption.IGNORE_CASE)
        private val concreteMime = Regex("""[a-z0-9.+_-]+/[a-z0-9.+_-]+""")

        fun parse(action: String?, data: String?, type: String?, text: CharSequence?): ExternalDownload? {
            val raw = when (action) {
                Intent.ACTION_VIEW, ACTION_DOWNLOAD -> data
                Intent.ACTION_SEND -> {
                    val link = sharedLink.find(text ?: return null)?.value?.trimEnd(',', '.') ?: return null
                    if (link.endsWith(')') && link.count { it == ')' } > link.count { it == '(' }) link.dropLast(1) else link
                }
                else -> null
            } ?: return null
            val uri = runCatching { URI(raw) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https" && scheme != "http") return null
            if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
            if (uri.port != -1 && uri.port !in 1..65535) return null
            // The share MIME type describes the text, not the remote file.
            val mime = if (action == Intent.ACTION_SEND) null else type?.substringBefore(';')?.trim()?.lowercase()
                ?.takeIf { it != "application/octet-stream" && concreteMime.matches(it) }
            return ExternalDownload(scheme + raw.substring(scheme.length), mime)
        }
    }
}
