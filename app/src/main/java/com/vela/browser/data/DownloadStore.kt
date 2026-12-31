package com.vela.browser.data

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import com.vela.browser.download.DEFAULT_THREADS
import com.vela.browser.download.DownloadService
import com.vela.browser.download.DownloadTask
import com.vela.browser.download.MAX_THREADS
import java.io.File

data class DownloadInfo(
    val status: Int,
    val downloaded: Long,
    val total: Long,
    val reason: Int,
    val localUri: String
) {
    companion object {
        const val STATUS_PENDING = 1
        const val STATUS_RUNNING = 2
        const val STATUS_PAUSED = 4
        const val STATUS_SUCCESSFUL = 8
        const val STATUS_FAILED = 16
    }
}

class DownloadStore internal constructor(context: Context, private val db: VelaDatabase) {
    private val app: Context = context.applicationContext
    private val dm: DownloadManager = app.getSystemService(DownloadManager::class.java)
    // Accessed on the main thread. Only the transfer counters cross thread boundaries.
    private val active = mutableMapOf<Long, DownloadTask>()
    private val tasks by lazy {
        db.downloads().get().onEach { rec ->
            if (rec.dmId < 0 && rec.threads > 1 && rec.status == DownloadInfo.STATUS_PENDING) {
                // A previous process stopped mid-transfer. Cookies are never persisted.
                rec.status = DownloadInfo.STATUS_FAILED
                persistResult(rec)
            }
        }
    }
    val records: List<DownloadRecord> get() = tasks

    private fun record(rec: DownloadRecord) {
        rec.id = maxOf(rec.id, (tasks.firstOrNull()?.id ?: 0L) + 1)
        tasks.add(0, rec)
        val snapshot = rec.copy()
        db.write { putDownload(snapshot) }
    }

    fun hasStoragePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) return true
        return context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun enqueue(
        url: String, fileName: String, mime: String, ua: String, referer: String,
        cookie: String, title: String, threads: Int = DEFAULT_THREADS
    ): DownloadRecord? {
        val safe = UrlTools.fileSafe(fileName)
        try {
            require(UrlTools.isHttp(url) && threads in 1..MAX_THREADS)
            val rec = DownloadRecord(
                id = System.currentTimeMillis(), url = url, fileName = safe, mime = mime, threads = threads,
                title = title, ua = ua, referer = referer, time = System.currentTimeMillis(), status = DownloadInfo.STATUS_PENDING
            )
            if (threads > 1) {
                record(rec)
                active[rec.id] = DownloadTask(rec, cookie)
                try {
                    checkNotNull(app.startForegroundService(Intent(app, DownloadService::class.java).putExtra("id", rec.id)))
                } catch (e: Exception) {
                    remove(rec)
                    throw e
                }
                return rec
            }
            // Explicit single-connection downloads retain the system download manager.
            val request = DownloadManager.Request(Uri.parse(url))
            request.setTitle(safe)
            request.setDescription(title.ifBlank { UrlTools.displayName("", url) })
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Vela/$safe")
            if (mime.isNotBlank()) request.setMimeType(mime)
            if (ua.isNotBlank()) request.addRequestHeader("User-Agent", ua)
            if (referer.isNotBlank()) request.addRequestHeader("Referer", referer)
            if (cookie.isNotBlank()) request.addRequestHeader("Cookie", cookie)
            request.setAllowedOverMetered(true)
            request.setAllowedOverRoaming(true)
            rec.dmId = dm.enqueue(request)
            record(rec)
            return rec
        } catch (e: Exception) {
            Toast.makeText(app, "下载失败：${e.localizedMessage ?: "未知错误"}", Toast.LENGTH_LONG).show()
            return null
        }
    }

    internal fun task(id: Long) = active[id]

    internal fun finish(task: DownloadTask, result: DownloadTask.Result?) {
        val rec = task.record
        if (active[rec.id] !== task) {
            // Removed while the worker was publishing the file.
            result?.delete(app)
            return
        }
        active.remove(rec.id)
        if (result == null) {
            rec.status = DownloadInfo.STATUS_FAILED
        } else {
            rec.status = DownloadInfo.STATUS_SUCCESSFUL
            rec.totalSize = result.size
            rec.dmId = result.dmId
            rec.localUri = result.uri
            rec.fileName = result.name
        }
        persistResult(rec)
    }

    private fun persistResult(rec: DownloadRecord) {
        val args = arrayOf<Any>(rec.status, rec.totalSize, rec.dmId, rec.localUri, rec.fileName, rec.id)
        db.write { execSQL("UPDATE downloads SET status=?,totalSize=?,dmId=?,localUri=?,fileName=? WHERE id=?", args) }
    }

    fun query(rec: DownloadRecord): DownloadInfo? {
        active[rec.id]?.let { return it.info() }
        if (rec.dmId < 0) {
            val status = if (rec.threads == 1) DownloadInfo.STATUS_SUCCESSFUL else rec.status
            return DownloadInfo(status, rec.totalSize, rec.totalSize, 0, rec.localUri)
        }
        val c = try { dm.query(DownloadManager.Query().setFilterById(rec.dmId)) } catch (_: Exception) { return null }
        c?.use {
            if (it.moveToFirst()) {
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val down = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                val uri = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)) ?: ""
                return DownloadInfo(status, down.coerceAtLeast(0), total, reason, uri)
            }
        }
        return null
    }

    fun remove(rec: DownloadRecord) {
        active.remove(rec.id)?.transfer?.cancel()
        if (rec.dmId >= 0) try { dm.remove(rec.dmId) } catch (_: Exception) { }
        if (rec.localUri.isNotBlank()) {
            try {
                val u = Uri.parse(rec.localUri)
                if (u.scheme == "file") File(u.path!!).delete()
                else if (Build.VERSION.SDK_INT >= 29) app.contentResolver.delete(u, null, null)
            } catch (_: Exception) { }
        }
        val id = rec.id
        tasks.removeAll { it.id == id }
        db.write { delete("downloads", "id=?", arrayOf(id.toString())) }
    }

    fun restart(rec: DownloadRecord): DownloadRecord? {
        if (!UrlTools.isHttp(rec.url)) return null
        val cookie = if (rec.referer.isBlank()) "" else runCatching {
            CookieManager.getInstance().getCookie(rec.url)
        }.getOrNull().orEmpty()
        remove(rec)
        return enqueue(rec.url, rec.fileName, rec.mime, rec.ua, rec.referer, cookie, rec.title, rec.threads)
    }

    fun open(rec: DownloadRecord, context: Context) {
        try {
            val info = query(rec)
            val uri: Uri
            val mime = rec.mime
            if (rec.dmId >= 0) {
                uri = dm.getUriForDownloadedFile(rec.dmId) ?: Uri.parse(info?.localUri ?: "")
                @Suppress("DEPRECATION")
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime.ifBlank { "*/*" })
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            } else if (rec.localUri.isNotBlank()) {
                uri = Uri.parse(rec.localUri)
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime.ifBlank { "*/*" })
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                Toast.makeText(app, "文件不可用", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(app, "没有可用于打开此文件的应用", Toast.LENGTH_SHORT).show()
        }
    }

    /** Save bytes (blob: or data: downloads) into the public Downloads/Vela directory. */
    fun saveBytes(fileName: String, mime: String, bytes: ByteArray, url: String, title: String): DownloadRecord? {
        val safe = UrlTools.fileSafe(fileName)
        try {
            val uri: Uri
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues()
                values.put(MediaStore.Downloads.DISPLAY_NAME, safe)
                values.put(MediaStore.Downloads.MIME_TYPE, mime.ifBlank { "application/octet-stream" })
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Vela")
                values.put(MediaStore.Downloads.IS_PENDING, 1)
                val resolver = app.contentResolver
                uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw RuntimeException("无法创建文件")
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw RuntimeException("无法写入文件")
                values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Vela")
                dir.mkdirs()
                val file = File(dir, safe)
                file.writeBytes(bytes)
                @Suppress("DEPRECATION")
                android.media.MediaScannerConnection.scanFile(app, arrayOf(file.absolutePath), arrayOf(mime)) { _, _ -> }
                uri = Uri.fromFile(file)
            }
            val rec = DownloadRecord(
                id = System.currentTimeMillis(), dmId = -1, url = url, fileName = safe, mime = mime,
                title = title, localUri = uri.toString(), totalSize = bytes.size.toLong(),
                time = System.currentTimeMillis(), status = DownloadInfo.STATUS_SUCCESSFUL
            )
            record(rec)
            return rec
        } catch (e: Exception) {
            Toast.makeText(app, "保存失败：${e.localizedMessage ?: ""}", Toast.LENGTH_LONG).show()
            return null
        }
    }

    fun saveDataUrl(dataUrl: String, mimeHint: String, nameHint: String): DownloadRecord? {
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:") || comma < 0) return null
        val header = dataUrl.substring(5, comma)
        val payload = dataUrl.substring(comma + 1)
        val mime = header.substringBefore(';').ifBlank { mimeHint.ifBlank { "application/octet-stream" } }
        val bytes = try {
            if (header.contains(";base64")) Base64.decode(payload, Base64.DEFAULT)
            else Uri.decode(payload).toByteArray(Charsets.UTF_8)
        } catch (_: Exception) { return null }
        val ext = when {
            mime.startsWith("image/png") -> ".png"; mime.startsWith("image/jpeg") -> ".jpg"
            mime.startsWith("image/webp") -> ".webp"; mime.startsWith("image/svg") -> ".svg"
            mime.startsWith("image/gif") -> ".gif"
            else -> ""
        }
        var name = nameHint.ifBlank { "data" }
        if (ext.isNotEmpty() && !name.contains('.')) name += ext
        return saveBytes(name, mime, bytes, "data:", name)
    }

    companion object {
        fun guessName(url: String, disposition: String?, mime: String?): String {
            var name = URLUtil.guessFileName(url, disposition, mime)
            if (name.isBlank() || name == "downloadfile") {
                val path = runCatching { Uri.parse(url).path }.getOrNull().orEmpty()
                val last = path.substringAfterLast('/').substringBefore('?')
                if (last.isNotBlank()) name = last
            }
            return UrlTools.fileSafe(name)
        }
    }
}
