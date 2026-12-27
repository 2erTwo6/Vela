package com.vela.browser.tabs

internal enum class MediaKind(val label: String) { VIDEO("视频"), IMAGE("图片") }

// WebView calls shouldInterceptRequest on worker threads. Keep separate
// limits for images and videos so one kind can't crowd out the other.
internal class MediaSniffer {
    private val items = MediaKind.entries.associateWith { linkedSetOf<String>() }

    @Synchronized fun hasMedia() = items.values.any { it.isNotEmpty() }

    @Synchronized fun snapshot(kind: MediaKind) = items.getValue(kind).toList()

    @Synchronized fun add(url: String, kind: MediaKind): Boolean {
        val link = url.substringBefore('#')
        if (link.length > 8192 || !link.startsWith("https://", true) && !link.startsWith("http://", true)) return false
        val group = items.getValue(kind)
        return group.size < 200 && items.values.none { link in it } && group.add(link)
    }

    fun inspect(url: String, headers: Map<String, String>): Boolean {
        if (url.length > 8192) return false
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value.orEmpty()
        val kind = when (header("Sec-Fetch-Dest").lowercase()) {
            "image" -> MediaKind.IMAGE
            "video" -> MediaKind.VIDEO
            "", "empty" -> {
                val accept = header("Accept").substringBefore(',').trim().lowercase()
                when {
                    accept.startsWith("image/") -> MediaKind.IMAGE
                    accept.startsWith("video/") || accept.substringBefore(';') in playlists -> MediaKind.VIDEO
                    else -> fromUrl(url) ?: return false
                }
            }
            else -> return false
        }
        return add(url, kind)
    }

    private fun fromUrl(url: String): MediaKind? {
        val link = url.substringBefore('#').lowercase()
        val path = link.substringBefore('?').substringAfter("://").substringAfter('/', "")
        val query = link.substringAfter('?', "")
        return formatParam.findAll(query).firstNotNullOfOrNull { formatKind(it.groupValues[1]) }
            ?: formatKind(path.substringAfterLast('.', ""))
    }

    private fun formatKind(format: String) = when (format) {
        "jpg", "jpeg", "png", "apng", "gif", "webp", "avif", "bmp", "svg", "ico", "heic", "jxl" -> MediaKind.IMAGE
        "mp4", "m4v", "webm", "mov", "mkv", "avi", "flv", "3gp", "ogv", "mpeg", "mpg", "m3u8", "mpd" -> MediaKind.VIDEO
        else -> null
    }

    companion object {
        private val playlists = setOf("application/vnd.apple.mpegurl", "application/x-mpegurl", "application/dash+xml")
        private val formatParam = Regex("""(?:^|&)(?:format|fm|mime|type)=(?:(?:image|video)(?:/|%2f))?([a-z0-9]+)(?=&|$)""")
    }
}
