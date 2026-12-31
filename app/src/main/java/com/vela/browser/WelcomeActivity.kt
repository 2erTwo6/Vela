package com.vela.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.Prefs

class WelcomeActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var page: FrameLayout
    private lateinit var legalOverlay: FrameLayout
    private lateinit var legalWeb: WebView
    private lateinit var legalWebContainer: FrameLayout
    private lateinit var legalTitle: TextView

    companion object {
        private const val TERMS_URL = "file:///android_asset/terms.html"
        private const val PRIVACY_URL = "file:///android_asset/privacy.html"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
        applySystemBars()
        val pal = palette()

        page = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        setContentView(page)
        page.applyInsets(true)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        scroll.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        column.addView(Space(this), LinearLayout.LayoutParams(0, 0, 1f))
        column.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_ui_logo)
            contentDescription = "Vela"
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(120), dp(120)))
        column.addView(Space(this), LinearLayout.LayoutParams(0, 0, 1f))

        column.addView(TextView(this).apply {
            text = "欢迎"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(pal.text)
            typeface = Typeface.DEFAULT
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val terms = "使用协议"
        val privacy = "隐私政策"
        val body = "在使用 Vela 前，你需要认真阅读并同意我们的 $terms 和 $privacy。"
        val span = SpannableString(body)
        fun link(label: String, url: String) {
            val start = body.indexOf(label)
            if (start < 0) return
            val end = start + label.length
            span.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) { openLegal(url, label) }
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = pal.link
                    ds.isUnderlineText = true
                }
            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            span.setSpan(ForegroundColorSpan(pal.link), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            span.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        link(terms, TERMS_URL)
        link(privacy, PRIVACY_URL)
        column.addView(TextView(this).apply {
            text = span
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.text)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
            movementMethod = LinkMovementMethod.getInstance()
            highlightColor = Color.TRANSPARENT
            setPadding(0, 0, 0, 0)
        }, LinearLayout.LayoutParams(dp(260), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16)
            bottomMargin = dp(16)
        })

        column.addView(TextView(this).apply {
            text = "同意并继续"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.onAccent)
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            minWidth = dp(216)
            setPadding(dp(16), dp(12), dp(16), dp(12))
                        
            background = roundBg(pal.accent, dp(50))
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            setOnClickListener { agree() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(4)
        })

        column.addView(TextView(this).apply {
            text = "不同意"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(pal.muted)
            gravity = Gravity.CENTER
            isSingleLine = true
            minWidth = dp(80)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            setOnClickListener { disagree() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(16)
        })

        page.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        legalOverlay = FrameLayout(this).apply {
            setBackgroundColor(pal.bg)
            visibility = View.GONE
        }
        val legalColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = buildAppToolbar("使用协议") { closeLegal() }
        legalTitle = (toolbar.getChildAt(0) as LinearLayout).getChildAt(1) as TextView
        legalColumn.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The legal reader WebView is created lazily: an eager WebView left in a finished
        // WelcomeActivity would stay bound to the shared renderer and, with the default
        // WebViewClient, abort the whole process when Chromium's renderer dies.
        legalWebContainer = FrameLayout(this)
        legalColumn.addView(legalWebContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        legalOverlay.addView(legalColumn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        page.addView(legalOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        installAppBackHandler { handleBack() }
    }

    private fun agree() {
        prefs.welcomeAgreed = true
        if (callingActivity != null) {
            setResult(RESULT_OK)
        } else {
            startActivity(Intent(this, MainActivity::class.java).apply { copyWebRequest(this@WelcomeActivity.intent) })
        }
        finish()
    }

    private fun disagree() {
        appAlert(
            title = "提示",
            message = "你需要同意并接受全部条款后才能开始使用我们的服务。",
            positive = "退出",
            onPositive = { finish() }
        )
    }

    private fun openLegal(url: String, label: String) {
        if (!::legalWeb.isInitialized) {
            legalWeb = WebView(this).apply {
                setBackgroundColor(palette().bg)
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                        view?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                        return true
                    }
                }
            }
            legalWebContainer.addView(legalWeb, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        legalTitle.text = label
        legalWeb.loadUrl(url)
        legalOverlay.visibility = View.VISIBLE
    }

    private fun closeLegal() {
        legalOverlay.visibility = View.GONE
        if (::legalWeb.isInitialized) legalWeb.stopLoading()
    }

    override fun onDestroy() {
        removeAppBackHandler()
        if (::legalWeb.isInitialized) {
            try {
                (legalWeb.parent as? ViewGroup)?.removeView(legalWeb)
                legalWeb.destroy()
            } catch (_: Exception) { }
        }
        super.onDestroy()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
        if (::legalOverlay.isInitialized && legalOverlay.visibility == View.VISIBLE) {
            closeLegal()
        } else {
            disagree()
        }
    }
}

// Keep the temporary read grant alive across both hops of first-run onboarding.
internal fun Intent.copyWebRequest(source: Intent) {
    if (source.action != Intent.ACTION_VIEW) return
    val uri = source.data ?: return
    when (uri.scheme) {
        "http", "https" -> data = uri
        "content" -> {
            if (source.type != "text/html" && source.type != "application/xhtml+xml") return
            setDataAndType(uri, source.type)
            addFlags(source.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        else -> return
    }
    action = Intent.ACTION_VIEW
}
