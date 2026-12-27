package com.vela.browser.tabs

internal enum class MediaKind(val label: String) { VIDEO("视频"), IMAGE("图片") }

internal data class MediaItem(
    val url: String, val kind: MediaKind, val width: Int = 0, val height: Int = 0,
    val seconds: Int = 0, val playing: Boolean = false, val bytes: Long = 0,
    val imageIndex: Int = -1
) {
    val format = mediaFormat(url)?.uppercase().orEmpty()
    val manifest = format == "M3U8" || format == "MPD"
    val secondary = !playing && when (kind) {
        MediaKind.IMAGE -> format == "ICO" || maxOf(width, height) in 1..128
        MediaKind.VIDEO -> format in setOf("TS", "M4S", "CMFV", "CMFA")
    }
    val area get() = width.toLong() * height
}

// Request callbacks run on worker threads. Publish immutable snapshots to the sheet.
internal class MediaSniffer {
    private val items = MediaKind.entries.associateWith { linkedMapOf<String, MediaItem>() }
    private val previous = mutableSetOf<String>()
    private val previouslyPlaying = mutableSetOf<String>()

    @Synchronized fun hasMedia() = items.values.any { it.isNotEmpty() }

    @Synchronized fun snapshot(kind: MediaKind) = items.getValue(kind).values.sortedWith(
        compareByDescending<MediaItem> { it.playing }.thenBy { it.secondary }
            .thenByDescending { it.manifest }.thenByDescending { it.area }
    )

    private fun put(item: MediaItem): Boolean {
        val group = items.getValue(item.kind)
        if (group[item.url] == item) return false
        if (group.size >= 200 && item.url !in group) {
            val victim = group.values.lastOrNull { it.secondary && !item.secondary }
                ?: group.values.lastOrNull { item.playing && !it.playing } ?: return false
            group.remove(victim.url)
        }
        group[item.url] = item
        return true
    }

    // A fresh GET always counts, even if the same URL was present before reset.
    @Synchronized private fun add(url: String, kind: MediaKind): Boolean {
        val link = url.substringBefore('#')
        if (!valid(link) || items.values.any { link in it }) return false
        return put(MediaItem(link, kind))
    }

    private fun valid(link: String) = link.length <= 8192 &&
        (link.startsWith("https://", true) || link.startsWith("http://", true))

    @Synchronized fun merge(rows: List<MediaItem>, baseline: Boolean): Boolean {
        if (baseline) {
            previous.addAll(rows.map { it.url })
            rows.filter { it.playing }.mapTo(previouslyPlaying) { it.url }
            return false
        }
        var changed = false
        val playing = rows.filter { it.playing }.mapTo(mutableSetOf()) { it.url }
        previouslyPlaying.retainAll(playing)
        val videos = items.getValue(MediaKind.VIDEO)
        videos.replaceAll { url, item ->
            if (item.playing && url !in playing) {
                changed = true
                item.copy(playing = false)
            } else item
        }
        for (item in rows) {
            if (!valid(item.url)) continue
            if (item.url in previous && item.url !in items.getValue(item.kind) &&
                (!item.playing || item.url in previouslyPlaying)) continue
            if (put(item)) {
                items.filterKeys { it != item.kind }.values.forEach { it.remove(item.url) }
                changed = true
            }
        }
        return changed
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
                    else -> mediaFormat(url)?.let(::formatKind) ?: return false
                }
            }
            else -> return false
        }
        return add(url, kind)
    }

    companion object {
        private val playlists = setOf("application/vnd.apple.mpegurl", "application/x-mpegurl", "application/dash+xml")
    }
}

private val formatParam = Regex("""(?:^|&)(?:format|fm|mime|type)=(?:(?:image|video)(?:/|%2f))?([a-z0-9]+)(?=&|$)""")

private fun mediaFormat(url: String): String? {
    val link = url.substringBefore('#').lowercase()
    val query = link.substringAfter('?', "")
    val path = link.substringBefore('?').substringAfter("://").substringAfter('/', "")
    return formatParam.findAll(query).map { it.groupValues[1] }.firstOrNull { formatKind(it) != null }
        ?: path.substringAfterLast('.', "").takeIf { formatKind(it) != null }
}

private fun formatKind(format: String) = when (format) {
        "jpg", "jpeg", "png", "apng", "gif", "webp", "avif", "bmp", "svg", "ico", "heic", "jxl" -> MediaKind.IMAGE
        "mp4", "m4v", "webm", "mov", "mkv", "avi", "flv", "3gp", "ogv", "mpeg", "mpg", "ts", "m4s", "cmfv", "cmfa", "m3u8", "mpd" -> MediaKind.VIDEO
        else -> null
    }
