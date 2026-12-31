package com.vela.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.WebSettings
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vela.browser.data.Bookmark
import com.vela.browser.data.BookmarkFolder
import com.vela.browser.data.DownloadInfo
import com.vela.browser.data.DownloadRecord
import com.vela.browser.data.DownloadStore
import com.vela.browser.data.HistoryEntry
import com.vela.browser.data.Library
import com.vela.browser.data.UrlTools
import com.vela.browser.data.bytesText
import com.vela.browser.download.ThreadSelector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LibraryActivity : Activity() {
    private lateinit var library: Library
    private lateinit var downloads: DownloadStore
    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var listColumn: LinearLayout
    private lateinit var pagerHost: SwipePagerHost
    private lateinit var emptyView: TextView
    private var tabBar: LibraryTabBar? = null
    private var bottomBar: LinearLayout? = null
    private var downloadsMoreButton: View? = null
    private var pendingManualDownload: Pair<String, Int>? = null

    private var mode = "bookmarks"
    private var selectedTab = TAB_BOOKMARKS
    private var folderId: String? = null
    private var query = ""
    private var editing = false
    private val selectedIds = mutableSetOf<Long>()
    private var downloadSignature = ""
    private var downloadTickerRunning = false
    private val ui = Handler(Looper.getMainLooper())

    private data class DownloadDisplay(val detail: String, val short: String, val status: Int)

    override fun onCreate(savedInstanceState: Bundle?) {
        library = (application as VelaApp).library
        downloads = (application as VelaApp).downloads
        mode = intent.getStringExtra("mode") ?: "bookmarks"
        selectedTab = if (mode == "history") TAB_HISTORY else TAB_BOOKMARKS
                
        // current host before opening RecordContainerFragment.  Carry that query through.
        query = intent.getStringExtra("query")?.trim().orEmpty()
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
        applySystemBars()
        val pal = palette()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        setContentView(root)
        root.applyInsets(true)
        if (mode == "downloads") buildDownloadsPage() else buildTabbedPage()
        renderList()
        installAppBackHandler { handleBack() }
    }

    // =====================================================================================
    // Chrome
    // =====================================================================================

    private fun buildTabbedPage() {
        val bar = buildLibraryTabBar(
            labels = listOf("书签", "历史", "已保存页面"),
            selected = selectedTab,
            onSelect = { tab -> switchTab(tab) },
            onBack = { handleBack() }
        )
        tabBar = bar
        root.addView(bar.root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        pagerHost = SwipePagerHost(this) { direction -> onSwipePage(direction) }
        attachListHost()

        attachBottomBar()
    }

    private fun buildDownloadsPage() {
        val toolbar = buildAppToolbar("下载") { handleBack() }

        // once there are download records; the bottom bar carries 新建 / 编辑.
        val bar = toolbar.getChildAt(0) as LinearLayout
        val more = appIconButton(R.drawable.ic_more, "更多操作") { showDownloadsMenu() }
        bar.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)).apply { topMargin = dp(1); bottomMargin = dp(1) })
        downloadsMoreButton = more
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        pagerHost = SwipePagerHost(this, null)
        attachListHost()
        attachBottomBar()
    }

    private fun attachBottomBar() {
        val pal = palette()
        val bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bar)
        }
        bottomWrap.addView(View(this).apply { setBackgroundColor(pal.divider) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)))
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.bar)
        }
        bottomWrap.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BOTTOM_BAR_HEIGHT_DP)))
        root.addView(bottomWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun attachListHost() {
        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
        }
        listColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(24))
        }
        scroll.addView(listColumn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pagerHost.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        emptyView = appEmptyView().apply {
            visibility = View.GONE
            isClickable = false
            isFocusable = false
        }
        pagerHost.addView(emptyView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(pagerHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // =====================================================================================
    // State transitions
    // =====================================================================================

    private fun switchTab(tab: Int) {
        if (tab !in TAB_BOOKMARKS..TAB_SAVED || tab == selectedTab) return
        if (editing) {
            editing = false
            selectedIds.clear()
        }
        query = ""
        val direction = if (tab > selectedTab) 1 else -1
        selectedTab = tab
        tabBar?.select(tab)
        renderList()
        animateContent(direction)
    }

    private fun onSwipePage(direction: Int) {
        if (mode == "downloads" || editing) return
        val target = selectedTab + direction
        if (target in TAB_BOOKMARKS..TAB_SAVED) switchTab(target)
    }

    private fun animateContent(direction: Int) {
        if (direction == 0) return
        pagerHost.animate().cancel()
        pagerHost.alpha = 0.35f
        pagerHost.translationX = direction * dp(24).toFloat()
        pagerHost.animate().alpha(1f).translationX(0f).setDuration(150).start()
    }

    private fun handleBack() {
        if (editing) {
            exitEditing()
            return
        }
        if (mode != "downloads") {
            if (query.isNotBlank()) {
                query = ""
                renderList()
                return
            }
            if (selectedTab == TAB_BOOKMARKS && folderId != null) {
                folderId = null
                renderList()
                return
            }
        }
        finish()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    override fun onResume() {
        super.onResume()
        renderList(keepScroll = true)
        if (mode == "downloads") startDownloadTicker()
    }

    override fun onPause() {
        ui.removeCallbacksAndMessages(null)
        downloadTickerRunning = false
        super.onPause()
    }

    override fun onDestroy() {
        removeAppBackHandler()
        super.onDestroy()
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================

    private fun renderList(keepScroll: Boolean = false) {
        if (!::listColumn.isInitialized) return
        val scrollY = scroll.scrollY
        listColumn.removeAllViews()
        val hasContent = when {
            mode == "downloads" -> renderDownloads()
            selectedTab == TAB_HISTORY -> renderHistoryList()
            selectedTab == TAB_SAVED -> false
            else -> renderBookmarksList()
        }
        emptyView.visibility = if (hasContent) View.GONE else View.VISIBLE
        updateBottomBar()
        scroll.post { scroll.scrollTo(0, if (keepScroll) scrollY else 0) }
    }

    // ---------------- Bookmarks ----------------

    private fun scopeBookmarks(): List<Bookmark> {
        val fid = folderId
        if (fid == null) {
            // Root: bookmarks that live in root, plus orphans whose folder no longer exists.
            val known = library.folders.map { it.id }.toSet()
            return library.bookmarks.filter { it.folderId == "root" || it.folderId !in known }.sortedByDescending { it.updated }
        }
        return library.bookmarks.filter { it.folderId == fid }.sortedByDescending { it.updated }
    }

    private fun filteredBookmarks(): List<Bookmark> {
        val q = query.trim()
        if (q.isEmpty()) return scopeBookmarks()
        val base = if (folderId == null) library.bookmarks.toList() else library.bookmarks.filter { it.folderId == folderId }
        return base.filter {
            it.title.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true)
        }.sortedByDescending { it.updated }
    }

    private fun renderBookmarksList(): Boolean {
        val q = query.trim()
        if (q.isNotEmpty()) {
            listColumn.addView(libraryFilterRow(query) { query = ""; renderList() })
        }
        if (editing) {
            val items = scopeBookmarks()
            for (b in items) {
                listColumn.addView(bookmarkRow(
                    bookmark = b,
                    editing = true,
                    selected = selectedIds.contains(b.id),
                    onOpen = { toggleSelection(b.id) },
                    onLongPress = { toggleSelection(b.id) },
                    onMore = {}
                ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            return items.isNotEmpty()
        }

        val fid = folderId
        if (fid != null && library.folders.none { it.id == fid }) {
            folderId = null
            if (q.isEmpty()) return renderBookmarksList()
        }

        if (folderId != null && q.isEmpty()) {
            listColumn.addView(upFolderRow(library.folderName(folderId!!)) {
                folderId = null
                renderList()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        var folderRows = false
        if (folderId == null && q.isEmpty()) {
            for (folder in library.folders.filter { it.id != "root" }) {
                folderRows = true
                val count = library.bookmarks.count { it.folderId == folder.id }
                listColumn.addView(folderRow(
                    name = folder.name,
                    count = count,
                    onOpen = { enterFolder(folder.id) },
                    onMore = { showFolderOptions(folder) }
                ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        val items = filteredBookmarks()
        for (b in items) {
            listColumn.addView(bookmarkRow(
                bookmark = b,
                onOpen = { openUrl(b.url) },
                onLongPress = { showBookmarkOptions(b) },
                onMore = { showBookmarkOptions(b) }
            ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return items.isNotEmpty() || folderRows
    }

    private fun enterFolder(id: String) {
        folderId = id
        query = ""
        renderList()
    }

    private fun showBookmarkEditor(bookmark: Bookmark?) {
        val adding = bookmark == null
        showAppBookmarkDialog(
            library = library,
            bookmark = bookmark,
            initialTitle = bookmark?.title.orEmpty(),
            initialUrl = bookmark?.url ?: "https://",
            initialFolderId = bookmark?.folderId ?: (folderId ?: "root"),
            onSaved = { _, _ ->
                if (adding && query.isNotBlank()) query = ""
                renderList(keepScroll = !adding)
            },
            onDeleted = { deleted ->
                selectedIds.remove(deleted.id)
                renderList(keepScroll = true)
            }
        )
    }

    private fun showBookmarkOptions(bookmark: Bookmark) {
        val s = showSheet(bookmark.title.ifBlank { bookmark.url })
        val pal = s.pal
        val isFavorite = library.findFavorite(bookmark.url) != null
        addLibraryAction(s, R.drawable.ic_open_external, "打开") { openUrl(bookmark.url) }
        addLibraryAction(
            s,
            if (isFavorite) R.drawable.ic_star_outline else R.drawable.ic_star,
            if (isFavorite) "从主页收藏移除" else "添加到主页收藏"
        ) { toggleFavorite(bookmark) }
        addLibraryAction(s, R.drawable.ic_edit, "编辑") { showBookmarkEditor(bookmark) }
        addLibraryAction(s, R.drawable.ic_folder, "移动到文件夹", detail = library.folderName(bookmark.folderId)) {
            pickBookmarkFolder(bookmark)
        }
        addLibraryAction(s, R.drawable.ic_copy, "复制链接") { copyText(bookmark.url, "链接") }
        addLibraryAction(s, R.drawable.ic_delete, "删除书签", tint = pal.danger) { confirmDeleteBookmark(bookmark) }
    }

    private fun toggleFavorite(bookmark: Bookmark) {
        val existing = library.findFavorite(bookmark.url)
        if (existing != null) {
            library.removeFavorite(existing.id)
            toast("已从主页收藏移除")
        } else {
            library.addFavorite(bookmark.title, bookmark.url)
            toast("已添加到主页收藏")
        }
        renderList(keepScroll = true)
    }

    private fun pickBookmarkFolder(bookmark: Bookmark) {
        val folders = library.folders.toList()
        val current = folders.indexOfFirst { it.id == bookmark.folderId }.coerceAtLeast(0)
        pickSheet(
            title = "移动到文件夹",
            items = folders.map { folder ->
                folder.name to when {
                    folder.id == bookmark.folderId -> "当前"
                    folder.id == "root" -> "默认"
                    else -> null
                }
            },
            current = current
        ) { index ->
            val folder = folders.getOrNull(index) ?: return@pickSheet
            if (bookmark.folderId == folder.id) {
                toast("已在「${folder.name}」中")
            } else {
                bookmark.folderId = folder.id
                library.updateBookmark(bookmark)
                toast("已移动到「${folder.name}」")
                renderList(keepScroll = true)
            }
        }
    }

    private fun confirmDeleteBookmark(bookmark: Bookmark) {
        appAlert(
            title = "删除书签",
            message = "确定删除「${bookmark.title.ifBlank { bookmark.url }}」吗？",
            positive = "删除",
            negative = "取消",
            onPositive = {
                library.removeBookmark(bookmark.id)
                selectedIds.remove(bookmark.id)
                toast("已删除书签")
                renderList(keepScroll = true)
            }
        )
    }

    private fun showFolderOptions(folder: BookmarkFolder) {
        val s = showSheet(folder.name)
        addLibraryAction(s, R.drawable.ic_folder, "打开文件夹", detail = "${library.bookmarks.count { it.folderId == folder.id }} 个书签") {
            enterFolder(folder.id)
        }
        addLibraryAction(s, R.drawable.ic_edit, "重命名文件夹") { renameFolderDialog(folder) }
        addLibraryAction(s, R.drawable.ic_delete, "删除文件夹", detail = "其中的书签将移到根目录", tint = palette().danger) {
            confirmDeleteFolder(folder)
        }
    }

    private fun renameFolderDialog(folder: BookmarkFolder) {
        appInputDialog(
            title = "重命名文件夹",
            initial = folder.name,
            hint = "文件夹名称",
            positive = "保存",
            negative = "取消"
        ) { text ->
            if (text.isBlank()) {
                toast("请输入文件夹名称")
            } else {
                library.renameFolder(folder.id, text.trim())
                toast("已重命名")
                renderList()
            }
        }
    }

    private fun confirmDeleteFolder(folder: BookmarkFolder) {
        appAlert(
            title = "删除文件夹",
            message = "删除文件夹「${folder.name}」？其中的书签会保留在根目录。",
            positive = "删除",
            negative = "取消",
            onPositive = {
                library.deleteFolder(folder.id)
                if (folderId == folder.id) folderId = null
                toast("已删除文件夹")
                renderList()
            }
        )
    }

    // ---------------- History ----------------

    private fun filteredHistory(): List<HistoryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return library.history.toList()
        return library.history.filter {
            it.title.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true)
        }
    }

    private fun renderHistoryList(): Boolean {
        val q = query.trim()
        if (q.isNotEmpty()) {
            listColumn.addView(libraryFilterRow(query) { query = ""; renderList() })
        }
        val items = filteredHistory()
        for (h in items) {
            if (editing) {
                listColumn.addView(historyRow(
                    entry = h,
                    editing = true,
                    selected = selectedIds.contains(h.id),
                    onOpen = { toggleSelection(h.id) },
                    onLongPress = { toggleSelection(h.id) }
                ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else {
                listColumn.addView(historyRow(
                    entry = h,
                    onOpen = { openUrl(h.url) },
                    onLongPress = { showHistoryOptions(h) }
                ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        return items.isNotEmpty()
    }

    private fun showHistoryOptions(entry: HistoryEntry) {
        val s = showSheet(entry.title.ifBlank { UrlTools.displayName("", entry.url) })
        s.body.addView(TextView(this).apply {
            text = "${formatTime(entry.time)} · 访问 ${entry.visits} 次"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(s.pal.muted)
            includeFontPadding = false
            setPadding(dp(16), 0, dp(16), dp(8))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addLibraryAction(s, R.drawable.ic_open_external, "打开") { openUrl(entry.url) }
        addLibraryAction(s, R.drawable.ic_copy, "复制链接") { copyText(entry.url, "链接") }
        addLibraryAction(s, R.drawable.ic_delete, "删除记录", tint = s.pal.danger) {
            library.removeHistory(setOf(entry.id))
            selectedIds.remove(entry.id)
            toast("已删除记录")
            renderList(keepScroll = true)
        }
    }

    private fun confirmClearHistory() {
        appAlert(
            title = "清空历史",
            message = "确定清空全部浏览历史吗？",
            positive = "清空",
            negative = "取消",
            onPositive = {
                if (library.clearHistory()) toast("历史记录已清空")
                selectedIds.clear()
                renderList()
            }
        )
    }

    // ---------------- Bottom bar / edit mode ----------------

    private fun canEditCurrentTab(): Boolean = when (selectedTab) {
        TAB_HISTORY -> library.history.isNotEmpty()
        TAB_BOOKMARKS -> scopeBookmarks().isNotEmpty()
        else -> false
    }

    /** Whether the bottom-bar 编辑 action is available on the current page. */
    private fun canEditCurrent(): Boolean =
        if (mode == "downloads") downloads.records.isNotEmpty() else canEditCurrentTab()

    private fun selectableIds(): List<Long> {
        if (mode == "downloads") return downloads.records.map { it.id }
        return when (selectedTab) {
            TAB_HISTORY -> library.history.map { it.id }
            TAB_BOOKMARKS -> scopeBookmarks().map { it.id }
            else -> emptyList()
        }
    }

    private fun updateBottomBar() {
        val bar = bottomBar ?: return
        val pal = palette()
        val disabled = pal.libraryDisabledColor()
        bar.removeAllViews()
        val fill = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val spacer = LinearLayout.LayoutParams(0, 1, 1f)
        if (mode == "downloads") {
            // The empty downloads page has no toolbar overflow (see downloads.png).
            downloadsMoreButton?.visibility = if (downloads.records.isEmpty()) View.GONE else View.VISIBLE
        }
        if (editing) {
            // Shared multi-select bar: 全选/取消全选 · 完成 · 删除 (bookmarks, history, downloads).
            val ids = selectableIds()
            val allSelected = ids.isNotEmpty() && selectedIds.containsAll(ids)
            bar.addView(libraryBarButton(if (allSelected) "取消全选" else "全选", pal.text, enabled = ids.isNotEmpty()) {
                toggleSelectAll()
            }, fill)
            bar.addView(View(this), spacer)
            bar.addView(libraryBarButton("完成", pal.text, enabled = true) { exitEditing() }, fill)
            val hasSelection = selectedIds.isNotEmpty()
            bar.addView(libraryBarButton("删除", if (hasSelection) pal.danger else disabled, enabled = hasSelection) {
                confirmDeleteSelected()
            }, fill)
        } else if (mode == "downloads") {
            bar.addView(libraryBarButton("新建", pal.text, enabled = true) { promptNewDownload() }, fill)
            bar.addView(View(this), spacer)
            val canEdit = canEditCurrent()
            bar.addView(libraryBarButton("编辑", if (canEdit) pal.text else disabled, enabled = canEdit) { enterEditing() }, fill)
        } else {
            bar.addView(libraryBarButton("更多", pal.text, enabled = true) { showMoreMenu() }, fill)
            bar.addView(View(this), spacer)
            val canEdit = canEditCurrent()
            bar.addView(libraryBarButton("编辑", if (canEdit) pal.text else disabled, enabled = canEdit) { enterEditing() }, fill)
        }
    }

    private fun enterEditing() {
        if (editing || !canEditCurrent()) return
        editing = true
        selectedIds.clear()
        if (mode != "downloads") query = ""
        renderList(keepScroll = true)
    }

    private fun exitEditing() {
        if (!editing) return
        editing = false
        selectedIds.clear()
        renderList(keepScroll = true)
    }

    private fun toggleSelection(id: Long) {
        if (!editing) return
        if (selectedIds.contains(id)) selectedIds.remove(id) else selectedIds.add(id)
        renderList(keepScroll = true)
    }

    private fun toggleSelectAll() {
        val ids = selectableIds()
        if (ids.isNotEmpty() && selectedIds.containsAll(ids)) {
            selectedIds.clear()
        } else {
            selectedIds.clear()
            selectedIds.addAll(ids)
        }
        renderList(keepScroll = true)
    }

    private fun confirmDeleteSelected() {
        val ids = selectedIds.toSet()
        if (ids.isEmpty()) return
        if (mode == "downloads") {
            val recs = downloads.records.filter { it.id in ids }.toList()
            if (recs.isEmpty()) {
                editing = false
                selectedIds.clear()
                renderList(keepScroll = true)
                return
            }
            appAlert(
                title = "删除下载任务",
                message = "确定删除选中的 ${recs.size} 个下载任务及其文件吗？",
                positive = "删除",
                negative = "取消",
                onPositive = {
                    for (rec in recs) downloads.remove(rec)
                    editing = false
                    selectedIds.clear()
                    toast("已删除 ${recs.size} 个下载任务")
                    renderList(keepScroll = true)
                }
            )
            return
        }
        if (selectedTab == TAB_HISTORY) {
            appAlert(
                title = "删除历史记录",
                message = "确定删除选中的 ${ids.size} 条历史记录吗？",
                positive = "删除",
                negative = "取消",
                onPositive = {
                    library.removeHistory(ids)
                    editing = false
                    selectedIds.clear()
                    toast("已删除 ${ids.size} 条历史记录")
                    renderList(keepScroll = true)
                }
            )
        } else {
            appAlert(
                title = "删除书签",
                message = "确定删除选中的 ${ids.size} 个书签吗？",
                positive = "删除",
                negative = "取消",
                onPositive = {
                    library.removeBookmarks(ids)
                    editing = false
                    selectedIds.clear()
                    toast("已删除 ${ids.size} 个书签")
                    renderList(keepScroll = true)
                }
            )
        }
    }

    // ---------------- More menus ----------------

    private fun showMoreMenu() {
        when (selectedTab) {
            TAB_HISTORY -> showHistoryMoreMenu()
            TAB_SAVED -> showSavedMoreMenu()
            else -> showBookmarksMoreMenu()
        }
    }

    private fun showBookmarksMoreMenu() {
        val s = showSheet("书签")
        addLibraryAction(s, R.drawable.ic_add, "添加书签") { showBookmarkEditor(null) }
        addLibraryAction(s, R.drawable.ic_folder, "新建文件夹") { promptNewFolder() }
        addLibraryAction(s, R.drawable.ic_search, "搜索书签", detail = if (query.isNotBlank()) "当前：$query" else null) {
            promptSearch("搜索书签")
        }
        if (query.isNotBlank()) {
            addLibraryAction(s, R.drawable.ic_close, "清除搜索") {
                query = ""
                renderList()
            }
        }
        addLibraryAction(s, R.drawable.ic_download, "导入书签", detail = "从 HTML 书签文件导入") { pickBookmarkFile() }
        addLibraryAction(s, R.drawable.ic_save, "导出书签", detail = "保存为 HTML 到 下载/Vela") { exportBookmarks() }
        val fid = folderId
        if (fid != null) {
            val folder = library.folders.firstOrNull { it.id == fid }
            if (folder != null) {
                addLibraryAction(s, R.drawable.ic_edit, "重命名文件夹", detail = folder.name) { renameFolderDialog(folder) }
                addLibraryAction(s, R.drawable.ic_delete, "删除当前文件夹", tint = palette().danger) { confirmDeleteFolder(folder) }
            }
        }
    }

    private fun showHistoryMoreMenu() {
        if (library.history.isEmpty() && query.isBlank()) {
            toast("暂无历史记录")
            return
        }
        val s = showSheet("历史")
        addLibraryAction(s, R.drawable.ic_search, "搜索历史", detail = if (query.isNotBlank()) "当前：$query" else null) {
            promptSearch("搜索历史")
        }
        if (query.isNotBlank()) {
            addLibraryAction(s, R.drawable.ic_close, "清除搜索") {
                query = ""
                renderList()
            }
        }
        if (library.history.isNotEmpty()) {
            addLibraryAction(s, R.drawable.ic_delete, "清空历史", detail = "共 ${library.history.size} 条记录", tint = palette().danger) {
                confirmClearHistory()
            }
        }
    }

    private fun showSavedMoreMenu() {
        val s = showSheet("已保存页面")
        addLibraryAction(s, R.drawable.ic_download, "导入书签", detail = "从 HTML 书签文件导入") { pickBookmarkFile() }
        addLibraryAction(s, R.drawable.ic_save, "导出书签", detail = "保存为 HTML 到 下载/Vela") { exportBookmarks() }
    }

    private fun promptSearch(title: String) {
        appInputDialog(
            title = title,
            initial = query,
            hint = "输入关键词",
            positive = "搜索",
            negative = "取消"
        ) { text ->
            query = text.trim()
            renderList()
        }
    }

    private fun promptNewFolder() {
        appInputDialog(
            title = "新建文件夹",
            initial = "",
            hint = "文件夹名称",
            positive = "新建",
            negative = "取消"
        ) { text ->
            if (text.isBlank()) {
                toast("请输入文件夹名称")
            } else {
                library.addFolder(text.trim())
                folderId = null
                query = ""
                toast("已新建文件夹")
                renderList()
            }
        }
    }

    // ---------------- Import / export ----------------

    private fun exportBookmarks() {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val rec = downloads.saveBytes(
            "vela-bookmarks-$stamp.html",
            "text/html",
            library.exportBookmarksHtml().toByteArray(Charsets.UTF_8),
            "",
            "书签备份"
        )
        toast(if (rec != null) "书签已导出到 下载/Vela/${rec.fileName}" else "导出失败")
    }

    private fun pickBookmarkFile() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/html", "text/plain", "application/octet-stream"))
            }
            startActivityForResult(intent, REQ_IMPORT_BOOKMARKS)
        } catch (_: Exception) {
            toast("无法打开文件选择器")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT_BOOKMARKS || resultCode != RESULT_OK || data?.data == null) return
        try {
            val text = contentResolver.openInputStream(data.data!!)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return
            val count = library.importBookmarksHtml(text)
            if (count > 0) {
                toast("已导入 $count 个书签")
                query = ""
                renderList()
            } else {
                toast("导入失败：未识别到书签")
            }
        } catch (e: Exception) {
            toast("导入失败：${e.localizedMessage ?: ""}")
        }
    }

    // =====================================================================================
    // Downloads page
    // =====================================================================================

    private fun downloadDisplay(rec: DownloadRecord, info: DownloadInfo?): DownloadDisplay {
        val status = info?.status ?: rec.status
        val down = info?.downloaded ?: 0L
        val total = info?.total ?: -1L
        val size = when {
            total > 0 -> total
            down > 0 -> down
            else -> rec.totalSize
        }
        val time = formatTime(rec.time)
        val sizeTime = if (size > 0) "${size.bytesText()} · $time" else time
        return when (status) {
            DownloadInfo.STATUS_SUCCESSFUL -> DownloadDisplay(sizeTime, "已完成", DownloadInfo.STATUS_SUCCESSFUL)
            DownloadInfo.STATUS_RUNNING -> {
                val frac = if (total > 0) (down.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                val detail = if (total > 0) "${down.bytesText()} / ${total.bytesText()} · $time" else "${down.bytesText()} · $time"
                DownloadDisplay(detail, if (total > 0) "${(frac * 100).toInt()}%" else "下载中", DownloadInfo.STATUS_RUNNING)
            }
            DownloadInfo.STATUS_PENDING -> DownloadDisplay(sizeTime, "等待中", DownloadInfo.STATUS_PENDING)
            DownloadInfo.STATUS_PAUSED -> DownloadDisplay(if (down > 0) "${down.bytesText()} · $time" else sizeTime, "已暂停", DownloadInfo.STATUS_PAUSED)
            DownloadInfo.STATUS_FAILED -> {
                val reason = when (info?.reason) {
                    1006 -> "文件写入失败"
                    1001 -> "下载管理器不可用"
                    1004 -> "网络错误"
                    else -> ""
                }
                DownloadDisplay(listOfNotNull(time, reason.ifBlank { null }).joinToString(" · "), "失败", DownloadInfo.STATUS_FAILED)
            }
            else -> DownloadDisplay(sizeTime, "准备中", status)
        }
    }

    private fun statusColor(pal: Palette, status: Int): Int = when (status) {
        DownloadInfo.STATUS_RUNNING -> pal.accent
        DownloadInfo.STATUS_FAILED -> pal.danger
        else -> pal.muted
    }

    private fun renderDownloads(): Boolean {
        val pal = palette()
        for (rec in downloads.records.toList()) {
            val info = downloads.query(rec)
            val display = downloadDisplay(rec, info)
            if (editing) {
                listColumn.addView(downloadRow(
                    fileName = rec.fileName,
                    detail = display.detail,
                    statusText = display.short,
                    statusColor = statusColor(pal, display.status),
                    onOpen = { toggleSelection(rec.id) },
                    onLongPress = { toggleSelection(rec.id) },
                    onMore = {},
                    editing = true,
                    selected = selectedIds.contains(rec.id)
                ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else {
                listColumn.addView(downloadRow(
                    fileName = rec.fileName,
                    detail = display.detail,
                    statusText = display.short,
                    statusColor = statusColor(pal, display.status),
                    onOpen = { onDownloadClick(rec, display) },
                    onLongPress = { showDownloadOptions(rec, display) },
                    onMore = { showDownloadOptions(rec, display) }
                ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        downloadSignature = downloadsSignature()
        return downloads.records.isNotEmpty()
    }

    // ---------------- New download (bottom bar 新建) ----------------

    private fun promptNewDownload() {
        val threads = ThreadSelector(this)
        appInputDialog(
            title = "新建下载",
            initial = "",
            hint = "下载链接",
            extraView = threads,
            positive = "下载",
            negative = "取消"
        ) { text ->
            var url = text.trim()
            if (url.isEmpty()) {
                toast("请输入下载链接")
                return@appInputDialog
            }
            if (!url.contains("://")) url = "https://$url"
            if (!UrlTools.isHttp(url)) {
                toast("仅支持 HTTP/HTTPS 下载链接")
                return@appInputDialog
            }
            if (!downloads.hasStoragePermission(this)) {
                pendingManualDownload = url to threads.count
                requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_DOWNLOAD_STORAGE)
            } else {
                startManualDownload(url, threads.count)
            }
        }
    }

    private fun startManualDownload(url: String, threads: Int) {
        try {
            val name = DownloadStore.guessName(url, null, null)
            val ext = name.substringAfterLast('.', "").lowercase()
            val mime = if (ext.isNotBlank()) {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            } else "application/octet-stream"
            val ua = try { WebSettings.getDefaultUserAgent(this) } catch (_: Exception) { "" }
            val rec = downloads.enqueue(url, name, mime, ua, "", "", name, threads)
            if (rec != null) {
                AppToast.showDownload(this, "开始下载", rec.fileName) { scroll.smoothScrollTo(0, 0) }
                if (editing) {
                    editing = false
                    selectedIds.clear()
                }
                renderList(keepScroll = true)
                startDownloadTicker()
            }
        } catch (e: Exception) {
            toast("下载失败：${e.localizedMessage ?: "未知错误"}")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_DOWNLOAD_STORAGE) return
        val (url, threads) = pendingManualDownload ?: return
        pendingManualDownload = null
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startManualDownload(url, threads)
        } else {
            toast("需要存储权限才能下载")
        }
    }

    private fun onDownloadClick(rec: DownloadRecord, display: DownloadDisplay) {
        when (display.status) {
            DownloadInfo.STATUS_SUCCESSFUL -> downloads.open(rec, this)
            DownloadInfo.STATUS_FAILED -> appAlert(
                title = "重新下载",
                message = "重新下载「${rec.fileName}」吗？",
                positive = "重新下载",
                negative = "取消",
                onPositive = {
                    if (downloads.restart(rec) != null) toast("已重新开始下载")
                    renderList(keepScroll = true)
                    startDownloadTicker()
                }
            )
            DownloadInfo.STATUS_PAUSED -> AppToast.show(this, "下载已暂停：", fileName = rec.fileName)
            else -> AppToast.show(this, "正在下载：", fileName = rec.fileName)
        }
    }

    private fun showDownloadOptions(rec: DownloadRecord, display: DownloadDisplay) {
        val s = showSheet(rec.fileName)
        s.body.addView(TextView(this).apply {
            text = "${display.short} · ${display.detail}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(s.pal.muted)
            includeFontPadding = false
            setPadding(dp(16), 0, dp(16), dp(8))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addLibraryAction(s, R.drawable.ic_open_external, "打开") {
            if (display.status == DownloadInfo.STATUS_SUCCESSFUL) downloads.open(rec, this) else toast("文件尚未下载完成")
        }
        addLibraryAction(s, R.drawable.ic_refresh, "重新下载") {
            if (downloads.restart(rec) != null) toast("已重新开始下载")
            renderList(keepScroll = true)
            startDownloadTicker()
        }
        addLibraryAction(s, R.drawable.ic_copy, "复制下载链接") { copyText(rec.url, "下载链接") }
        addLibraryAction(s, R.drawable.ic_delete, "删除任务及文件", tint = s.pal.danger) { confirmRemoveDownload(rec) }
    }

    private fun confirmRemoveDownload(rec: DownloadRecord) {
        appAlert(
            title = "删除下载任务",
            message = "删除「${rec.fileName}」任务及已下载的文件吗？",
            positive = "删除",
            negative = "取消",
            onPositive = {
                downloads.remove(rec)
                toast("已删除下载任务")
                renderList(keepScroll = true)
            }
        )
    }

    private fun showDownloadsMenu() {
        val s = showSheet("下载")
        addLibraryAction(s, R.drawable.ic_refresh, "刷新列表") {
            renderList(keepScroll = true)
            startDownloadTicker()
        }
        if (downloads.records.isNotEmpty()) {
            addLibraryAction(s, R.drawable.ic_delete, "删除全部下载", detail = "同时删除已下载的文件", tint = s.pal.danger) {
                appAlert(
                    title = "删除全部下载",
                    message = "将删除全部下载任务及其文件，确定吗？",
                    positive = "删除",
                    negative = "取消",
                    onPositive = {
                        for (rec in downloads.records.toList()) downloads.remove(rec)
                        editing = false
                        selectedIds.clear()
                        toast("已删除全部下载")
                        renderList(keepScroll = true)
                    }
                )
            }
        }
    }

    private fun downloadsSignature(): String {
        val sb = StringBuilder()
        for (rec in downloads.records) {
            val info = downloads.query(rec)
            sb.append(rec.id).append(':').append(rec.dmId).append(':')
                .append(info?.status).append(':').append(info?.downloaded).append(':')
                .append(info?.total).append(':').append(info?.reason).append(':')
                .append(rec.totalSize).append(':').append(rec.status).append(';')
        }
        return sb.toString()
    }

    private fun startDownloadTicker() {
        if (mode != "downloads" || downloadTickerRunning || isFinishing) return
        downloadTickerRunning = true
        val tick = object : Runnable {
            override fun run() {
                downloadTickerRunning = false
                if (isFinishing || mode != "downloads") return
                var anyRunning = false
                for (rec in downloads.records.toList()) {
                    val status = downloads.query(rec)?.status ?: 0
                    if (status == DownloadInfo.STATUS_RUNNING || status == DownloadInfo.STATUS_PENDING) anyRunning = true
                }
                if (downloadsSignature() != downloadSignature) renderList(keepScroll = true)
                if (anyRunning) {
                    downloadTickerRunning = true
                    ui.postDelayed(this, 1200)
                }
            }
        }
        ui.postDelayed(tick, 900)
    }

    // =====================================================================================
    // Shared helpers
    // =====================================================================================

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            })
        } catch (_: Exception) {
            toast("无法打开链接")
        }
    }

    private fun copyText(text: String, label: String) {
        try {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
            toast("已复制$label")
        } catch (_: Exception) {
            toast("复制失败")
        }
    }

    private fun formatTime(ms: Long): String {
        val now = System.currentTimeMillis()
        val diff = now - ms
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        val today = java.util.Calendar.getInstance()
        val sameDay = cal.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)
        val yesterday = today.clone() as java.util.Calendar
        yesterday.add(java.util.Calendar.DAY_OF_YEAR, -1)
        val isYesterday = cal.get(java.util.Calendar.YEAR) == yesterday.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == yesterday.get(java.util.Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> "今天 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
            isYesterday -> "昨天 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
            diff < 365L * 24 * 3600 * 1000 -> SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
            else -> SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ms))
        }
    }

    companion object {
        private const val TAB_BOOKMARKS = 0
        private const val TAB_HISTORY = 1
        private const val TAB_SAVED = 2
        private const val BOTTOM_BAR_HEIGHT_DP = 48
        private const val REQ_IMPORT_BOOKMARKS = 501
        private const val REQ_DOWNLOAD_STORAGE = 502
    }
}
