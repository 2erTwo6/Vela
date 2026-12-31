package com.vela.browser

import android.content.Context
import android.content.SharedPreferences

data class AppMenuEntry(val id: Int, val title: String, val icon: Int)

data class AppContextMenuItem(val id: Int, val title: String, val icon: Int, val targets: Int)

object AppMenuCatalog {
     
    const val SETTINGS_ID = 10
    const val LAYOUT_ZOOM_ID = 42
    const val PAGE_INFO_ID = 43

    val DEFAULT_DISPLAYED: IntArray = intArrayOf(
        1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 14, 15, PAGE_INFO_ID, 16, 17, 18, 19,
        LAYOUT_ZOOM_ID, 25, 34, 33, 30, 28, 29, 31, 35
    )

    val items: List<AppMenuEntry> = listOf(
        AppMenuEntry(1, "夜间模式", R.drawable.ic_ui_menu_night),
        AppMenuEntry(2, "书签", R.drawable.ic_ui_menu_bookmark),
        AppMenuEntry(3, "历史", R.drawable.ic_ui_menu_history),
        AppMenuEntry(4, "下载", R.drawable.ic_ui_menu_downloads),
        AppMenuEntry(5, "隐身", R.drawable.ic_ui_menu_incognito),
        AppMenuEntry(6, "分享", R.drawable.ic_ui_menu_share),
        AppMenuEntry(7, "添加书签", R.drawable.ic_ui_menu_add_bookmark),
        AppMenuEntry(8, "电脑模式", R.drawable.ic_ui_menu_desktop),
        AppMenuEntry(9, "工具箱", R.drawable.ic_ui_menu_tools),
        AppMenuEntry(10, "设置", R.drawable.ic_ui_menu_settings),
        AppMenuEntry(11, "页内查找", R.drawable.ic_ui_menu_find),
        AppMenuEntry(12, "保存", R.drawable.ic_ui_menu_save),
        AppMenuEntry(14, "翻译", R.drawable.ic_ui_menu_translate),
        AppMenuEntry(15, "源码", R.drawable.ic_ui_menu_source),
        AppMenuEntry(PAGE_INFO_ID, "页面信息", R.drawable.ic_ui_ctx_page_info),
        AppMenuEntry(16, "全屏", R.drawable.ic_ui_menu_fullscreen),
        AppMenuEntry(17, "有图模式", R.drawable.ic_ui_menu_image_mode),
        AppMenuEntry(18, "资源嗅探", R.drawable.ic_ui_menu_resource),
        AppMenuEntry(19, "浏览器标识", R.drawable.ic_ui_menu_useragent),
        AppMenuEntry(24, "刷新网页", R.drawable.ic_ui_reload),
        AppMenuEntry(25, "扫描二维码", R.drawable.ic_ui_menu_scan),
        AppMenuEntry(26, "网站设定", R.drawable.ic_ui_menu_site_conf),
        AppMenuEntry(27, "脚本", R.drawable.ic_ui_menu_scripts),
        AppMenuEntry(28, "广告拦截", R.drawable.ic_ui_menu_adblock),
        AppMenuEntry(29, "字体大小", R.drawable.ic_ui_menu_font_size),
        AppMenuEntry(LAYOUT_ZOOM_ID, "布局缩放", R.drawable.ic_ui_menu_layout_zoom),
        AppMenuEntry(30, "屏幕方向", R.drawable.ic_ui_menu_rotation),
        AppMenuEntry(31, "清除数据", R.drawable.ic_ui_menu_clear_data),
        AppMenuEntry(32, "打印/PDF", R.drawable.ic_ui_menu_print),
        AppMenuEntry(33, "朗读网页", R.drawable.ic_ui_menu_read_aloud),
        AppMenuEntry(40, "添加主页收藏", R.drawable.ic_ui_menu_add_favorite),
        AppMenuEntry(34, "添加到桌面", R.drawable.ic_ui_menu_add_to_home),
        AppMenuEntry(35, "定制菜单", R.drawable.ic_ui_menu_customize),
        AppMenuEntry(36, "阅读模式", R.drawable.ic_ui_menu_reader),
        AppMenuEntry(37, "其它应用打开", R.drawable.ic_ui_menu_open_with)
    )

    val ALL_IDS = items.map { it.id }
    private val byId: Map<Int, AppMenuEntry> = items.associateBy { it.id }

    fun find(id: Int): AppMenuEntry? = byId[id]

    // ------------------------------------------------------------------------------------
        
    // ------------------------------------------------------------------------------------

    const val CTX_TARGET_LINK = 1
    const val CTX_TARGET_IMAGE = 2
    const val CTX_COPY_LINK_TEXT = 29
    const val CTX_FREE_COPY = 35

    val ctxItems: List<AppContextMenuItem> = listOf(
        AppContextMenuItem(0, "后台打开", R.drawable.ic_ui_ctx_background, CTX_TARGET_LINK),
        AppContextMenuItem(1, "新标签打开", R.drawable.ic_ui_ctx_new_tab, CTX_TARGET_LINK),
        AppContextMenuItem(2, "查看图片", R.drawable.ic_ui_ctx_view_image, CTX_TARGET_IMAGE),
        AppContextMenuItem(6, "保存图片", R.drawable.ic_ui_ctx_save_image, CTX_TARGET_IMAGE),
        AppContextMenuItem(38, "下载图片", R.drawable.ic_ui_ctx_download_image, CTX_TARGET_IMAGE),
        AppContextMenuItem(39, "复制图片", R.drawable.ic_ui_ctx_copy_image, CTX_TARGET_IMAGE),
        AppContextMenuItem(33, "分享图片", R.drawable.ic_ui_ctx_share_image, CTX_TARGET_IMAGE),
        AppContextMenuItem(7, "以图搜图", R.drawable.ic_ui_ctx_search_image, CTX_TARGET_IMAGE),
        AppContextMenuItem(8, "看图模式", R.drawable.ic_ui_menu_image_mode, CTX_TARGET_IMAGE),
        AppContextMenuItem(22, "页面信息", R.drawable.ic_ui_ctx_page_info, CTX_TARGET_LINK or CTX_TARGET_IMAGE),
        AppContextMenuItem(34, "扫描二维码", R.drawable.ic_ui_menu_scan, CTX_TARGET_LINK or CTX_TARGET_IMAGE),
        AppContextMenuItem(3, "复制链接", R.drawable.ic_ui_ctx_copy_link, CTX_TARGET_LINK),
        AppContextMenuItem(CTX_COPY_LINK_TEXT, "复制链接文本", R.drawable.ic_ui_ctx_copy_link_text, CTX_TARGET_LINK),
        AppContextMenuItem(CTX_FREE_COPY, "自由复制", R.drawable.ic_ui_ctx_select_text, CTX_TARGET_LINK),
        AppContextMenuItem(31, "分享", R.drawable.ic_ui_menu_share, CTX_TARGET_LINK)
    )

    val SUPPORTED_CTX_IDS: Set<Int> = setOf(0, 1, 2, 3, 6, 7, 22, CTX_COPY_LINK_TEXT, 31, 33, 34, CTX_FREE_COPY, 38, 39)

    val DEFAULT_HIDDEN_CTX: IntArray = intArrayOf(6, 39)
}

class MenuConfigStore(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // ---- main menu -----------------------------------------------------------------------
     
    fun displayedMenus(): IntArray {
        val raw = sp.getString(KEY_DISPLAYED, null) ?: return AppMenuCatalog.DEFAULT_DISPLAYED.copyOf()
        val ids = parseIntArray(raw).toMutableList()
        val hidden = hiddenMenus()
        // Older customized menus have no entry on either side. Respect explicit hiding.
        fun insertMissing(id: Int, after: Int) {
            if (id in ids || id in hidden) return
            val anchor = ids.indexOf(after)
            ids.add(if (anchor >= 0) anchor + 1 else ids.size, id)
        }
        insertMissing(AppMenuCatalog.LAYOUT_ZOOM_ID, after = 29)
        insertMissing(AppMenuCatalog.PAGE_INFO_ID, after = 15)
        return ids.toIntArray()
    }

    fun hiddenMenus(): IntArray {
        val raw = sp.getString(KEY_HIDDEN, null)
        return if (raw.isNullOrEmpty()) IntArray(0) else parseIntArray(raw)
    }

    fun saveMenus(displayed: IntArray?, hidden: IntArray?) {
        sp.edit()
            .putString(KEY_DISPLAYED, displayed?.let(::encodeIntArray))
            .putString(KEY_HIDDEN, hidden?.let(::encodeIntArray))
            .commit()
    }

    fun resetMenus() {
        sp.edit().remove(KEY_DISPLAYED).remove(KEY_HIDDEN).commit()
    }

    fun menusCustomized(): Boolean =
        sp.contains(KEY_DISPLAYED) || sp.contains(KEY_HIDDEN)

    // ---- long-press (context) menu -------------------------------------------------------
     
    fun hiddenContextMenus(): IntArray {
        val raw = sp.getString(KEY_HIDDEN_CTX, null) ?: return AppMenuCatalog.DEFAULT_HIDDEN_CTX.copyOf()
        val ids = parseIntArray(raw)
        // Older editors always saved 29 as hidden without offering a toggle.
        if (sp.getInt(KEY_CTX_VERSION, 0) == 0) {
            return ids.filterNot { it == AppMenuCatalog.CTX_COPY_LINK_TEXT }.toIntArray()
        }
        return ids
    }

    fun saveHiddenContextMenus(ids: IntArray?) {
        if (ids == null) return resetHiddenContextMenus()
        sp.edit().putString(KEY_HIDDEN_CTX, encodeIntArray(ids)).putInt(KEY_CTX_VERSION, 1).commit()
    }

    fun resetHiddenContextMenus() {
        sp.edit().remove(KEY_HIDDEN_CTX).remove(KEY_CTX_VERSION).commit()
    }

    fun contextMenusCustomized(): Boolean = sp.contains(KEY_HIDDEN_CTX)

    companion object {
        const val PREF_NAME = "vela_menus"
        const val KEY_DISPLAYED = "displayedmenus"
        const val KEY_HIDDEN = "hiddenmenus"
        const val KEY_HIDDEN_CTX = "hiddenctxmenus"
        private const val KEY_CTX_VERSION = "ctxmenuversion"

        fun encodeIntArray(values: IntArray): String = values.joinToString(",")

        fun parseIntArray(raw: String): IntArray {
            if (raw.isEmpty()) return IntArray(0)
            val out = ArrayList<Int>()
            for (part in raw.split(',')) {
                val v = part.trim().toIntOrNull() ?: continue
                out.add(v)
            }
            return out.toIntArray()
        }
    }
}
