package com.vela.browser.data

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

object Net {
    data class Response(val code: Int, val body: String, val contentType: String)

    private const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

    fun request(url: String, method: String = "GET", headers: Map<String, String> = emptyMap(), body: ByteArray? = null, timeoutMs: Int = 15000): Response? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", DEFAULT_UA)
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

    /** Download raw bytes (images, icons, QR codes) without text decoding. */
    fun fetchBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 15000,
        maxBytes: Int = 32 * 1024 * 1024
    ): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept-Encoding", "gzip")
            if (!headers.containsKey("User-Agent")) conn.setRequestProperty("User-Agent", DEFAULT_UA)
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            val code = conn.responseCode
            if (code !in 200..299) return null
            val encoding = conn.contentEncoding
            conn.inputStream.use { input ->
                val stream = if ("gzip".equals(encoding, true)) GZIPInputStream(input) else input
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw java.io.IOException("response too large")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
