package com.vela.browser.tabs

import android.util.AtomicFile
import com.vela.browser.data.Library
import com.vela.browser.data.TabSnapshot
import com.vela.browser.data.UrlTools
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID

/** The index stays small. A tab's state file is opened only when that tab is selected. */
class TabSessionStore(private val library: Library, root: File) {
    private val directory = File(root, "tab-states")
    private val filename = Regex("[a-f0-9-]{36}")
    private var previous = library.loadTabs()

    fun loadSnapshots() = previous.filter { it.url.isEmpty() || UrlTools.isHttp(it.url) }

    fun persist(tabs: List<BrowserTab>, current: BrowserTab?, incognitoSession: Boolean) {
        if (incognitoSession) return
        val records = tabs.filter { !it.incognito && (it.isHome || UrlTools.isHttp(it.url)) }
            .map { it.snapshot(this, it === current) }
        if (records == previous) return
        library.saveTabs(records)
        val retained = records.mapTo(hashSetOf()) { it.stateFile }
        previous.forEach {
            if (it.stateFile !in retained && filename.matches(it.stateFile)) {
                AtomicFile(File(directory, it.stateFile)).delete()
            }
        }
        previous = records
    }

    internal fun write(old: String, history: SavedHistory): String? {
        val name = old.takeIf(filename::matches) ?: UUID.randomUUID().toString()
        val file = AtomicFile(File(directory, name))
        return try {
            directory.mkdirs()
            val stream = file.startWrite()
            try {
                val out = DataOutputStream(stream.buffered())
                out.writeInt(1)
                out.writeInt(history.index)
                out.writeInt(history.entries.size)
                for (entry in history.entries) {
                    val bytes = entry.capture()
                    out.writeUTF(entry.url)
                    out.writeUTF(entry.title)
                    out.writeLong(entry.visited)
                    out.writeInt(entry.x)
                    out.writeInt(entry.y)
                    out.writeInt(bytes?.size ?: 0)
                    if (bytes != null) out.write(bytes)
                }
                out.flush()
                file.finishWrite(stream)
                name
            } catch (e: Exception) {
                file.failWrite(stream)
                null
            }
        } catch (_: Exception) { null }
    }

    internal fun read(snapshot: TabSnapshot): SavedHistory? {
        if (!filename.matches(snapshot.stateFile)) return null
        return try {
            val file = AtomicFile(File(directory, snapshot.stateFile))
            DataInputStream(file.openRead().buffered()).use { input ->
                require(input.readInt() == 1)
                val index = input.readInt()
                val count = input.readInt()
                require(count in 1..10 && index in 0 until count)
                val entries = List(count) {
                    val url = input.readUTF()
                    val title = input.readUTF()
                    val visited = input.readLong()
                    val x = input.readInt()
                    val y = input.readInt()
                    val size = input.readInt()
                    require(size in 0..input.available())
                    val state = if (size == 0) null else ByteArray(size).also(input::readFully)
                    HistoryEntry(url, title, visited, x, y, state)
                }
                require(entries[index].url == snapshot.url)
                SavedHistory(index, entries)
            }
        } catch (_: Exception) { null }
    }
}
