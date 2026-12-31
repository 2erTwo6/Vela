package com.vela.browser.download

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.webkit.WebSettings
import com.vela.browser.AppDialogBox
import com.vela.browser.VelaApp
import com.vela.browser.WelcomeActivity
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.Prefs
import com.vela.browser.toast

/** A download target that never opens a tab or takes credentials from the browser. */
class DownloadActivity : Activity() {
    private val downloads by lazy { (application as VelaApp).downloads }
    private lateinit var request: ExternalDownload
    private lateinit var name: String
    private var dialog: AppDialogBox? = null
    private var pendingThreads = 0
    private var waitingForWelcome = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = runCatching {
            val text = if (intent.action == Intent.ACTION_SEND) intent.getCharSequenceExtra(Intent.EXTRA_TEXT) else null
            ExternalDownload.parse(intent.action, intent.dataString, intent.type, text)
        }.getOrNull()
        if (input == null) {
            applicationContext.toast("请提供有效的 HTTP/HTTPS 下载链接")
            finish()
            return
        }
        request = input
        name = DownloadStore.guessName(input.url, null, input.mime)
        pendingThreads = savedInstanceState?.getInt("pendingThreads") ?: 0
        waitingForWelcome = savedInstanceState?.getBoolean("waitingForWelcome") == true
        if (waitingForWelcome || pendingThreads != 0) return
        if (Prefs(this).welcomeAgreed) {
            showConfirmation()
        } else {
            waitingForWelcome = true
            startActivityForResult(Intent(this, WelcomeActivity::class.java), REQ_WELCOME)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_WELCOME || !waitingForWelcome) return
        waitingForWelcome = false
        if (resultCode == RESULT_OK && Prefs(this).welcomeAgreed) showConfirmation() else finish()
    }

    private fun showConfirmation() {
        dialog = confirmDownload(request.url, name, onCancel = { finish() }) { threads ->
            if (downloads.hasStoragePermission(this)) {
                enqueue(threads)
            } else {
                pendingThreads = threads
                requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("pendingThreads", pendingThreads)
        outState.putBoolean("waitingForWelcome", waitingForWelcome)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE || pendingThreads == 0) return
        val threads = pendingThreads
        pendingThreads = 0
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            enqueue(threads)
        } else {
            applicationContext.toast("需要存储权限才能下载")
            finish()
        }
    }

    private fun enqueue(threads: Int) {
        val ua = runCatching { WebSettings.getDefaultUserAgent(this) }.getOrDefault("")
        val record = downloads.enqueue(
            request.url, name, downloadMime(name, request.mime), ua,
            referer = "", cookie = "", title = name, threads = threads
        )
        if (record != null) applicationContext.toast("开始下载：${record.fileName}")
        finish()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    private companion object {
        const val REQ_WELCOME = 1
        const val REQ_STORAGE = 2
    }
}
