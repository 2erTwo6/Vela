package com.vela.browser.data

import android.content.Context
import android.content.SharedPreferences
import android.net.http.SslError
import android.os.Build

class PrivacySettingsStore(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    // Cookie switches were stored in vela_settings before this area existed; keep honouring
    // them when vela_privacy has no value yet.
    private val legacy: SharedPreferences =
        context.applicationContext.getSharedPreferences("vela_settings", Context.MODE_PRIVATE)

    var doNotTrack: Boolean
        get() = sp.getBoolean(KEY_DNT, true)
        set(v) = sp.edit().putBoolean(KEY_DNT, v).apply()

    var disableWebRtc: Boolean
        get() = sp.getBoolean(KEY_WEBRTC, false)
        set(v) = sp.edit().putBoolean(KEY_WEBRTC, v).apply()

    var gpc: Boolean
        get() = sp.getBoolean(KEY_GPC, false)
        set(v) = sp.edit().putBoolean(KEY_GPC, v).apply()

    var forceZoom: Boolean
        get() = sp.getBoolean(KEY_FORCE_ZOOM, false)
        set(v) = sp.edit().putBoolean(KEY_FORCE_ZOOM, v).apply()

    var webDebug: Boolean
        get() = sp.getBoolean(KEY_WEB_DEBUG, false)
        set(v) = sp.edit().putBoolean(KEY_WEB_DEBUG, v).apply()

    var autoShowSniffer: Boolean
        get() = sp.getBoolean(KEY_AUTO_SNIFFER, false)
        set(v) = sp.edit().putBoolean(KEY_AUTO_SNIFFER, v).apply()

    var disablePredictiveBack: Boolean
        get() = sp.getBoolean(KEY_DISABLE_PREDICTIVE_BACK, false)
        set(v) = sp.edit().putBoolean(KEY_DISABLE_PREDICTIVE_BACK, v).apply()

    var disableCustomTabs: Boolean
        get() = sp.getBoolean(KEY_DISABLE_CUSTOM_TABS, false)
        set(v) = sp.edit().putBoolean(KEY_DISABLE_CUSTOM_TABS, v).apply()

    var cookiesEnabled: Boolean
        get() = sp.getBoolean(KEY_COOKIES, legacy.getBoolean("cookies_enabled", true))
        set(v) = sp.edit().putBoolean(KEY_COOKIES, v).apply()

    var thirdPartyCookies: Boolean
        get() = sp.getBoolean(KEY_THIRD_PARTY_COOKIES, legacy.getBoolean("third_party_cookies", true))
        set(v) = sp.edit().putBoolean(KEY_THIRD_PARTY_COOKIES, v).apply()

    var ignoredSslMask: Int
        get() = sp.getInt(KEY_IGNORED_SSL, 0) and SSL_ALL
        set(v) = sp.edit().putInt(KEY_IGNORED_SSL, v and SSL_ALL).apply()

    fun reset() {
        sp.edit().clear().apply()
    }

    companion object {
        const val SP_NAME = "vela_privacy"

        private const val KEY_DNT = "dnt"
        private const val KEY_WEBRTC = "disable_webrtc"
        private const val KEY_GPC = "gpc"
        private const val KEY_FORCE_ZOOM = "force_zoom"
        private const val KEY_WEB_DEBUG = "web_debug"
        private const val KEY_AUTO_SNIFFER = "auto_show_sniffer"
        private const val KEY_DISABLE_PREDICTIVE_BACK = "disable_predictive_back"
        private const val KEY_DISABLE_CUSTOM_TABS = "disable_custom_tabs"
        private const val KEY_COOKIES = "cookies_enabled"
        private const val KEY_THIRD_PARTY_COOKIES = "third_party_cookies"
        private const val KEY_IGNORED_SSL = "ignored_ssl_warning"

        const val SSL_UNTRUSTED = 1
        const val SSL_DATE_INVALID = 2
        const val SSL_EXPIRED = 4
        const val SSL_IDMISMATCH = 8
        const val SSL_NOT_YET_VALID = 16
        const val SSL_INVALID = 32
        const val SSL_ALL = 63

        val SSL_ERRORS: List<Pair<Int, String>> = listOf(
            SSL_UNTRUSTED to "证书不受信任",
            SSL_DATE_INVALID to "证书日期无效",
            SSL_EXPIRED to "证书已过期",
            SSL_IDMISMATCH to "证书域名与网站域名不匹配",
            SSL_NOT_YET_VALID to "证书尚未生效",
            SSL_INVALID to "证书无效"
        )

        fun sslErrorMask(error: SslError?): Int {
            if (error == null) return 0
            var mask = 0
            if (error.hasError(SslError.SSL_UNTRUSTED)) mask = mask or SSL_UNTRUSTED
            if (error.hasError(SslError.SSL_DATE_INVALID)) mask = mask or SSL_DATE_INVALID
            if (error.hasError(SslError.SSL_EXPIRED)) mask = mask or SSL_EXPIRED
            if (error.hasError(SslError.SSL_IDMISMATCH)) mask = mask or SSL_IDMISMATCH
            if (error.hasError(SslError.SSL_NOTYETVALID)) mask = mask or SSL_NOT_YET_VALID
            if (error.hasError(SslError.SSL_INVALID)) mask = mask or SSL_INVALID
            return mask
        }

        fun predictiveBackSupported(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < 34) return false
            val manufacturer = Build.MANUFACTURER ?: ""
            return !manufacturer.equals("HONOR", ignoreCase = true) &&
                !manufacturer.equals("HUAWEI", ignoreCase = true)
        }
    }
}
