package com.vela.browser.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal fun legacyPrefs(app: Context, key: String) =
    app.getSharedPreferences(if (key == "records") "vela_downloads" else "vela_library", Context.MODE_PRIVATE)

// Old ids were millisecond timestamps. Two distinct rows can share the same timestamp.
private class LegacyIds {
    private val used = hashSetOf<Long>()
    fun take(value: Long): Long {
        var id = value
        while (!used.add(id)) id++
        return id
    }
}

internal fun migrateLegacy(app: Context, db: SQLiteDatabase) {
    for (key in listOf("bookmarks", "history", "records")) {
        val raw = legacyPrefs(app, key).getString(key, null) ?: continue
        try {
            when (key) {
                "bookmarks" -> db.migrateBookmarks(JSONObject(raw))
                "history" -> {
                    val entries = JSONArray(raw)
                    val ids = LegacyIds()
                    for (i in 0 until entries.length()) {
                        val o = entries.getJSONObject(i)
                        db.execSQL("INSERT OR IGNORE INTO history VALUES (?,?,?,?,?,?)",
                            arrayOf(ids.take(o.optLong("id")), o.optString("url"), o.optString("title"),
                                o.optLong("time"), o.optInt("visits", 1), -i))
                    }
                }
                "records" -> {
                    val records = JSONArray(raw)
                    val ids = LegacyIds()
                    for (i in records.length() - 1 downTo 0) {
                        val o = records.getJSONObject(i)
                        db.putDownload(DownloadRecord(
                            ids.take(o.optLong("id")), o.optLong("dmId", -1), o.optString("url"),
                            o.optString("fileName"), o.optString("mime"), o.optString("title"),
                            o.optString("ua"), o.optString("referer"), o.optString("localUri"),
                            o.optLong("totalSize"), o.optLong("time"), o.optInt("status"), o.optString("error")
                        ))
                    }
                }
            }
            db.execSQL("INSERT INTO migrated VALUES (?)", arrayOf(key))
        } catch (_: JSONException) {
            // Keep a damaged source for recovery, without blocking unrelated data.
            Log.w("VelaDatabase", "Invalid legacy JSON in $key")
        }
    }
}

private fun SQLiteDatabase.migrateBookmarks(root: JSONObject) {
    val items = root.optJSONArray("items") ?: JSONArray()
    val favorites = root.optJSONArray("favorites")
    val folders = root.optJSONArray("folders") ?: JSONArray()
    for (i in 0 until folders.length()) {
        val o = folders.getJSONObject(i)
        putFolder(BookmarkFolder(o.optString("id"), o.optString("name"), o.optString("parent"), o.optLong("created")))
    }
    for (favorite in listOf(false, true)) {
        val ids = LegacyIds()
        val rows = if (favorite) favorites ?: items else items
        for (i in rows.length() - 1 downTo 0) {
            val o = rows.getJSONObject(i)
            if (favorite && favorites == null && !o.optBoolean("favorite")) continue
            putBookmark(Bookmark(
                ids.take(o.optLong("id")), o.optString("title"), o.optString("url"),
                if (favorite) "root" else o.optString("folder", "root"), favorite,
                o.optLong("created"), o.optLong("updated"),
                if (favorite || o.isNull("offline")) null else o.getString("offline")
            ))
        }
    }
}
