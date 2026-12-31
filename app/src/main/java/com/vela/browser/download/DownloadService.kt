package com.vela.browser.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.vela.browser.LibraryActivity
import com.vela.browser.R
import com.vela.browser.VelaApp
import com.vela.browser.data.bytesText
import java.util.concurrent.Executors

class DownloadService : Service() {
    private val store by lazy { (application as VelaApp).downloads }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private val coordinators = Executors.newFixedThreadPool(2)
    private val workers = Executors.newFixedThreadPool(MAX_THREADS)
    private val jobs = mutableSetOf<DownloadTask>()
    private var lastStart = 0

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "下载", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val task = store.task(intent?.getLongExtra("id", -1) ?: -1)
        try {
            startForeground(ONGOING, notification("正在下载", task?.record?.fileName.orEmpty()).build())
        } catch (_: RuntimeException) {
            if (task != null) store.finish(task, null)
            if (jobs.isEmpty()) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (task != null && jobs.add(task)) {
            main.removeCallbacks(progress)
            main.post(progress)
            coordinators.execute {
                val result = try { task.run(applicationContext, workers) } catch (_: Exception) { null }
                main.post { complete(task, result) }
            }
        }
        if (jobs.isEmpty()) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun complete(task: DownloadTask, result: DownloadTask.Result?) {
        store.finish(task, result)
        if (!jobs.remove(task)) return
        if (!task.transfer.cancelled && notifications.areNotificationsEnabled()) {
            val title = if (result == null) "下载失败" else "下载完成"
            notifications.notify(task.record.id.toString(), FINISHED,
                notification(title, task.record.fileName).setAutoCancel(true).build())
        }
        if (jobs.isEmpty()) {
            main.removeCallbacks(progress)
            stopSelf(lastStart)
        }
    }

    private val progress = object : Runnable {
        override fun run() {
            val task = jobs.firstOrNull { !it.transfer.cancelled } ?: return
            val info = task.info()
            val title = if (jobs.size == 1) task.record.fileName else "正在下载 ${jobs.size} 个文件"
            val percent = if (info.total > 0) (100.0 * info.downloaded / info.total).toInt() else 0
            val detail = if (info.total > 0) "${info.downloaded.bytesText()} / ${info.total.bytesText()}"
                else info.downloaded.bytesText()
            val builder = notification(title, detail).setProgress(100, percent, info.total <= 0)
            if (notifications.areNotificationsEnabled()) notifications.notify(ONGOING, builder.build())
            main.postDelayed(this, 1000)
        }
    }

    private fun notification(title: String, detail: String): Notification.Builder {
        val intent = Intent(this, LibraryActivity::class.java).putExtra("mode", "downloads")
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setOnlyAlertOnce(true)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(progress)
        for (task in jobs) {
            task.transfer.cancel()
            store.finish(task, null)
        }
        jobs.clear()
        coordinators.shutdown()
        workers.shutdown()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val ONGOING = 1
        const val FINISHED = 2
    }
}
