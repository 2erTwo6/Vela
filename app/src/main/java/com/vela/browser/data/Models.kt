package com.vela.browser.data

data class Bookmark(
    var id: Long = 0,
    var title: String = "",
    var url: String = "",
    var folderId: String = "root",
    var favorite: Boolean = false,
    var created: Long = 0,
    var updated: Long = 0,
    var offlinePath: String? = null
)

data class BookmarkFolder(
    var id: String = "root",
    var name: String = "根目录",
    var parentId: String = "",
    var created: Long = 0
)

data class HistoryEntry(
    var id: Long = 0,
    var url: String = "",
    var title: String = "",
    var time: Long = 0,
    var visits: Int = 1
)

/** Userscript with parsed metadata. */
data class ScriptEntry(
    var id: Long = 0,
    var name: String = "未命名脚本",
    var namespace: String = "",
    var version: String = "",
    var description: String = "",
    var author: String = "",
    var match: MutableList<String> = mutableListOf(),
    var excludeMatch: MutableList<String> = mutableListOf(),
    var include: MutableList<String> = mutableListOf(),
    var exclude: MutableList<String> = mutableListOf(),
    var runAt: String = "document-end",
    var requires: MutableList<String> = mutableListOf(),
    var grants: MutableList<String> = mutableListOf(),
    var noFrames: Boolean = false,
    var code: String = "",
    var enabled: Boolean = true,
    var created: Long = 0,
    var updated: Long = 0
) {
    val identity: String get() = namespace.ifBlank { name }
}

/** A download task tracked by Vela. dmId < 0 means an app-managed task (parallel HTTP, blob or data). */
data class DownloadRecord(
    var id: Long = 0,
    var dmId: Long = -1,
    var url: String = "",
    var fileName: String = "",
    var mime: String = "",
    var title: String = "",
    var ua: String = "",
    var referer: String = "",
    var localUri: String = "",
    var totalSize: Long = 0,
    var time: Long = 0,
    var status: Int = 0,          // mirrors DownloadManager status for app tasks; -1 unknown
    var error: String = "",
    val threads: Int = 1
)

/** Per-site override of global browser settings. null = inherit. */
data class SiteProfile(
    var desktop: Boolean? = null,
    var uaPreset: Int? = null,
    var ua: String? = null,
    var js: Boolean? = null,
    var images: Boolean? = null,
    var night: Int? = null,       // 0 off, 1 on
    var adblock: Boolean? = null,
    var textZoom: Int? = null,
    var readerConfirm: Boolean? = null
) {
    fun isEmpty(): Boolean = desktop == null && uaPreset == null && ua == null && js == null &&
            images == null && night == null && adblock == null && textZoom == null && readerConfirm == null
}

/** A tab snapshot persisted for session restore. */
data class TabSnapshot(
    val url: String = "",
    val title: String = "",
    val selected: Boolean = false,
    val lastActive: Long = 0,
    val stateFile: String = ""
)
