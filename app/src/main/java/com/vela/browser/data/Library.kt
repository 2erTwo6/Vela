package com.vela.browser.data

import android.content.Context
import android.content.SharedPreferences
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject

/** Bookmarks, folders, independent homepage favorites, history and session tab snapshots. */
class Library internal constructor(context: Context, private val db: VelaDatabase) {
    private val tabSp: SharedPreferences = context.applicationContext.getSharedPreferences("vela_tabs", Context.MODE_PRIVATE)
    private val initialFavorites = db.bookmarks(true)
    private val savedFavorites by lazy { initialFavorites.get() }
    private val savedBookmarks by lazy { db.bookmarks(false).get() }
    private val savedFolders by lazy { db.folders().get() }
    val bookmarks: List<Bookmark> get() = savedBookmarks
    val homeFavorites: List<Bookmark> get() = savedFavorites
    val folders: List<BookmarkFolder> get() = savedFolders

    private fun save(b: Bookmark) {
        val snapshot = b.copy()
        db.write { putBookmark(snapshot) }
    }

    private fun save(f: BookmarkFolder) {
        val snapshot = f.copy()
        db.write { putFolder(snapshot) }
    }

    private fun newBookmarkId(): Long {
        var m = System.currentTimeMillis()
        for (b in bookmarks) if (b.id >= m) m = b.id + 1
        for (b in homeFavorites) if (b.id >= m) m = b.id + 1
        for (f in folders) if (f.created >= m) m = f.created + 1
        while (folders.any { it.id == "f$m" }) m++
        return m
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
            savedBookmarks.add(0, b)
            result = b
        }
        // The dialog's "添加到主页收藏" checkbox: saving a bookmark never removes an existing
        // favorite; it only adds/updates one.  Favorites live in homeFavorites, not in bookmarks.
        if (favorite) addFavorite(title.ifBlank { result.title }, url)
        save(result)
        return result
    }

    fun updateBookmark(b: Bookmark) {
        b.updated = System.currentTimeMillis()
        save(b)
    }

    fun removeBookmark(id: Long) = removeBookmarks(setOf(id))

    fun removeBookmarks(ids: Set<Long>) {
        savedBookmarks.removeAll { it.id in ids }
        db.write {
            for (id in ids) delete("bookmarks", "favorite=0 AND id=?", arrayOf(id.toString()))
        }
    }

    fun addFavorite(title: String, url: String): Bookmark {
        val existing = findFavorite(url)
        if (existing != null) {
            if (title.isNotBlank()) existing.title = title
            existing.updated = System.currentTimeMillis()
            save(existing)
            return existing
        }
        val now = System.currentTimeMillis()
        val fav = Bookmark(
            newBookmarkId(), title.ifBlank { UrlTools.displayName("", url) }.ifBlank { url },
            url, "root", true, now, now
        )
        savedFavorites.add(0, fav)
        save(fav)
        return fav
    }

    fun updateFavorite(fav: Bookmark) {
        fav.folderId = "root"
        fav.favorite = true
        fav.updated = System.currentTimeMillis()
        save(fav)
    }

    fun removeFavorite(id: Long) {
        savedFavorites.removeAll { it.id == id }
        db.write { delete("bookmarks", "favorite=1 AND id=?", arrayOf(id.toString())) }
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
        savedFolders.add(f)
        save(f)
        return f
    }

    fun renameFolder(id: String, name: String) {
        folders.firstOrNull { it.id == id }?.let { it.name = name.trim().ifEmpty { it.name }; save(it) }
    }

    fun deleteFolder(id: String) {
        if (id == "root") return
        savedFolders.removeAll { it.id == id }
        for (b in bookmarks) if (b.folderId == id) b.folderId = "root"
        for (f in folders) if (f.parentId == id) f.parentId = "root"
        db.write {
            delete("folders", "id=?", arrayOf(id))
            execSQL("UPDATE bookmarks SET folder='root' WHERE favorite=0 AND folder=?", arrayOf(id))
            execSQL("UPDATE folders SET parent='root' WHERE parent=?", arrayOf(id))
        }
    }

    // Visits go straight to SQLite. Only history screens and exports need the full list.
    private var historySnapshot: List<HistoryEntry>? = null
    val history: List<HistoryEntry>
        get() = historySnapshot ?: db.history().get().also { historySnapshot = it }

    fun addHistory(title: String, url: String) {
        if (!UrlTools.isHttp(url)) return
        db.visit(title, url, System.currentTimeMillis())
        historySnapshot = null
    }

    fun removeHistory(ids: Set<Long>) {
        db.write {
            for (id in ids) delete("history", "id=?", arrayOf(id.toString()))
        }
        historySnapshot = historySnapshot?.filterNot { it.id in ids }
    }

    fun clearHistory(): Boolean {
        if (!db.clearHistory()) return false
        historySnapshot = emptyList()
        return true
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

    fun importBackup(root: JSONObject): Pair<Int, Int> {
        val items = root.optJSONArray("bookmarks") ?: JSONArray()
        val favorites = root.optJSONArray("favorites")
        val visits = root.optJSONArray("history") ?: JSONArray()
        val now = System.currentTimeMillis()
        var id = newBookmarkId()
        val known = bookmarks.mapTo(hashSetOf()) { it.url }
        val current = homeFavorites.associateBy { it.url }
        val added = mutableListOf<Bookmark>()
        val changed = linkedMapOf<String, Bookmark>()
        val imported = mutableListOf<HistoryEntry>()

        fun collect(item: JSONObject, favorite: Boolean) {
            val url = item.optString("url")
            if (!UrlTools.isHttp(url)) return
            val title = item.optString("title").ifBlank { url }
            val existing = changed[url] ?: current[url]
            if (favorite && existing != null) {
                if (existing.title != title) changed[url] = existing.copy(title = title, updated = now)
            } else if (favorite || known.add(url)) {
                val b = Bookmark(id++, title, url, "root", favorite, item.optLong("created", now), now)
                if (favorite) changed[url] = b else added.add(b)
            }
        }
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            collect(item, false)
            if (favorites == null && item.optBoolean("favorite")) collect(item, true)
        }
        if (favorites != null) {
            for (i in 0 until favorites.length()) collect(favorites.getJSONObject(i), true)
        }
        if (visits.length() > 0) {
            val seen = history.mapTo(hashSetOf()) { it.url }
            for (i in 0 until visits.length()) {
                val item = visits.getJSONObject(i)
                val url = item.optString("url")
                if (UrlTools.isHttp(url) && seen.add(url)) {
                    imported.add(HistoryEntry(url = url, title = item.optString("title").ifBlank { url },
                        time = item.optLong("time", now)))
                }
            }
        }

        db.importRows(added + changed.values, imported)
        savedBookmarks.addAll(0, added.asReversed())
        for ((url, item) in changed) {
            val existing = current[url]
            if (existing == null) savedFavorites.add(0, item)
            else {
                existing.title = item.title
                existing.updated = item.updated
            }
        }
        if (imported.isNotEmpty()) historySnapshot = null
        return (added.size + changed.size) to imported.size
    }

    fun importBookmarksHtml(html: String): Int {
        val known = bookmarks.mapTo(hashSetOf()) { it.url }
        var id = newBookmarkId()
        val added = mutableListOf<Bookmark>()
        val regex = Regex("(?i)<a\\s+[^>]*href\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)</a>")
        for (m in regex.findAll(html)) {
            val url = unescapeHtml(m.groupValues[1]).trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val title = Html.fromHtml(m.groupValues[2], Html.FROM_HTML_MODE_LEGACY).toString().trim()
            if (known.add(url)) {
                val now = System.currentTimeMillis()
                added.add(Bookmark(id++, title.ifBlank { url }, url, "root", false, now, now))
            }
        }
        if (added.isNotEmpty()) {
            db.importRows(added, emptyList())
            savedBookmarks.addAll(0, added.asReversed())
        }
        return added.size
    }

    private fun escapeHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun unescapeHtml(s: String): String = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")

    // ---------------- tabs ----------------
    fun saveTabs(tabs: List<TabSnapshot>) {
        try {
            val a = JSONArray()
            for (t in tabs) {
                a.put(JSONObject().put("url", t.url).put("title", t.title)
                    .put("selected", t.selected).put("lastActive", t.lastActive)
                    .put("stateFile", t.stateFile).put("home", t.url.isEmpty()))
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
                if (url.isNotBlank() || o.optBoolean("home")) {
                    out.add(TabSnapshot(url, o.optString("title"), o.optBoolean("selected"),
                        o.optLong("lastActive"), o.optString("stateFile")))
                }
            }
        } catch (_: Exception) { }
        return out
    }

    fun clearTabs() {
        tabSp.edit().remove("tabs").apply()
    }
}
