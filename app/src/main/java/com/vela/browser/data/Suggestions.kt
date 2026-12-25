package com.vela.browser.data

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

/** Fetches search suggestions for the address bar / home search box. */
object Suggestions {
    private val main = Handler(Looper.getMainLooper())

    fun fetch(engine: SearchEngine, query: String, seq: Int, callback: (Int, List<String>) -> Unit) {
        if (engine.suggestUrl.isBlank() || query.isBlank()) { main.post { callback(seq, emptyList()) }; return }
        val url = engine.suggestUrl.replace("%s", android.net.Uri.encode(query))
        Thread {
            val text = Net.fetchText(url, 6000)
            val list = if (text.isNullOrBlank()) emptyList() else parse(engine.id, text, query)
            main.post { callback(seq, list) }
        }.start()
    }

    private fun parse(id: String, raw: String, query: String): List<String> {
        val out = mutableListOf<String>()
        try {
            when (id) {
                "bing" -> {
                    val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
                    if (start >= 0 && end > start) {
                        val o = JSONObject(raw.substring(start, end + 1))
                        val arr = o.optJSONObject("AS")?.optJSONArray("Results")
                        if (arr != null && arr.length() > 0) {
                            val s = arr.getJSONObject(0).optJSONArray("Suggests")
                            if (s != null) for (i in 0 until s.length()) {
                                val t = s.getJSONObject(i).optString("Txt"); if (t.isNotBlank()) out.add(t)
                            }
                        }
                    }
                }
                "baidu" -> {
                    val s = raw.indexOf('['); val e = raw.lastIndexOf(']')
                    if (s >= 0 && e > s) {
                        val arr = JSONArray(raw.substring(s, e + 1))
                        val sugs = arr.optJSONArray(1)
                        if (sugs != null) for (i in 0 until sugs.length()) out.add(sugs.optString(i))
                    }
                }
                "google" -> {
                    val s = raw.indexOf('['); val e = raw.lastIndexOf(']')
                    if (s >= 0 && e > s) {
                        val outer = JSONArray(raw.substring(s, e + 1))
                        val sugs = outer.optJSONArray(1)
                        if (sugs != null) for (i in 0 until sugs.length()) out.add(sugs.optString(i))
                    }
                }
                "ddg" -> {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val p = o.optString("phrase"); if (p.isNotBlank()) out.add(p)
                    }
                }
            }
        } catch (_: Exception) { }
                
        // therefore lists at most five engine results below any local history/bookmark rows.
        return out.filter { it.isNotBlank() && it != query }.distinct().take(5)
    }
}
