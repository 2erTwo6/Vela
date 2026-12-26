package com.vela.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Reuse WebView icons without contacting sites when displaying browsing data. */
internal object SiteIcons {
    private val io = Executors.newSingleThreadExecutor()
    private val downloads = Executors.newFixedThreadPool(2)
    private val attempts = LruCache<String, Long>(128)
    private val main = Handler(Looper.getMainLooper())
    private val memory = LruCache<String, Bitmap>(64)
    @Volatile private var generation = 0
    @Volatile private var clearing = false

    fun origin(url: String): String? {
        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port >= 0) uri.port else if (scheme == "https") 443 else 80
        return "$scheme://$host:$port"
    }

    private fun directory(context: Context) = File(context.cacheDir, "site-icons")

    private fun file(context: Context, key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(directory(context), Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) + ".png")
    }

    fun homeImage(context: Context, url: String): String? {
        val key = origin(url) ?: return null
        if (clearing) return null
        val image = file(context, "home:$key").takeIf { it.isFile } ?: file(context, key)
        return if (image.isFile) Uri.fromFile(image).toString() else null
    }

    fun upgradeHome(context: Context, page: String, links: String?, updated: () -> Unit) {
        val key = origin(page) ?: return
        val now = System.currentTimeMillis()
        if ((attempts.get(key) ?: 0L) > now) return
        attempts.put(key, now + 15 * 60_000L)
        val app = context.applicationContext
        val version = generation
        downloads.execute {
            val dest = file(app, "home:$key")
            if (version != generation || now - dest.lastModified() < 7 * 86_400_000L) return@execute
            val icon = runCatching { HomeIcons.fetch(page, links) }.getOrNull() ?: return@execute
            io.execute {
                if (version == generation && write(dest, icon)) {
                    main.post { if (version == generation) updated() }
                }
            }
        }
    }

    // All writes and cache removal run on the same serial executor.
    private fun write(dest: File, bitmap: Bitmap): Boolean = runCatching {
        val dir = requireNotNull(dest.parentFile)
        dir.mkdirs()
        val tmp = File(dir, "pending")
        if (!tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }) return false
        if (!tmp.renameTo(dest)) return false
        val files = dir.listFiles()
        if (files != null && files.size > 512) files.sortedBy { it.lastModified() }.take(32).forEach { it.delete() }
        true
    }.getOrDefault(false)

    fun save(context: Context, url: String, icon: Bitmap) {
        val key = origin(url) ?: return
        val app = context.applicationContext
        val size = maxOf(icon.width, icon.height)
        val bitmap = if (size <= 96) icon else Bitmap.createScaledBitmap(
            icon, maxOf(1, icon.width * 96 / size), maxOf(1, icon.height * 96 / size), true
        )
        memory.put(key, bitmap)
        io.execute { write(file(app, key), bitmap) }
    }

    // Each list row owns a fresh ImageView. Keep its tinted placeholder on a cache miss.
    fun bind(view: ImageView, url: String) {
        val key = origin(url) ?: return
        memory.get(key)?.let { show(view, it); return }
        val app = view.context.applicationContext
        val target = WeakReference(view)
        val version = generation
        io.execute {
            val bitmap = memory.get(key) ?: file(app, key).takeIf { it.isFile }
                ?.let { BitmapFactory.decodeFile(it.path) } ?: return@execute
            main.post {
                if (version != generation) return@post
                val current = memory.get(key) ?: bitmap.also { memory.put(key, it) }
                target.get()?.let { show(it, current) }
            }
        }
    }

    private fun show(view: ImageView, bitmap: Bitmap) {
        view.clearColorFilter()
        view.setImageBitmap(bitmap)
    }

    fun clear(context: Context) {
        generation++
        attempts.evictAll()
        memory.evictAll()
        clearing = true
        val dir = directory(context)
        io.execute {
            try { dir.deleteRecursively() } finally { clearing = false }
        }
    }
}
