package com.vela.browser.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Lightweight Adblock-Plus style network filter used for subresource requests. */
class AdBlocker(context: Context, private val prefs: Prefs) {
    private val app = context.applicationContext
    private val blockRules = mutableListOf<String>()
    private val allowRules = mutableListOf<String>()
    private val regexBlocks = mutableListOf<Regex>()
    private val regexAllows = mutableListOf<Regex>()

    init { reload() }

    @Synchronized
    fun reload() {
        blockRules.clear(); allowRules.clear(); regexBlocks.clear(); regexAllows.clear()
        if (prefs.builtinFilters) {
            try {
                app.assets.open("simple.txt").bufferedReader().useLines { lines -> lines.forEach { addRule(it) } }
            } catch (_: Exception) { }
        }
        prefs.customFilters.lines().forEach { addRule(it) }
        for (sub in subscriptions()) {
            val content = sub.optString("content")
            if (content.isNotBlank()) content.lines().forEach { addRule(it) }
        }
    }

    private fun addRule(raw: String) {
        val line = raw.trim().trimStart('\uFEFF')
        if (line.isEmpty() || line.startsWith("!") || line.startsWith("[") || line.startsWith("#")) return
        var rule = line
        val isException = rule.startsWith("@@")
        if (isException) rule = rule.substring(2)
        val dollar = rule.indexOf('$')
        if (dollar > 0) rule = rule.substring(0, dollar)
        if (rule.isEmpty()) return
        if (rule.length > 3 && rule.startsWith("/") && rule.endsWith("/")) {
            try {
                val rx = Regex(rule.substring(1, rule.length - 1), RegexOption.IGNORE_CASE)
                if (isException) regexAllows.add(rx) else regexBlocks.add(rx)
            } catch (_: Exception) { }
            return
        }
        if (isException) allowRules.add(rule) else blockRules.add(rule)
    }

    private fun ruleMatches(rule: String, url: String, host: String): Boolean {
        val lowerUrl = url.lowercase()
        var r = rule.lowercase()
        if (r.startsWith("||")) {
            r = r.substring(2)
            val cut = r.indexOfAny(charArrayOf('^', '/', '*', '|'))
            val domain = if (cut < 0) r else r.substring(0, cut)
            if (domain.isEmpty()) return false
            if (!UrlTools.domainMatches(host, domain)) return false
            val tail = if (cut < 0) "" else r.substring(cut)
            if (tail.isEmpty() || tail == "^") return true
            val needle = tail.replace("^", "").replace("*", "")
            return needle.isEmpty() || lowerUrl.contains(needle)
        }
        if (r.startsWith("|")) {
            r = r.substring(1)
            val needle = r.replace("^", "").replace("*", "")
            return lowerUrl.startsWith(needle) || lowerUrl.contains("://" + needle)
        }
        val needle = r.replace("^", "").replace("*", "")
        if (needle.isEmpty()) return false
        return lowerUrl.contains(needle)
    }

    private fun isBlockedInternal(url: String, host: String): Boolean {
        for (rx in regexAllows) if (rx.containsMatchIn(url)) return false
        for (r in allowRules) if (ruleMatches(r, url, host)) return false
        for (rx in regexBlocks) if (rx.containsMatchIn(url)) return true
        for (r in blockRules) if (ruleMatches(r, url, host)) return true
        return false
    }

    @Synchronized
    fun shouldBlock(requestUrl: String, pageUrl: String): Boolean {
        if (!requestUrl.startsWith("http://") && !requestUrl.startsWith("https://")) return false
        val pageHost = UrlTools.host(pageUrl)
                
        if (!prefs.siteConfigs.effectiveAdblock(pageHost)) return false
        val host = Uri.parse(requestUrl).host?.lowercase() ?: return false
        // Never block the page itself (main document).
        val pageNoQuery = pageUrl.substringBefore('#')
        if (requestUrl == pageNoQuery || requestUrl == pageNoQuery.substringBefore('?')) return false
        val blocked = isBlockedInternal(requestUrl, host)
        if (blocked) {
            prefs.adblockBlocked = prefs.adblockBlocked + 1
            prefs.adblockSaved = prefs.adblockSaved + 40 * 1024
        }
        return blocked
    }

    /** Conservative element hiding rules; injected as a <style> at page commit. */
    fun cosmeticCss(): String {
        if (!prefs.adblockEnabled) return ""
        return """
            .adsbygoogle, ins.adsbygoogle, .ad-banner, .ad-container, .ad-wrapper, .advert,
            .advertisement, [id^="google_ads_iframe"], iframe[src*="doubleclick.net"],
            iframe[src*="googlesyndication.com"], iframe[src*="adservice.google."],
            a[href*="doubleclick.net"] { display: none !important; }
        """.trimIndent()
    }

    // ---- filter subscriptions ----
    fun subscriptions(): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        try {
            val a = JSONArray(prefs.subscriptions)
            for (i in 0 until a.length()) out.add(a.getJSONObject(i))
        } catch (_: Exception) { }
        return out
    }

    fun addSubscription(title: String, url: String, content: String = "") {
        val a = try { JSONArray(prefs.subscriptions) } catch (_: Exception) { JSONArray() }
        val o = JSONObject()
        o.put("title", title); o.put("url", url); o.put("content", content)
        o.put("updated", System.currentTimeMillis())
        a.put(o)
        prefs.subscriptions = a.toString()
        reload()
    }

    fun removeSubscription(url: String) {
        val a = try { JSONArray(prefs.subscriptions) } catch (_: Exception) { JSONArray() }
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.optString("url") != url) out.put(o)
        }
        prefs.subscriptions = out.toString()
        reload()
    }

    fun updateSubscriptionContent(url: String, content: String) {
        val a = try { JSONArray(prefs.subscriptions) } catch (_: Exception) { JSONArray() }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.optString("url") == url) {
                o.put("content", content)
                o.put("updated", System.currentTimeMillis())
            }
        }
        prefs.subscriptions = a.toString()
        reload()
    }

    fun refresh() = reload()
}
