package com.vela.browser

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.Bookmark
import com.vela.browser.data.BookmarkFolder
import com.vela.browser.data.Library
import com.vela.browser.data.UrlTools

private data class FolderNode(
    val folder: BookmarkFolder,
    val depth: Int,
    val expanded: Boolean,
    val hasChildren: Boolean
)

internal fun android.app.Activity.showAppBookmarkDialog(
    library: Library,
    bookmark: Bookmark? = null,
    initialTitle: String = bookmark?.title.orEmpty(),
    initialUrl: String = bookmark?.url ?: "https://",
    initialFolderId: String? = bookmark?.folderId,
    onSaved: (Bookmark, Boolean) -> Unit = { _, _ -> },
    onDeleted: (Bookmark) -> Unit = {}
): Dialog {
    val pal = palette()
    val (dialog, root, _) = buildAppDialog()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

    var selectedFolderId = initialFolderId?.takeIf { id -> library.folders.any { it.id == id } } ?: "root"
    var showingFolders = false
    var searchActive = false
    var folderQuery = ""
    var folderTreeInitialized = false
    var newFolderBarGeneration = 0
    val expandedFolders = mutableSetOf<String>()
    lateinit var selectFolder: (BookmarkFolder) -> Unit
    lateinit var hideNewFolderBar: () -> Unit
    lateinit var showFormPage: (Boolean) -> Unit

    fun folderTitle(id: String): String {
        if (id == "root") return "根目录"
        return library.folders.firstOrNull { it.id == id }?.name?.ifBlank { "根目录" } ?: "根目录"
    }

    val pageHost = FrameLayout(this)
    root.addView(pageHost, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))

    // ------------------------------------------------------------------ page 1: form
    val formPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    pageHost.addView(formPage, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))

    formPage.addView(TextView(this).apply {
        text = if (bookmark == null) "添加书签" else "编辑书签"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(pal.text)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(16), dp(6), dp(16), dp(6))
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    fun makeField(hintText: String, initial: String, uri: Boolean, ime: Int): Pair<HorizontalScrollView, EditText> {
        val edit = EditText(this).apply {
            hint = hintText
            setHintTextColor(pal.muted)
            setTextColor(pal.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            inputType = if (uri) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            else InputType.TYPE_CLASS_TEXT
            imeOptions = ime
            background = null
            setPadding(0, 0, 0, 0)
            includeFontPadding = true
            setText(initial)
            setSelection(text.length)
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            setBackgroundResource(R.drawable.ui_underline)
            setPadding(dp(16), dp(8), dp(16), dp(12))
            addView(edit, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        return scroller to edit
    }

    val (titleScroller, titleEdit) = makeField("标题", initialTitle, uri = false, ime = EditorInfo.IME_ACTION_NEXT)
    val (urlScroller, urlEdit) = makeField("地址", initialUrl, uri = true, ime = EditorInfo.IME_ACTION_DONE)
    formPage.addView(titleScroller, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(16) })
    formPage.addView(urlScroller, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(16) })

    val folderText = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(pal.accent)
        setHintTextColor(pal.muted)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.ui_underline)
        setPadding(dp(16), dp(8), dp(16), dp(12))
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
    }
    fun updateFolderLabel() { folderText.text = folderTitle(selectedFolderId) }
    updateFolderLabel()
    formPage.addView(folderText, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(16) })

    val favoriteBox = CheckBox(this).apply {
        text = "添加到主页收藏"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(pal.muted)
        buttonTintList = ColorStateList.valueOf(pal.accent)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        isChecked = false
    }
    formPage.addView(favoriteBox, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply {
        leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(12)
    })

    fun rejectField(edit: EditText) {
        edit.requestFocus()
        edit.setSelection(edit.text.length)
        edit.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        } catch (_: Exception) { }
    }

    fun normalizeUrl(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return ""
        if (s.startsWith("http://", true) || s.startsWith("https://", true)) {
            return if (UrlTools.isHttp(s)) s else ""
        }
        if (s.contains("://")) return ""
        val local = Regex("^(localhost|127\\.|192\\.168\\.|10\\.)", RegexOption.IGNORE_CASE).containsMatchIn(s)
        val candidate = (if (local) "http://" else "https://") + s
        return if (UrlTools.isHttp(candidate)) candidate else ""
    }

    fun submit() {
        val title = titleEdit.text.toString().trim()
        if (title.isEmpty()) { rejectField(titleEdit); return }
        val rawUrl = urlEdit.text.toString().trim()
        if (rawUrl.isEmpty()) { rejectField(urlEdit); return }
        val url = normalizeUrl(rawUrl)
        if (url.isEmpty()) { rejectField(urlEdit); return }
        val addFavorite = favoriteBox.isChecked
        val saved: Bookmark
        if (bookmark == null) {
            saved = library.addBookmark(title, url, selectedFolderId, addFavorite)
        } else {
            val duplicate = library.findBookmark(url)
            if (duplicate != null && duplicate.id != bookmark.id) {
                duplicate.title = title
                duplicate.folderId = selectedFolderId
                library.updateBookmark(duplicate)
                library.removeBookmark(bookmark.id)
                saved = duplicate
            } else {
                bookmark.title = title
                bookmark.url = url
                bookmark.folderId = selectedFolderId
                library.updateBookmark(bookmark)
                saved = bookmark
            }
            if (addFavorite) library.addFavorite(title, url)
        }
        dialog.dismiss()
        toast("已添加书签")
        onSaved(saved, addFavorite)
    }

    fun deleteBookmark() {
        val target = bookmark ?: return
        library.removeBookmark(target.id)
        dialog.dismiss()
        toast("\"${target.title.ifBlank { target.url }}\" 已删除")
        onDeleted(target)
    }

    val buttonRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    fun dialogButton(label: String, color: Int, action: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(color)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        isSingleLine = true
        minHeight = dp(56)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        isClickable = true
        isFocusable = true
        foreground = ripple(false)
        setOnClickListener { action() }
    }
    val deleteButton = dialogButton("删除", pal.muted) { deleteBookmark() }
    deleteButton.visibility = if (bookmark == null) View.GONE else View.VISIBLE
    buttonRow.addView(deleteButton, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))
    buttonRow.addView(Space(this), LinearLayout.LayoutParams(0, dp(1), 1f))
    buttonRow.addView(dialogButton("取消", pal.accent) { dialog.dismiss() },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    buttonRow.addView(dialogButton("确定", pal.accent) { submit() },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    formPage.addView(buttonRow, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(4) })

    // ------------------------------------------------------------------ page 2: folders
    val folderPage = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
    }
    pageHost.addView(folderPage, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))

    lateinit var folderTitleView: TextView
    lateinit var folderSearchEdit: EditText
    lateinit var searchButton: ImageView
    lateinit var addButton: ImageView
    lateinit var newFolderBar: LinearLayout
    lateinit var newFolderEdit: EditText
    lateinit var folderScroll: ScrollView
    lateinit var folderList: LinearLayout
    lateinit var emptyFolderView: TextView

    val folderTopBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        setPadding(0, dp(6), 0, 0)
    }
    val backButton = ImageView(this).apply {
        setImageResource(R.drawable.ic_ui_nav_back)
        setColorFilter(pal.text)
        setPadding(dp(13), dp(13), dp(13), dp(13))
        scaleType = ImageView.ScaleType.FIT_CENTER
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        contentDescription = "向上导航"
    }
    folderTopBar.addView(backButton, LinearLayout.LayoutParams(dp(54), dp(48)))

    val titleHost = FrameLayout(this)
    folderTitleView = TextView(this).apply {
        text = "选择文件夹"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(pal.text)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
    }
    titleHost.addView(folderTitleView, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
    ))
    folderSearchEdit = EditText(this).apply {
        hint = "搜索"
        setHintTextColor(pal.muted)
        setTextColor(pal.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
        background = null
        setPadding(0, 0, dp(4), 0)
        visibility = View.GONE
    }
    titleHost.addView(folderSearchEdit, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
    ))
    folderTopBar.addView(titleHost, LinearLayout.LayoutParams(0, dp(48), 1f))

    searchButton = ImageView(this).apply {
        setImageResource(R.drawable.ic_ui_search_plain)
        setColorFilter(pal.text)
        setPadding(dp(13), dp(13), dp(13), dp(13))
        scaleType = ImageView.ScaleType.FIT_CENTER
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        contentDescription = "搜索"
    }
    folderTopBar.addView(searchButton, LinearLayout.LayoutParams(dp(54), dp(48)))
    addButton = ImageView(this).apply {
        setImageResource(R.drawable.ic_ui_add_plain)
        setColorFilter(pal.text)
        setPadding(dp(13), dp(13), dp(13), dp(13))
        scaleType = ImageView.ScaleType.FIT_CENTER
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
        contentDescription = "新建"
    }
    folderTopBar.addView(addButton, LinearLayout.LayoutParams(dp(54), dp(48)))
    folderPage.addView(folderTopBar, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))

    newFolderBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }
    newFolderBar.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_ui_folder_add)
        setColorFilter(pal.muted)
        setPadding(dp(13), dp(13), dp(13), dp(13))
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = "新建文件夹"
    }, LinearLayout.LayoutParams(dp(54), dp(48)))
    newFolderEdit = EditText(this).apply {
        hint = "新建"
        setHintTextColor(pal.muted)
        setTextColor(pal.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
        background = null
        setPadding(dp(4), dp(8), dp(4), dp(8))
    }
    newFolderBar.addView(newFolderEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        topMargin = dp(4); bottomMargin = dp(4)
    })
    val newFolderOk = TextView(this).apply {
        text = "确定"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(pal.accent)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minWidth = dp(54)
        minHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        foreground = ripple(false)
        isClickable = true
        isFocusable = true
    }
    newFolderBar.addView(newFolderOk, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))
    folderPage.addView(newFolderBar, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))

    folderList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    folderScroll = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        visibility = View.GONE
        addView(folderList, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }
    folderPage.addView(folderScroll, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))
    emptyFolderView = TextView(this).apply {
        text = "空空如也…"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(pal.muted)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(16), dp(16), dp(16))
        visibility = View.GONE
    }
    folderPage.addView(emptyFolderView, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ))

    fun folderNodes(): List<FolderNode> {
        val out = mutableListOf<FolderNode>()
        if (folderQuery.isNotEmpty()) {
            for (f in library.folders) {
                val title = folderTitle(f.id)
                if (title.contains(folderQuery, true) || f.id.contains(folderQuery, true)) {
                    out.add(FolderNode(f, 0, false, false))
                }
            }
            return out
        }
        val byParent = library.folders.groupBy { it.parentId }
        val seen = hashSetOf<String>()
        fun walk(f: BookmarkFolder, depth: Int) {
            if (!seen.add(f.id)) return
            val kids = byParent[f.id].orEmpty().filter { it.id != f.id }
            val open = expandedFolders.contains(f.id)
            out.add(FolderNode(f, depth, open, kids.isNotEmpty()))
            if (kids.isNotEmpty() && open) for (k in kids) walk(k, depth + 1)
        }
        val validIds = library.folders.map { it.id }.toSet()
        val roots = library.folders.filter { it.id == "root" || it.parentId.isEmpty() || it.parentId !in validIds }
        for (r in roots) walk(r, 0)
        for (f in library.folders) if (!seen.contains(f.id)) walk(f, 0)
        return out
    }

    fun updateFolderRows() {
        folderList.removeAllViews()
        val nodes = folderNodes()
        emptyFolderView.visibility = if (nodes.isEmpty()) View.VISIBLE else View.GONE
        folderScroll.visibility = if (nodes.isEmpty()) View.GONE else View.VISIBLE
        if (nodes.isEmpty()) {
            folderScroll.layoutParams = folderScroll.layoutParams.apply { height = 0 }
            return
        }
        val rowHeight = dp(50)
        val maxListHeight = minOf(dp(360), (resources.displayMetrics.heightPixels * 0.52f).toInt())
        val listHeight = minOf(nodes.size * rowHeight, maxListHeight)
        folderScroll.layoutParams = folderScroll.layoutParams.apply { height = listHeight }
        for (node in nodes) {
            val f = node.folder
            val name = folderTitle(f.id)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = rowHeight
                isClickable = true
                isFocusable = true
                setPadding(dp(minOf(9, node.depth) * 16 + 3), 0, dp(16), 0)
                background = if (f.id == selectedFolderId) ColorDrawable(0x30808080) else ripple(false)
                setOnClickListener { selectFolder(f) }
            }
            val expandIcon = ImageView(this).apply {
                setImageResource(if (node.expanded) R.drawable.ic_ui_folder_open else R.drawable.ic_ui_folder_closed)
                setColorFilter(pal.text)
                setPadding(dp(13), 0, dp(13), 0)
                scaleType = ImageView.ScaleType.FIT_CENTER
                isClickable = true
                isFocusable = true
                foreground = ripple(false)
                contentDescription = if (node.expanded) "收起$name" else "展开$name"
                setOnClickListener {
                    if (node.hasChildren) {
                        if (!expandedFolders.add(f.id)) expandedFolders.remove(f.id)
                        updateFolderRows()
                    }
                }
            }
            row.addView(expandIcon, LinearLayout.LayoutParams(dp(48), rowHeight))
            row.addView(TextView(this).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.text)
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(12), 0, dp(12))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            folderList.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
    }

    fun showKeyboard(view: View) {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        } catch (_: Exception) { }
    }

    fun createFolder() {
        val name = newFolderEdit.text.toString().trim()
        if (name.isEmpty()) { rejectField(newFolderEdit); return }
        val newFolder = library.addFolder(name, selectedFolderId)
        expandedFolders.add(selectedFolderId)
        expandedFolders.add(newFolder.id)
        selectedFolderId = newFolder.id
        updateFolderLabel()
        newFolderEdit.setText("")
        hideNewFolderBar()
        showFormPage(true)
    }

    hideNewFolderBar = {
        val generation = ++newFolderBarGeneration
        addButton.animate().cancel()
        addButton.animate().rotation(if (searchActive) 45f else 0f).setDuration(80L).start()
        newFolderEdit.hideKeyboard()
        newFolderEdit.clearFocus()
        newFolderBar.animate().cancel()
        newFolderBar.animate().alpha(0f).setDuration(100L).withEndAction {
            if (generation == newFolderBarGeneration) {
                newFolderBar.visibility = View.GONE
                newFolderBar.alpha = 1f
            }
        }.start()
    }

    fun showNewFolderBar() {
        if (searchActive) return
        newFolderBarGeneration++
        newFolderEdit.setText("")
        newFolderBar.animate().cancel()
        newFolderBar.visibility = View.VISIBLE
        newFolderBar.alpha = 0f
        newFolderBar.animate().alpha(1f).setDuration(100L).start()
        addButton.animate().cancel()
        addButton.animate().rotation(45f).setDuration(80L).start()
        newFolderEdit.requestFocus()
        newFolderEdit.post { showKeyboard(newFolderEdit) }
    }

    fun enterSearchMode() {
        if (searchActive) return
        if (newFolderBar.visibility == View.VISIBLE) hideNewFolderBar()
        searchActive = true
        folderTitleView.visibility = View.GONE
        searchButton.visibility = View.GONE
        folderSearchEdit.visibility = View.VISIBLE
        folderSearchEdit.requestFocus()
        folderSearchEdit.post { showKeyboard(folderSearchEdit) }
        addButton.animate().cancel()
        addButton.animate().rotation(45f).setDuration(80L).start()
        folderQuery = ""
        updateFolderRows()
    }

    fun exitSearchMode() {
        if (!searchActive) return
        searchActive = false
        folderSearchEdit.setText("")
        folderQuery = ""
        folderSearchEdit.visibility = View.GONE
        folderTitleView.visibility = View.VISIBLE
        searchButton.visibility = View.VISIBLE
        folderSearchEdit.hideKeyboard()
        folderSearchEdit.clearFocus()
        addButton.animate().cancel()
        addButton.animate().rotation(0f).setDuration(80L).start()
        updateFolderRows()
    }

    selectFolder = { folder ->
        selectedFolderId = folder.id
        updateFolderLabel()
        if (searchActive) exitSearchMode()
        showFormPage(true)
    }

    fun showFolderPage(animate: Boolean) {
        if (showingFolders) return
        showingFolders = true
        if (!folderTreeInitialized) {
            folderTreeInitialized = true
            expandedFolders.addAll(library.folders.map { it.id })
        }
        folderQuery = ""
        folderSearchEdit.setText("")
        updateFolderRows()
        val w = pageHost.width
        formPage.animate().cancel()
        folderPage.animate().cancel()
        if (!animate || w <= 0) {
            formPage.visibility = View.GONE
            formPage.translationX = 0f
            formPage.alpha = 1f
            folderPage.visibility = View.VISIBLE
            folderPage.translationX = 0f
            folderPage.alpha = 1f
            return
        }
        val dec = DecelerateInterpolator()
        folderPage.visibility = View.VISIBLE
        folderPage.translationX = w.toFloat()
        folderPage.alpha = 1f
        folderPage.animate().translationX(0f).setDuration(240L).setInterpolator(dec).start()
        formPage.animate().translationX(-w * 0.25f).alpha(0f).setDuration(180L).setInterpolator(dec)
            .withEndAction {
                if (showingFolders) formPage.visibility = View.GONE
                formPage.translationX = 0f
                formPage.alpha = 1f
            }.start()
    }

    showFormPage = form@{ animate ->
        if (!showingFolders) return@form
        showingFolders = false
        if (searchActive) exitSearchMode()
        if (newFolderBar.visibility == View.VISIBLE) hideNewFolderBar()
        val w = pageHost.width
        formPage.animate().cancel()
        folderPage.animate().cancel()
        formPage.visibility = View.VISIBLE
        if (!animate || w <= 0) {
            formPage.translationX = 0f
            formPage.alpha = 1f
            folderPage.visibility = View.GONE
            folderPage.translationX = 0f
            folderPage.alpha = 1f
            return@form
        }
        val dec = DecelerateInterpolator()
        formPage.translationX = -w * 0.25f
        formPage.alpha = 0f
        formPage.animate().translationX(0f).alpha(1f).setDuration(240L).setInterpolator(dec).start()
        folderPage.animate().translationX(w * 0.25f).alpha(0f).setDuration(180L).setInterpolator(dec)
            .withEndAction {
                if (!showingFolders) folderPage.visibility = View.GONE
                folderPage.translationX = 0f
                folderPage.alpha = 1f
            }.start()
    }

    // Listeners, attached after all state/lambdas exist.
    titleEdit.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_NEXT) { urlEdit.requestFocus(); true } else false
    }
    urlEdit.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
            submit(); true
        } else false
    }
    newFolderEdit.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
            createFolder(); true
        } else false
    }
    newFolderOk.setOnClickListener { createFolder() }
    folderSearchEdit.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            folderQuery = s?.toString()?.trim().orEmpty()
            updateFolderRows()
        }
    })
    folderText.setOnClickListener { showFolderPage(animate = true) }
    backButton.setOnClickListener {
        if (newFolderBar.visibility == View.VISIBLE) {
            hideNewFolderBar()
        } else if (searchActive) {
            exitSearchMode()
        } else {
            showFormPage(true)
        }
    }
    searchButton.setOnClickListener { enterSearchMode() }
    addButton.setOnClickListener {
        if (searchActive) {
            exitSearchMode()
        } else if (newFolderBar.visibility == View.VISIBLE) {
            hideNewFolderBar()
        } else {
            showNewFolderBar()
        }
    }
    dialog.setOnKeyListener { _, keyCode, event ->
        if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && showingFolders) {
            if (newFolderBar.visibility == View.VISIBLE) {
                hideNewFolderBar()
            } else if (searchActive) {
                exitSearchMode()
            } else {
                showFormPage(true)
            }
            true
        } else false
    }
    dialog.setOnDismissListener {
        titleEdit.clearFocus()
        urlEdit.clearFocus()
        newFolderEdit.clearFocus()
        folderSearchEdit.clearFocus()
        hideKeyboard()
    }
    return dialog
}
