package com.vela.browser.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

class Prefs(context: Context) {
    private val appCtx: Context = context.applicationContext
    private val sp: SharedPreferences = appCtx.getSharedPreferences("vela_settings", Context.MODE_PRIVATE)
    private val siteSp: SharedPreferences = appCtx.getSharedPreferences("vela_sites", Context.MODE_PRIVATE)

    var theme: Int
        get() = sp.getInt("theme", 0)          // 0 system, 1 light, 2 dark
        set(v) = sp.edit().putInt("theme", v).apply()
     
    var welcomeAgreed: Boolean
        get() = sp.getBoolean("welcome_agreed", false)
        set(v) = sp.edit().putBoolean("welcome_agreed", v).apply()
    var searchEngine: String
        get() = sp.getString("search_engine", "bing")!!
        set(v) = sp.edit().putString("search_engine", v).apply()
    var customSearch: String
        get() = sp.getString("custom_search", "")!!
        set(v) = sp.edit().putString("custom_search", v).apply()
    var homepage: String
        get() = sp.getString("homepage", "")!!
        set(v) = sp.edit().putString("homepage", v.trim()).apply()
    var searchSuggestions: Boolean
        get() = sp.getBoolean("search_suggestions", true)
        set(v) = sp.edit().putBoolean("search_suggestions", v).apply()
    var restoreTabs: Boolean
        get() = sp.getBoolean("restore_tabs", true)
        set(v) = sp.edit().putBoolean("restore_tabs", v).apply()
    var uaPreset: Int
        get() = sp.getInt("ua_preset", 0)
        set(v) = sp.edit().putInt("ua_preset", v).apply()
    var customUa: String
        get() = sp.getString("custom_ua", "")!!
        set(v) = sp.edit().putString("custom_ua", v).apply()
    var desktopDefault: Boolean
        get() = sp.getBoolean("desktop_default", false)
        set(v) = sp.edit().putBoolean("desktop_default", v).apply()
    var nightMode: Int
        get() = sp.getInt("night_mode", 0)      // 0 off, 1 on, 2 follow system
        set(v) = sp.edit().putInt("night_mode", v).apply()
    var adblockEnabled: Boolean
        get() = sp.getBoolean("adblock", true)
        set(v) = sp.edit().putBoolean("adblock", v).apply()
    var builtinFilters: Boolean
        get() = sp.getBoolean("builtin_filters", true)
        set(v) = sp.edit().putBoolean("builtin_filters", v).apply()
    var customFilters: String
        get() = sp.getString("custom_filters", "")!!
        set(v) = sp.edit().putString("custom_filters", v).apply()
    var jsEnabled: Boolean
        get() = sp.getBoolean("js_enabled", true)
        set(v) = sp.edit().putBoolean("js_enabled", v).apply()
    var imagesEnabled: Boolean
        get() = sp.getBoolean("images_enabled", true)
        set(v) = sp.edit().putBoolean("images_enabled", v).apply()
    var cookiesEnabled: Boolean
        get() = sp.getBoolean("cookies_enabled", true)
        set(v) = sp.edit().putBoolean("cookies_enabled", v).apply()
    var thirdPartyCookies: Boolean
        get() = sp.getBoolean("third_party_cookies", true)
        set(v) = sp.edit().putBoolean("third_party_cookies", v).apply()
    var dnt: Boolean
        get() = sp.getBoolean("dnt", false)
        set(v) = sp.edit().putBoolean("dnt", v).apply()
    var scriptsEnabled: Boolean
        get() = sp.getBoolean("scripts_enabled", true)
        set(v) = sp.edit().putBoolean("scripts_enabled", v).apply()
    var textZoom: Int
        get() = sp.getInt("text_zoom", 100)
        set(v) = sp.edit().putInt("text_zoom", v.coerceIn(50, 200)).apply()
    var readerFont: Int
        get() = sp.getInt("reader_font", 18)
        set(v) = sp.edit().putInt("reader_font", v.coerceIn(12, 32)).apply()
    var toolbarBottom: Boolean
        get() = sp.getBoolean("toolbar_bottom", true)
        set(v) = sp.edit().putBoolean("toolbar_bottom", v).apply()
    var autoHideToolbar: Boolean
        get() = sp.getBoolean("auto_hide_toolbar", false)
        set(v) = sp.edit().putBoolean("auto_hide_toolbar", v).apply()
    var fullscreen: Boolean
        get() = sp.getBoolean("fullscreen", false)
        set(v) = sp.edit().putBoolean("fullscreen", v).apply()
    var volumeKeyScroll: Boolean
                
        get() = sp.getBoolean("volume_key_scroll", false)
        set(v) = sp.edit().putBoolean("volume_key_scroll", v).apply()
    var backGesture: Boolean
        get() = sp.getBoolean("back_gesture", true)
        set(v) = sp.edit().putBoolean("back_gesture", v).apply()
    var readerConfirm: Boolean
        get() = sp.getBoolean("reader_confirm", false)
        set(v) = sp.edit().putBoolean("reader_confirm", v).apply()
    var dntHeader: Boolean
        get() = sp.getBoolean("dnt_header", true)
        set(v) = sp.edit().putBoolean("dnt_header", v).apply()
    var incognito: Boolean
        get() = sp.getBoolean("incognito", false)
        set(v) = sp.edit().putBoolean("incognito", v).apply()
    var clearOnExit: Boolean
        get() = sp.getBoolean("clear_on_exit", false)
        set(v) = sp.edit().putBoolean("clear_on_exit", v).apply()
    var hideImagesOnlyWifi: Boolean
        get() = sp.getBoolean("images_wifi_only", false)
        set(v) = sp.edit().putBoolean("images_wifi_only", v).apply()
    var showPageTitle: Boolean
        get() = sp.getBoolean("show_page_title", true)
        set(v) = sp.edit().putBoolean("show_page_title", v).apply()
    var incognitoEntered: Boolean
        get() = sp.getBoolean("incognito_entered", true)
        set(v) = sp.edit().putBoolean("incognito_entered", v).apply()
    var searchHistory: MutableList<String>
        get() {
            val raw = sp.getString("search_history", "[]") ?: "[]"
            val out = mutableListOf<String>()
            try {
                val a = org.json.JSONArray(raw)
                for (i in 0 until a.length()) out.add(a.getString(i))
            } catch (_: Exception) { }
            return out
        }
        set(v) {
            val a = org.json.JSONArray()
            v.take(60).forEach { a.put(it) }
            sp.edit().putString("search_history", a.toString()).apply()
        }
    var adblockBlocked: Long
        get() = sp.getLong("adblock_blocked", 0)
        set(v) = sp.edit().putLong("adblock_blocked", v).apply()
    var adblockSaved: Long
        get() = sp.getLong("adblock_saved", 0)
        set(v) = sp.edit().putLong("adblock_saved", v).apply()
    var subscriptions: String
        get() = sp.getString("adblock_subs", "[]")!!
        set(v) = sp.edit().putString("adblock_subs", v).apply()
    var uaOverrides: String
        get() = sp.getString("ua_overrides", "")!!
        set(v) = sp.edit().putString("ua_overrides", v).apply()

    // clipboard/open-app = Allowed, cross-origin redirection = Allowed,
    // go-back-without-reloading = On, pop-ups = Allowed.
    var microphoneAskFirst: Boolean
        get() = sp.getBoolean("site_microphone_ask", true)
        set(v) = sp.edit().putBoolean("site_microphone_ask", v).apply()
    var cameraAskFirst: Boolean
        get() = sp.getBoolean("site_camera_ask", true)
        set(v) = sp.edit().putBoolean("site_camera_ask", v).apply()
     
    var clipboardPolicy: Int
        get() = sp.getInt("site_clipboard_policy", 1).coerceIn(1, 3)
        set(v) = sp.edit().putInt("site_clipboard_policy", v.coerceIn(1, 3)).apply()
     
    var openAppPolicy: Int
        get() = sp.getInt("site_open_app_policy", 1).coerceIn(1, 3)
        set(v) = sp.edit().putInt("site_open_app_policy", v.coerceIn(1, 3)).apply()
    var locationAskFirst: Boolean
        get() = sp.getBoolean("site_location_ask", false)
        set(v) = sp.edit().putBoolean("site_location_ask", v).apply()
    var redirectAskFirst: Boolean
        get() = sp.getBoolean("site_redirect_ask", false)
        set(v) = sp.edit().putBoolean("site_redirect_ask", v).apply()
    var smartBack: Boolean
        get() = sp.getBoolean("site_smart_back", true)
        set(v) = sp.edit().putBoolean("site_smart_back", v).apply()
    var popupAskFirst: Boolean
        get() = sp.getBoolean("site_popup_ask", false)
        set(v) = sp.edit().putBoolean("site_popup_ask", v).apply()

    /** Single in-process store shared by settings pages and Tabs; backed by vela_sites. */
    val siteConfigs: SiteConfigStore by lazy { SiteConfigStore(appCtx, this) }

    /** Legacy SiteProfile view over the new model.  Kept for source compatibility. */
    fun site(host: String): SiteProfile? {
        val c = siteConfigs.get(host) ?: return null
        return SiteProfile(
            desktop = if (c.override(SiteConfig.DESKTOP)) c.flagValue(SiteConfig.DESKTOP) else null,
            uaPreset = if (c.uaChoice == SiteConfig.CUSTOM_UA || c.uaChoice == SiteConfig.DEFAULT_UA) null
                       else if (c.uaChoice == 0) 0 else -c.uaChoice,
            ua = if (c.uaChoice == SiteConfig.CUSTOM_UA) c.customUa else null,
            js = if (c.override(SiteConfig.JAVASCRIPT)) c.flagValue(SiteConfig.JAVASCRIPT) else null,
            images = if (c.override(SiteConfig.IMAGES)) c.flagValue(SiteConfig.IMAGES) else null,
            night = c.night,
            adblock = if (c.override(SiteConfig.ADBLOCK)) c.flagValue(SiteConfig.ADBLOCK) else null,
            textZoom = c.textSize.takeIf { it > 0 },
            readerConfirm = c.readerConfirm
        )
    }

    /**
     * Legacy write path.  It now edits the new mask model in place (so it cannot clobber
     * unrelated new fields) and upgrades legacy JSON on the next [siteConfigs] write.
     * New code should use [siteConfigs] directly.
     */
    fun putSite(host: String, profile: SiteProfile?) {
        if (profile == null || profile.isEmpty()) {
            siteConfigs.remove(host)
            return
        }
        val store = siteConfigs
        val c = store.get(host) ?: SiteConfig()
        profile.desktop?.let { c.setBoth(SiteConfig.DESKTOP, it); c.setEnabled(true) }
        profile.js?.let { c.setBoth(SiteConfig.JAVASCRIPT, it); c.setEnabled(true) }
        profile.images?.let { c.setBoth(SiteConfig.IMAGES, it); c.setEnabled(true) }
        profile.adblock?.let { c.setBoth(SiteConfig.ADBLOCK, it); c.setEnabled(true) }
        profile.uaPreset?.let {
            c.uaChoice = if (it <= 0) SiteConfig.DEFAULT_UA else -it
            c.setEnabled(true)
        }
        profile.ua?.let { c.uaChoice = SiteConfig.CUSTOM_UA; c.customUa = it; c.setEnabled(true) }
        profile.textZoom?.let { c.textSize = it.coerceIn(0, 200); if (it > 0) c.setEnabled(true) }
        c.night = profile.night
        c.readerConfirm = profile.readerConfirm
        store.put(host, c)
    }

    fun siteHosts(): List<String> = siteConfigs.hosts()

    fun clear() {
        sp.edit().clear().apply()
        siteSp.edit().clear().apply()
    }
}
