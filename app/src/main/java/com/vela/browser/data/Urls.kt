package com.vela.browser.data

import android.net.Uri

data class SearchEngine(
    val id: String,
    val name: String,
    val template: String,
    val keyword: String = "",
    val suggestUrl: String = ""
) {
    fun search(query: String): String =
        template.replace("%s", Uri.encode(query))
}

object SearchEngines {
    val ALL: List<SearchEngine> = listOf(
        SearchEngine("bing", "必应", "https://www.bing.com/search?q=%s", "bing",
            "https://api.bing.com/qsonhs.aspx?type=cb&cb=s&q=%s"),
        SearchEngine("baidu", "百度", "https://www.baidu.com/s?wd=%s", "bd",
            "https://suggestion.baidu.com/su?wd=%s&cb=suggestion"),
        SearchEngine("google", "Google", "https://www.google.com/search?q=%s", "g",
            "https://suggestqueries.google.com/complete/search?client=firefox&q=%s"),
        SearchEngine("sogou", "搜狗", "https://www.sogou.com/web?query=%s", "s"),
        SearchEngine("so", "360 搜索", "https://www.so.com/s?q=%s", "so"),
        SearchEngine("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s", "d"),
        SearchEngine("yahoo", "Yahoo", "https://search.yahoo.com/search?p=%s", "y"),
        SearchEngine("startpage", "StartPage", "https://www.startpage.com/sp/search?query=%s", ""),
        SearchEngine("yandex", "Yandex", "https://yandex.com/search/?text=%s", ""),
        SearchEngine("metaso", "秘塔 AI", "https://metaso.cn/search/3333?q=%s", "mt"),
        SearchEngine("toutiao", "头条搜索", "https://so.toutiao.com/search?keyword=%s", "tt")
    )

    fun byId(id: String): SearchEngine = ALL.firstOrNull { it.id == id } ?: ALL[0]

    fun byKeyword(word: String): SearchEngine? =
        if (word.isEmpty()) null else ALL.firstOrNull { it.keyword.isNotEmpty() && it.keyword == word }
}

object UrlTools {
    private val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val hostRegex = Regex("^(localhost|(\\d{1,3}\\.){3}\\d{1,3}|\\[[0-9a-fA-F:]+]|[^\\s/?#]+\\.[^\\s/?#]+)(:\\d{1,5})?([/?#].*)?$")

    fun isHttp(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val u = Uri.parse(url)
        return (u.scheme.equals("http", true) || u.scheme.equals("https", true)) && !u.host.isNullOrBlank()
    }

    fun isWeb(url: String?): Boolean = isHttp(url)

    fun scheme(url: String?): String = url?.let { Uri.parse(it).scheme?.lowercase() } ?: ""

    fun host(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val h = Uri.parse(url).host ?: return ""
        return h.lowercase().removePrefix("www.")
    }

    fun rawHost(url: String?): String = url?.let { Uri.parse(it).host?.lowercase() } ?: ""

    fun looksLikeUrl(text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return false
        if (schemeRegex.containsMatchIn(s)) return true
        if (hostRegex.matches(s)) return true
        return false
    }

    /** Turn address-bar input into a URL. */
    fun resolveInput(input: String, engine: SearchEngine): String {
        val text = input.trim()
        if (text.isEmpty()) return ""
        if (text.startsWith("vela://", true)) return text
        if (schemeRegex.containsMatchIn(text)) {
            val scheme = text.substringBefore(':').lowercase()
            return if (scheme in setOf("http", "https", "file", "about", "data", "javascript", "blob", "content")) text
            else if (looksLikeUrl(text)) text else engine.search(text)
        }
        // "g keyword" style shortcut
        val space = text.indexOf(' ')
        if (space > 0) {
            val ek = SearchEngines.byKeyword(text.substring(0, space))
            if (ek != null) return ek.search(text.substring(space + 1).trim())
        }
        if (hostRegex.matches(text) && text.contains('.')) {
            return "https://$text"
        }
        if (text == "localhost" || text.startsWith("localhost:") || text.startsWith("127.0.0.1") || text.startsWith("192.168.") || text.startsWith("10.")) {
            return "http://$text"
        }
        return engine.search(text)
    }

    fun badge(title: String, url: String): String {
        val t = title.trim()
        if (t.isNotEmpty() && !t.startsWith("http")) return t.substring(0, 1).uppercase()
        val h = rawHost(url)
        if (h.isNotEmpty()) return h.removePrefix("www.").substring(0, 1).uppercase()
        return "·"
    }

    fun displayName(title: String, url: String): String {
        if (title.isNotBlank()) return title
        val h = rawHost(url)
        return h.ifBlank { url }
    }

    fun prettyUrl(url: String): String {
        if (url.isBlank()) return ""
        val u = Uri.parse(url)
        val host = u.host ?: return url
        val path = u.path ?: ""
        val query = if (u.query.isNullOrEmpty()) "" else "?" + u.query
        return host + path + query
    }

    fun domainMatches(host: String, domain: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        val d = domain.lowercase().trimStart('.').trimEnd('.')
        return h == d || h.endsWith(".$d")
    }

    /** Wildcard match used by userscript @match patterns. */
    fun wildcardMatch(pattern: String, text: String): Boolean {
        if (pattern == "*") return true
        val sb = StringBuilder("^")
        for (c in pattern) {
            when (c) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                else -> sb.append(Regex.escape(c.toString()))
            }
        }
        sb.append("$")
        return Regex(sb.toString()).matches(text)
    }

    /**
     * Userscript @match: scheme://host/path. `*` scheme means http/https, host `*.x` includes x itself.
     */
    fun matchPattern(pattern: String, url: String): Boolean {
        val p = pattern.trim()
        if (p.isEmpty()) return false
        if (p == "*") return true
        val idx = p.indexOf("://")
        if (idx <= 0) return wildcardMatch(p, url)
        val scheme = p.substring(0, idx).lowercase()
        val rest = p.substring(idx + 3)
        val slash = rest.indexOf('/')
        val hostPat = if (slash < 0) rest else rest.substring(0, slash)
        val pathPat = if (slash < 0) "/*" else rest.substring(slash)
        val u = Uri.parse(url)
        val us = u.scheme?.lowercase() ?: return false
        if (scheme == "*") {
            if (us != "http" && us != "https") return false
        } else if (scheme.contains('*')) {
            if (!wildcardMatch(scheme, us)) return false
        } else if (scheme != us) return false
        val uh = u.host?.lowercase() ?: return false
        val hp = hostPat.lowercase()
        val hostOk = if (hp.startsWith("*.")) {
            val base = hp.substring(2)
            uh == base || uh.endsWith(".$base")
        } else if (hp.contains('*')) wildcardMatch(hp, uh) else uh == hp
        if (!hostOk) return false
        val fullPath = (u.path ?: "/") + (if (u.query == null) "" else "?" + u.query)
        return wildcardMatch(pathPat, fullPath.ifEmpty { "/" })
    }

    fun fileSafe(name: String): String {
        var n = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        if (n.isEmpty()) n = "download"
        if (n.length > 120) n = n.substring(0, 120)
        return n
    }
}

fun Long.bytesText(): String {
    if (this <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = this.toDouble(); var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return if (i == 0) "${this} B" else String.format(java.util.Locale.US, "%.1f %s", v, units[i])
}
