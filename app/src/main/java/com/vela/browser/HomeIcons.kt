package com.vela.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI

/** Look up larger artwork only while a favorite is being visited or added. */
internal object HomeIcons {
    const val LINKS = """
        (function(){
          var result = {icons: []};
          for (var link of document.head.querySelectorAll('link[rel][href]')) {
            var rel = link.rel.toLowerCase().split(/\s+/);
            if (link.href.length > 2048) continue;
            if (rel.includes('manifest')) result.manifest = link.href;
            var touch = rel.includes('apple-touch-icon') || rel.includes('apple-touch-icon-precomposed');
            if (touch || rel.includes('icon')) {
              result.icons.push({src:link.href, sizes:link.getAttribute('sizes') || (touch ? '180x180' : '')});
            }
            if (result.icons.length >= 24) break;
          }
          return result;
        })()
    """

    private data class Candidate(val uri: URI, val size: Int)
    private val dimensions = Regex("""(\d{1,4})x(\d{1,4})""", RegexOption.IGNORE_CASE)

    fun fetch(page: String, links: String?): Bitmap? {
        val base = URI(page)
        // Only fetch from the visited origin. Never send favorite URLs to an icon service.
        fun resolve(parent: URI, path: String): URI? {
            if (path.isBlank() || path.length > 2048) return null
            val uri = runCatching { parent.resolve(path) }.getOrNull() ?: return null
            return uri.takeIf {
                it.host != null && it.userInfo == null && it.scheme in listOf("https", "http") &&
                    SiteIcons.origin(it.toString()) == SiteIcons.origin(page)
            }
        }

        val choices = mutableListOf<Candidate>()
        fun collect(parent: URI, data: JSONObject) {
            val icons = data.optJSONArray("icons") ?: return
            for (i in 0 until minOf(icons.length(), 24)) {
                val icon = icons.optJSONObject(i) ?: continue
                val uri = resolve(parent, icon.optString("src")) ?: continue
                val size = dimensions.findAll(icon.optString("sizes")).maxOfOrNull {
                    minOf(it.groupValues[1].toInt(), it.groupValues[2].toInt())
                } ?: 0
                if (size == 0 || size > 96) choices.add(Candidate(uri, size))
            }
        }

        val data = runCatching { JSONObject(links ?: "{}") }.getOrElse { JSONObject() }
        collect(base, data)
        resolve(base, data.optString("manifest"))?.let { manifest ->
            val bytes = read(manifest, 256 * 1024) ?: return@let
            val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return@let
            collect(manifest, json)
        }
        resolve(base, "/apple-touch-icon.png")?.let { choices.add(Candidate(it, 0)) }

        var best: Bitmap? = null
        for (choice in choices.sortedByDescending { it.size.coerceAtMost(256) }.distinctBy { it.uri }.take(4)) {
            val bytes = read(choice.uri, 1024 * 1024) ?: continue
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val size = bounds.outWidth
            if (size != bounds.outHeight || size !in 97..2048 || size <= (best?.width ?: 0)) continue
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (size / inSampleSize >= 512) inSampleSize *= 2
            }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: continue
            best = if (bitmap.width > 256) Bitmap.createScaledBitmap(bitmap, 256, 256, true) else bitmap
            if (best.width >= 192) break
        }
        return best
    }

    private fun read(uri: URI, limit: Int): ByteArray? = runCatching {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            if (connection.responseCode != 200 || connection.contentLengthLong > limit) return null
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > limit) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
