package com.vela.browser

import android.content.Context
import android.content.SharedPreferences

class HomeStyleStore(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun snapshot(): HomeStyleSnapshot = HomeStyleSnapshot(
        logoInfo = sp.getInt(KEY_LOGO_INFO, HomeStyleSnapshot.LOGO_DEFAULT),
        searchInfo = sp.getInt(KEY_SEARCH_INFO, HomeStyleSnapshot.SEARCH_DEFAULT),
        favInfo = sp.getInt(KEY_FAV_INFO, HomeStyleSnapshot.FAV_DEFAULT),
        customInfo = sp.getInt(KEY_CUSTOM_INFO, HomeStyleSnapshot.CUSTOM_DEFAULT),
        bgInfo = sp.getInt(KEY_BG_INFO, HomeStyleSnapshot.BACKGROUND_DEFAULT),
        logoChoice = sp.getInt(KEY_LOGO_CHOICE, HomeStyleSnapshot.LOGO_CHOICE_DEFAULT),
        logoHtml = sp.getString(KEY_LOGO_HTML, null),
        customCss = sp.getString(KEY_CUSTOM_CSS, null),
        bgImage = sp.getString(KEY_BG_IMAGE, null),
        bgColor = sp.getInt(KEY_BG_COLOR, HomeStyleSnapshot.NO_COLOR)
    )

    fun setLogoInfo(value: Int) = sp.edit().putInt(KEY_LOGO_INFO, value).apply()
    fun setSearchInfo(value: Int) = sp.edit().putInt(KEY_SEARCH_INFO, value).apply()
    fun setFavInfo(value: Int) = sp.edit().putInt(KEY_FAV_INFO, value).apply()
    fun setCustomInfo(value: Int) = sp.edit().putInt(KEY_CUSTOM_INFO, value).apply()
    fun setBgInfo(value: Int) = sp.edit().putInt(KEY_BG_INFO, value).apply()
    fun setLogoChoice(value: Int) = sp.edit().putInt(KEY_LOGO_CHOICE, value).apply()
    fun setLogoHtml(value: String?) = sp.edit().putString(KEY_LOGO_HTML, value).apply()
    fun setCustomCss(value: String?) = sp.edit().putString(KEY_CUSTOM_CSS, value).apply()
    fun setBgImage(value: String?) = sp.edit().putString(KEY_BG_IMAGE, value).apply()
    fun setBgColor(value: Int) = sp.edit().putInt(KEY_BG_COLOR, value).apply()

    fun reset() {
        sp.edit().clear().apply()
    }

    companion object {
        const val FILE = "vela_home_style"

        const val KEY_LOGO_INFO = "logo_info"
        const val KEY_SEARCH_INFO = "search_info"
        const val KEY_FAV_INFO = "fav_info"
        const val KEY_CUSTOM_INFO = "custom_info"
        const val KEY_BG_INFO = "bg_info"
        const val KEY_LOGO_CHOICE = "logo_choice"
        const val KEY_LOGO_HTML = "logo_html"
        const val KEY_CUSTOM_CSS = "custom_css"
        const val KEY_BG_IMAGE = "bg_image"
        const val KEY_BG_COLOR = "bg_color"
    }
}
