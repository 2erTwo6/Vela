package com.vela.browser.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.widget.ImageView
import com.vela.browser.tabs.BrowserPage
import com.vela.browser.tabs.MediaItem
import org.json.JSONArray

/** Only read already decoded page images. Never replay a captured request or expose its URL to script. */
internal class MediaThumbnails(private val page: BrowserPage) {
    private val cache = LruCache<String, Bitmap>(36)
    private val failed = mutableSetOf<String>()
    private val pending = mutableMapOf<String, (Bitmap) -> Unit>()
    private var closed = false

    fun bind(view: ImageView, item: MediaItem, onLoaded: () -> Unit) {
        val url = item.url
        view.tag = url
        val bitmap = cache.get(url)
        view.setImageBitmap(bitmap)
        if (bitmap != null) return onLoaded()
        if (item.imageIndex < 0 || url in failed || closed) return
        val display: (Bitmap) -> Unit = {
            if (view.tag == url) {
                view.setImageBitmap(it)
                onLoaded()
            }
        }
        if (pending.put(url, display) != null) return
        page.evaluate("""
            (function(){
              try {
                const img = document.images[${item.imageIndex}];
                if (!img || !img.naturalWidth || !img.naturalHeight) return null;
                const canvas = document.createElement('canvas');
                const scale = Math.min(1, 256 / Math.max(img.naturalWidth, img.naturalHeight));
                canvas.width = Math.max(1, img.naturalWidth * scale);
                canvas.height = Math.max(1, img.naturalHeight * scale);
                canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height);
                return [img.currentSrc || img.src, canvas.toDataURL('image/webp', 0.8)];
              } catch (_) { return null; }
            })()
        """) { raw ->
            val target = pending.remove(url) ?: return@evaluate
            if (closed) return@evaluate
            val preview = runCatching {
                require(raw != null && raw.length <= 400000)
                val result = JSONArray(raw)
                require(result.getString(0).substringBefore('#') == url)
                val bytes = Base64.decode(result.getString(1).substringAfter(','), Base64.DEFAULT)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                require(bounds.outWidth in 1..256 && bounds.outHeight in 1..256)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
            if (preview == null) failed.add(url) else {
                cache.put(url, preview)
                target(preview)
            }
        }
    }

    fun close() {
        closed = true
        pending.clear()
        cache.evictAll()
    }
}
