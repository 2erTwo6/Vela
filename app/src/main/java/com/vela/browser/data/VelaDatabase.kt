package com.vela.browser.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import java.util.concurrent.Executors

/** One ordered queue per application. Only immutable values or copies cross the thread boundary. */
internal class VelaDatabase(private val app: Context) : SQLiteOpenHelper(app, "vela.db", null, 2) {
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE bookmarks (
            seq INTEGER PRIMARY KEY, id INTEGER NOT NULL, title TEXT, url TEXT, folder TEXT,
            favorite INTEGER NOT NULL, created INTEGER, updated INTEGER, offline TEXT,
            UNIQUE(favorite, id))""")
        db.execSQL("CREATE TABLE folders (id TEXT PRIMARY KEY, name TEXT, parent TEXT, created INTEGER)")
        db.execSQL("""CREATE TABLE history (
            id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL UNIQUE, title TEXT, time INTEGER,
            visits INTEGER, position INTEGER NOT NULL)""")
        db.execSQL("CREATE INDEX history_order ON history(position)")
        db.execSQL("""CREATE TABLE downloads (
            id INTEGER PRIMARY KEY, dmId INTEGER, url TEXT, fileName TEXT, mime TEXT, title TEXT,
            ua TEXT, referer TEXT, localUri TEXT, totalSize INTEGER, time INTEGER, status INTEGER, error TEXT,
            threads INTEGER NOT NULL DEFAULT 1)""")
        db.execSQL("CREATE TABLE migrated (key TEXT PRIMARY KEY)")
        migrateLegacy(app, db)
        db.execSQL("INSERT OR IGNORE INTO folders VALUES ('root','根目录','',?)", arrayOf(System.currentTimeMillis()))
    }

    override fun onOpen(db: SQLiteDatabase) {
        // SQLiteOpenHelper has committed onCreate, including the migration markers.
        db.rawQuery("SELECT key FROM migrated", null).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                val prefs = legacyPrefs(app, key)
                if (prefs.contains(key)) prefs.edit().remove(key).apply()
            }
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE downloads ADD COLUMN threads INTEGER NOT NULL DEFAULT 1")
    }

    private fun report(e: Exception) {
        Log.e("VelaDatabase", "Database operation failed: ${e.javaClass.simpleName}")
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, "无法读写本地数据库，请检查存储空间", Toast.LENGTH_LONG).show()
        }
    }

    fun write(block: SQLiteDatabase.() -> Unit) = worker.submit<Boolean> {
        try {
            writableDatabase.transaction(block)
            true
        } catch (e: Exception) {
            report(e)
            false
        }
    }

    // Exit cleanup must finish before Android can reclaim the process.
    fun clearHistory(): Boolean = write {
        delete("history", null, null)
        // An unreadable legacy history may have been kept for recovery.
        val prefs = legacyPrefs(app, "history")
        if (prefs.contains("history")) {
            check(prefs.edit().remove("history").commit())
        }
    }.get()

    private fun <T> rows(sql: String, decode: Cursor.() -> T) = worker.submit<MutableList<T>> {
        val result = mutableListOf<T>()
        try {
            writableDatabase.rawQuery(sql, null).use { c ->
                while (c.moveToNext()) result.add(c.decode())
            }
        } catch (e: Exception) {
            report(e)
        }
        result
    }

    fun bookmarks(favorite: Boolean) = rows(
        """SELECT id,title,url,folder,created,updated,offline FROM bookmarks
            WHERE favorite=${if (favorite) 1 else 0} ORDER BY seq DESC"""
    ) { Bookmark(getLong(0), getString(1), getString(2), getString(3), favorite, getLong(4), getLong(5), getString(6)) }

    fun folders() = rows("SELECT id,name,parent,created FROM folders ORDER BY rowid") {
        BookmarkFolder(getString(0), getString(1), getString(2), getLong(3))
    }

    fun downloads() = rows(
        """SELECT id,dmId,url,fileName,mime,title,ua,referer,localUri,totalSize,time,status,error,threads
            FROM downloads ORDER BY id DESC"""
    ) {
        DownloadRecord(getLong(0), getLong(1), getString(2), getString(3), getString(4), getString(5),
            getString(6), getString(7), getString(8), getLong(9), getLong(10), getInt(11), getString(12), getInt(13))
    }

    fun history() = rows("SELECT id,url,title,time,visits FROM history ORDER BY position DESC") {
        HistoryEntry(getLong(0), getString(1), getString(2), getLong(3), getInt(4))
    }

    // Publish imported rows to the UI only after the entire batch has committed.
    fun importRows(bookmarks: List<Bookmark>, history: List<HistoryEntry>) {
        worker.submit {
            writableDatabase.transaction {
                for (item in bookmarks) putBookmark(item)
                for (entry in history) {
                    execSQL("""INSERT OR IGNORE INTO history(url,title,time,visits,position)
                        VALUES (?,?,?,?,(SELECT COALESCE(MIN(position),0)-1 FROM history))""",
                        arrayOf<Any?>(entry.url, entry.title, entry.time, entry.visits))
                }
            }
        }.get()
    }

    fun visit(title: String, url: String, now: Long) = write {
        val previous = rawQuery("SELECT id,title,visits FROM history WHERE url=?", arrayOf(url)).use {
            if (it.moveToFirst()) HistoryEntry(it.getLong(0), url, it.getString(1), now, it.getInt(2)) else null
        }
        val entry = previous ?: HistoryEntry(0, url, title.ifBlank { url }, now, 0)
        if (title.isNotBlank() && title != url) entry.title = title
        entry.visits++
        execSQL("""INSERT OR REPLACE INTO history(id,url,title,time,visits,position)
            VALUES (?,?,?,?,?,(SELECT COALESCE(MAX(position),0)+1 FROM history))""",
            arrayOf<Any?>(previous?.id, url, entry.title, now, entry.visits))
        execSQL("""DELETE FROM history WHERE position <=
            (SELECT position FROM history ORDER BY position DESC LIMIT 1 OFFSET 500)""")
    }
}

internal fun SQLiteDatabase.transaction(block: SQLiteDatabase.() -> Unit) {
    beginTransaction()
    try {
        block()
        setTransactionSuccessful()
    } finally {
        endTransaction()
    }
}

internal fun SQLiteDatabase.putBookmark(b: Bookmark) {
    val favorite = if (b.favorite) 1 else 0
    execSQL("""INSERT OR REPLACE INTO bookmarks(seq,id,title,url,folder,favorite,created,updated,offline)
        VALUES ((SELECT seq FROM bookmarks WHERE favorite=? AND id=?),?,?,?,?,?,?,?,?)""",
        arrayOf<Any?>(favorite, b.id, b.id, b.title, b.url, b.folderId, favorite, b.created, b.updated, b.offlinePath))
}

internal fun SQLiteDatabase.putFolder(f: BookmarkFolder) {
    execSQL("INSERT OR REPLACE INTO folders(rowid,id,name,parent,created) VALUES ((SELECT rowid FROM folders WHERE id=?),?,?,?,?)",
        arrayOf<Any?>(f.id, f.id, f.name, f.parentId, f.created))
}

internal fun SQLiteDatabase.putDownload(r: DownloadRecord) {
    execSQL("INSERT INTO downloads VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        arrayOf<Any?>(r.id, r.dmId, r.url, r.fileName, r.mime, r.title, r.ua, r.referer, r.localUri,
            r.totalSize, r.time, r.status, r.error, r.threads))
}
