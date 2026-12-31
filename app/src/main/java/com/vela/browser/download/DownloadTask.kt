package com.vela.browser.download

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.vela.browser.data.DownloadInfo
import com.vela.browser.data.DownloadRecord
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ExecutorService

internal class DownloadTask(val record: DownloadRecord, cookie: String) {
    val transfer = RangeDownload(record.url, record.threads, record.ua, record.referer, cookie)
    @Volatile private var running = false

    fun info() = DownloadInfo(
        if (running) DownloadInfo.STATUS_RUNNING else DownloadInfo.STATUS_PENDING,
        transfer.downloaded, transfer.total, 0, ""
    )

    data class Result(val name: String, val size: Long, val uri: String = "", val dmId: Long = -1) {
        fun delete(context: Context) {
            runCatching {
                if (dmId >= 0) context.getSystemService(DownloadManager::class.java).remove(dmId)
                else context.contentResolver.delete(Uri.parse(uri), null, null)
            }
        }
    }

    fun run(context: Context, workers: ExecutorService): Result {
        check(!transfer.cancelled)
        running = true
        if (Build.VERSION.SDK_INT < 29) return saveLegacy(context, workers)

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, record.fileName)
            put(MediaStore.Downloads.MIME_TYPE, record.mime.ifBlank { "application/octet-stream" })
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Vela")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            val fd = checkNotNull(resolver.openFileDescriptor(uri, "rw"))
            val size = ParcelFileDescriptor.AutoCloseOutputStream(fd).use {
                transfer.download(it.channel, workers)
            }
            check(!transfer.cancelled)
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
            val name = runCatching {
                resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()
            return Result(name ?: record.fileName, size, uri.toString())
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, workers: ExecutorService): Result {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Vela")
        dir.mkdirs()
        val temp = File.createTempFile(".vela-", ".part", dir)
        try {
            val size = FileOutputStream(temp).use { transfer.download(it.channel, workers) }
            check(!transfer.cancelled)
            var file = File(dir, record.fileName)
            var suffix = 0
            while (!file.createNewFile()) {
                val base = record.fileName.substringBeforeLast('.')
                file = File(dir, "$base (${++suffix})${record.fileName.removePrefix(base)}")
            }
            try {
                check(temp.renameTo(file))
                val dmId = context.getSystemService(DownloadManager::class.java).addCompletedDownload(
                    file.name, record.title.ifBlank { file.name }, true,
                    record.mime.ifBlank { "application/octet-stream" }, file.path, size, false
                )
                check(dmId >= 0)
                return Result(file.name, size, dmId = dmId)
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        } finally {
            temp.delete()
        }
    }
}
