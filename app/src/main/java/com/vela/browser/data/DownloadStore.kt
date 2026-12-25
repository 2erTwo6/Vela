package com.vela.browser.data

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.URLUtil
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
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

class DownloadStore(context: Context) {
    private val app: Context = context.applicationContext
    private val sp: SharedPreferences = app.getSharedPreferences("vela_downloads", Context.MODE_PRIVATE)
    private val dm: DownloadManager = app.getSystemService(DownloadManager::class.java)
    val records: MutableList<DownloadRecord> = mutableListOf()

    init { load() }

    private fun load() {
        try {
            val a = JSONArray(sp.getString("records", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                records.add(DownloadRecord(
                    o.optLong("id"), o.optLong("dmId", -1), o.optString("url"), o.optString("fileName"),
                    o.optString("mime"), o.optString("title"), o.optString("ua"), o.optString("referer"),
                    o.optString("localUri"), o.optLong("totalSize"), o.optLong("time"), o.optInt("status"), o.optString("error")
                ))
            }
        } catch (_: Exception) { }
    }

    private fun save() {
        try {
            val a = JSONArray()
            for (r in records) {
                val o = JSONObject()
                o.put("id", r.id); o.put("dmId", r.dmId); o.put("url", r.url); o.put("fileName", r.fileName)
                o.put("mime", r.mime); o.put("title", r.title); o.put("ua", r.ua); o.put("referer", r.referer)
                o.put("localUri", r.localUri); o.put("totalSize", r.totalSize); o.put("time", r.time)
                o.put("status", r.status); o.put("error", r.error)
                a.put(o)
            }
            sp.edit().putString("records", a.toString()).apply()
        } catch (_: Exception) { }
    }

    fun hasStoragePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) return true
        return context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /**
     * Enqueue a regular HTTP(S) download through Android's DownloadManager so progress,
     * retries and the system notification are handled by the platform.
     */
    fun enqueue(
        url: String, fileName: String, mime: String, ua: String, referer: String,
        cookie: String, title: String
    ): DownloadRecord? {
        val safe = UrlTools.fileSafe(fileName)
        try {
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
            val dmId = dm.enqueue(request)
            val rec = DownloadRecord(
                id = System.currentTimeMillis(), dmId = dmId, url = url, fileName = safe, mime = mime,
                title = title, ua = ua, referer = referer, time = System.currentTimeMillis(), status = DownloadInfo.STATUS_PENDING
            )
            records.add(0, rec)
            save()
            return rec
        } catch (e: Exception) {
            Toast.makeText(app, "下载失败：${e.localizedMessage ?: "未知错误"}", Toast.LENGTH_LONG).show()
            return null
        }
    }

    fun query(rec: DownloadRecord): DownloadInfo? {
        if (rec.dmId < 0) return DownloadInfo(rec.status, rec.totalSize, rec.totalSize, 0, rec.localUri)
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
        if (rec.dmId >= 0) try { dm.remove(rec.dmId) } catch (_: Exception) { }
        if (rec.localUri.isNotBlank()) {
            try {
                val u = Uri.parse(rec.localUri)
                if (u.scheme == "file") File(u.path!!).delete()
                else if (Build.VERSION.SDK_INT >= 29) app.contentResolver.delete(u, null, null)
            } catch (_: Exception) { }
        }
        records.removeAll { it.id == rec.id }
        save()
    }

    fun restart(rec: DownloadRecord): DownloadRecord? {
        remove(rec)
        return enqueue(rec.url, rec.fileName, rec.mime, rec.ua, rec.referer, "", rec.title)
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
            records.add(0, rec)
            save()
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
