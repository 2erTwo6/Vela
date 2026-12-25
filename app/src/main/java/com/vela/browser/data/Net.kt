package com.vela.browser.data

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

object Net {
    data class Response(val code: Int, val body: String, val contentType: String)

    fun request(url: String, method: String = "GET", headers: Map<String, String> = emptyMap(), body: ByteArray? = null, timeoutMs: Int = 15000): Response? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36")
            conn.setRequestProperty("Accept-Encoding", "gzip")
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val encoding = conn.contentEncoding
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val raw = stream.use { input ->
                val i = if ("gzip".equals(encoding, true)) GZIPInputStream(input) else input
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) { val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                out.toByteArray()
            }
            val ct = conn.contentType ?: ""
            val charset = Regex("charset=([\\w.-]+)", RegexOption.IGNORE_CASE).find(ct)?.groupValues?.get(1) ?: "UTF-8"
            val text = try { String(raw, charset(charset)) } catch (_: Exception) { String(raw, Charsets.UTF_8) }
            Response(code, text, ct)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun fetchText(url: String, timeoutMs: Int = 15000): String? {
        val r = request(url, timeoutMs = timeoutMs) ?: return null
        return if (r.code in 200..299) r.body else null
    }
}
