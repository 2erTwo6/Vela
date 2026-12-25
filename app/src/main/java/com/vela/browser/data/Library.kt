package com.vela.browser.data

import android.content.Context
import android.content.SharedPreferences
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject

/** Bookmarks, folders, independent homepage favorites, history and session tab snapshots. */
class Library(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("vela_library", Context.MODE_PRIVATE)
    private val tabSp: SharedPreferences = context.applicationContext.getSharedPreferences("vela_tabs", Context.MODE_PRIVATE)

    val bookmarks: MutableList<Bookmark> = mutableListOf()

    val homeFavorites: MutableList<Bookmark> = mutableListOf()
    val folders: MutableList<BookmarkFolder> = mutableListOf()
    val history: MutableList<HistoryEntry> = mutableListOf()

    init {
        loadBookmarks()
        loadHistory()
        if (folders.isEmpty()) {
            folders.add(BookmarkFolder("root", "根目录", "", System.currentTimeMillis()))
            saveBookmarks()
        }
                
        // first-run empty states). Do not seed demo bookmarks/favorites: they made Vela's
        // fresh install show a populated bookmark list and a local favourite row in the URL
                
    }

    private fun loadBookmarks() {
        var migrateLegacyFavorites = false
        try {
            val root = JSONObject(sp.getString("bookmarks", "{}") ?: "{}")
            val bs = root.optJSONArray("items") ?: JSONArray()
            val favs = root.optJSONArray("favorites")
            for (i in 0 until bs.length()) {
                val o = bs.getJSONObject(i)
                val legacyFavorite = o.optBoolean("favorite", false)
                bookmarks.add(Bookmark(
                    o.optLong("id"), o.optString("title"), o.optString("url"),
                    o.optString("folder", "root"), false,
                    o.optLong("created"), o.optLong("updated"),
                    if (o.has("offline") && !o.isNull("offline")) o.optString("offline") else null
                ))
                if (favs == null && legacyFavorite) {
                    // Versions before the split stored favorites as Bookmark.favorite.  Preserve
                    // each of those as a favorite while leaving the bookmark itself intact.
                    homeFavorites.add(Bookmark(
                        o.optLong("id"), o.optString("title"), o.optString("url"),
                        "root", true, o.optLong("created"), o.optLong("updated"), null
                    ))
                    migrateLegacyFavorites = true
                }
            }
            if (favs != null) {
                for (i in 0 until favs.length()) {
                    val o = favs.getJSONObject(i)
                    homeFavorites.add(Bookmark(
                        o.optLong("id"), o.optString("title"), o.optString("url"),
                        "root", true, o.optLong("created"), o.optLong("updated"), null
                    ))
                }
            }
            val fs = root.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until fs.length()) {
                val o = fs.getJSONObject(i)
                folders.add(BookmarkFolder(o.optString("id"), o.optString("name"), o.optString("parent"), o.optLong("created")))
            }
        } catch (_: Exception) { }
        if (migrateLegacyFavorites) saveBookmarks()
    }

    private fun newBookmarkId(): Long {
        var m = System.currentTimeMillis()
        for (b in bookmarks) if (b.id >= m) m = b.id + 1
        for (b in homeFavorites) if (b.id >= m) m = b.id + 1
        for (f in folders) if (f.created > m) m = f.created
        return m
    }

    fun saveBookmarks() {
        try {
            val root = JSONObject()
            val bs = JSONArray()
            for (b in bookmarks) {
                val o = JSONObject()
                o.put("id", b.id); o.put("title", b.title); o.put("url", b.url)
                o.put("folder", b.folderId); o.put("favorite", false)
                o.put("created", b.created); o.put("updated", b.updated)
                if (b.offlinePath != null) o.put("offline", b.offlinePath)
                bs.put(o)
            }
            val favs = JSONArray()
            for (b in homeFavorites) {
                val o = JSONObject()
                o.put("id", b.id); o.put("title", b.title); o.put("url", b.url)
                o.put("folder", "root"); o.put("favorite", true)
                o.put("created", b.created); o.put("updated", b.updated)
                favs.put(o)
            }
            val fs = JSONArray()
            for (f in folders) {
                val o = JSONObject()
                o.put("id", f.id); o.put("name", f.name); o.put("parent", f.parentId); o.put("created", f.created)
                fs.put(o)
            }
            root.put("items", bs); root.put("favorites", favs); root.put("folders", fs)
            sp.edit().putString("bookmarks", root.toString()).apply()
        } catch (_: Exception) { }
    }

    private fun loadHistory() {
        try {
            val a = JSONArray(sp.getString("history", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                history.add(HistoryEntry(o.optLong("id"), o.optString("url"), o.optString("title"), o.optLong("time"), o.optInt("visits", 1)))
            }
        } catch (_: Exception) { }
    }

    fun saveHistory() {
        try {
            val a = JSONArray()
            for (h in history) {
                val o = JSONObject()
                o.put("id", h.id); o.put("url", h.url); o.put("title", h.title); o.put("time", h.time); o.put("visits", h.visits)
                a.put(o)
            }
            sp.edit().putString("history", a.toString()).apply()
        } catch (_: Exception) { }
    }

    // ---------------- bookmarks ----------------
    fun findBookmark(url: String): Bookmark? = bookmarks.firstOrNull { it.url == url }
    fun findFavorite(url: String): Bookmark? = homeFavorites.firstOrNull { it.url == url }

    fun addBookmark(title: String, url: String, folderId: String = "root", favorite: Boolean = false): Bookmark {
        val existing = findBookmark(url)
        val result: Bookmark
        if (existing != null) {
            if (title.isNotBlank()) existing.title = title
            if (folderId != "root") existing.folderId = folderId
            existing.updated = System.currentTimeMillis()
            result = existing
        } else {
            val b = Bookmark(newBookmarkId(), title.ifBlank { UrlTools.displayName("", url) }, url, folderId, false,
                System.currentTimeMillis(), System.currentTimeMillis())
            bookmarks.add(0, b)
            result = b
        }
        // The dialog's "添加到主页收藏" checkbox: saving a bookmark never removes an existing
        // favorite; it only adds/updates one.  Favorites live in homeFavorites, not in bookmarks.
        if (favorite) addFavorite(title.ifBlank { result.title }, url)
        saveBookmarks()
        return result
    }

    fun updateBookmark(b: Bookmark) {
        b.updated = System.currentTimeMillis()
        saveBookmarks()
    }

    fun removeBookmark(id: Long) {
        bookmarks.removeAll { it.id == id }
        saveBookmarks()
    }

    fun addFavorite(title: String, url: String): Bookmark {
        val existing = findFavorite(url)
        if (existing != null) {
            if (title.isNotBlank()) existing.title = title
            existing.updated = System.currentTimeMillis()
            saveBookmarks()
            return existing
        }
        val now = System.currentTimeMillis()
        val fav = Bookmark(
            newBookmarkId(), title.ifBlank { UrlTools.displayName("", url) }.ifBlank { url },
            url, "root", true, now, now
        )
        homeFavorites.add(0, fav)
        saveBookmarks()
        return fav
    }

    fun updateFavorite(fav: Bookmark) {
        fav.folderId = "root"
        fav.favorite = true
        fav.updated = System.currentTimeMillis()
        saveBookmarks()
    }

    fun removeFavorite(id: Long) {
        homeFavorites.removeAll { it.id == id }
        saveBookmarks()
    }

    fun removeFavoriteByUrl(url: String) {
        val existing = findFavorite(url) ?: return
        removeFavorite(existing.id)
    }

    /** Toggles only the homepage favorite; bookmarks are untouched. */
    fun toggleFavorite(title: String, url: String): Boolean {
        val existing = findFavorite(url)
        if (existing != null) {
            removeFavorite(existing.id)
            return false
        }
        addFavorite(title, url)
        return true
    }

    fun favorites(): List<Bookmark> = homeFavorites.sortedByDescending { it.updated }

    fun folderName(id: String): String = folders.firstOrNull { it.id == id }?.name ?: "根目录"

    fun addFolder(name: String, parentId: String = "root"): BookmarkFolder {
        val f = BookmarkFolder("f" + newBookmarkId(), name.trim().ifEmpty { "新建文件夹" }, parentId, System.currentTimeMillis())
        folders.add(f)
        saveBookmarks()
        return f
    }

    fun renameFolder(id: String, name: String) {
        folders.firstOrNull { it.id == id }?.let { it.name = name.trim().ifEmpty { it.name }; saveBookmarks() }
    }

    fun deleteFolder(id: String) {
        if (id == "root") return
        folders.removeAll { it.id == id }
        for (b in bookmarks) if (b.folderId == id) b.folderId = "root"
        for (f in folders) if (f.parentId == id) f.parentId = "root"
        saveBookmarks()
    }

    // ---------------- history ----------------
    fun addHistory(title: String, url: String) {
        if (!UrlTools.isHttp(url)) return
        val now = System.currentTimeMillis()
        val existing = history.firstOrNull { it.url == url }
        if (existing != null) {
            existing.time = now
            if (title.isNotBlank() && title != url) existing.title = title
            existing.visits += 1
            history.remove(existing)
            history.add(0, existing)
        } else {
            history.add(0, HistoryEntry(now, url, title.ifBlank { url }, now, 1))
        }
        while (history.size > 500) history.removeAt(history.lastIndex)
        saveHistory()
    }

    fun removeHistory(id: Long) {
        history.removeAll { it.id == id }
        saveHistory()
    }

    fun clearHistory() {
        history.clear()
        saveHistory()
    }

    // ---------------- import / export ----------------
    fun exportBookmarksHtml(): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        for (b in bookmarks.sortedByDescending { it.created }) {
            val add = if (b.created > 0) " ADD_DATE=\"${b.created / 1000}\"" else ""
            sb.append("    <DT><A HREF=\"").append(escapeHtml(b.url)).append("\"").append(add).append(">")
                .append(escapeHtml(b.title)).append("</A>\n")
        }
        sb.append("</DL><p>\n")
        return sb.toString()
    }

    fun importBookmarksHtml(html: String): Int {
        var count = 0
        val regex = Regex("(?i)<a\\s+[^>]*href\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)</a>")
        for (m in regex.findAll(html)) {
            val url = unescapeHtml(m.groupValues[1]).trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val title = Html.fromHtml(m.groupValues[2], Html.FROM_HTML_MODE_LEGACY).toString().trim()
            if (findBookmark(url) == null) {
                bookmarks.add(0, Bookmark(newBookmarkId(), title.ifBlank { url }, url, "root", false,
                    System.currentTimeMillis(), System.currentTimeMillis()))
                count++
            }
        }
        saveBookmarks()
        return count
    }

    private fun escapeHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun unescapeHtml(s: String): String = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")

    // ---------------- tabs ----------------
    fun saveTabs(tabs: List<TabSnapshot>) {
        try {
            val a = JSONArray()
            for (t in tabs) {
                val o = JSONObject(); o.put("url", t.url); o.put("title", t.title); a.put(o)
            }
            tabSp.edit().putString("tabs", a.toString()).apply()
        } catch (_: Exception) { }
    }

    fun loadTabs(): List<TabSnapshot> {
        val out = mutableListOf<TabSnapshot>()
        try {
            val a = JSONArray(tabSp.getString("tabs", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val url = o.optString("url")
                if (url.isNotBlank()) out.add(TabSnapshot(url, o.optString("title")))
            }
        } catch (_: Exception) { }
        return out
    }

    fun clearTabs() {
        tabSp.edit().remove("tabs").apply()
    }
}
