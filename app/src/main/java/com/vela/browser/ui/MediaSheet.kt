package com.vela.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import com.vela.browser.*
import com.vela.browser.data.UrlTools
import com.vela.browser.data.bytesText
import com.vela.browser.tabs.MediaItem
import com.vela.browser.tabs.MediaKind

private fun MediaItem.name() = Uri.parse(url).lastPathSegment?.takeIf { it.isNotBlank() } ?: kind.label

private fun MediaItem.info() = buildList {
    if (format.isNotEmpty()) add(format)
    if (width > 0 && height > 0) add("${width}×$height")
    if (seconds > 0) add("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}")
    if (bytes > 0) add(bytes.bytesText())
}.joinToString(" · ")

internal fun MainActivity.showMediaSheet() {
    privacyPolicy.dismissSiteInfo()
    val tab = current ?: return
    val page = tab.page
    if (page == null || tab.isHome || tab.isErrorPage || tab.readerMode || tab.internalPage) {
        toast("请先打开网页")
        return
    }
    val media = page.media
    val sheet = showSheet()
    val pal = sheet.pal
    val thumbnails = MediaThumbnails(page)
    fun valid() = media === page.media && tab.page === page && current === tab
    fun copy(text: String) {
        when {
            text.isEmpty() -> toast("暂无可复制的地址")
            text.length > 240000 -> toast("地址过多，请逐条复制")
            else -> {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("资源地址", text))
                toast("已复制资源地址")
            }
        }
    }
    fun download(item: MediaItem) {
        if (valid()) onDownloadRequest(tab, item.url, tab.effectiveUa(tab.url), null, null,
            item.bytes.takeIf { it > 0 } ?: -1)
    }
    fun details(item: MediaItem) {
        val title = if (item.manifest) "视频播放清单" else item.kind.label
        pickSheet(title, listOf(
            "复制地址" to item.url,
            "在新标签页打开" to null,
            (if (item.manifest) "下载播放清单" else "下载资源") to
                (if (item.manifest) "仅保存清单文件，不合并视频分段" else item.info())
        )) { action ->
            when (action) {
                0 -> copy(item.url)
                1 -> { sheet.dismiss(); newTab(item.url, tab.incognito || prefs.incognito) }
                2 -> download(item)
            }
        }
    }

    val header = object : LinearLayout(this) {
        private var startY = 0f
        var onSwipe: (Boolean) -> Unit = {}
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = event.rawY
                MotionEvent.ACTION_UP -> {
                    val delta = startY - event.rawY
                    if (kotlin.math.abs(delta) > dp(32)) onSwipe(delta > 0) else performClick()
                }
            }
            return true
        }
        override fun performClick(): Boolean = super.performClick()
    }.apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(6), dp(4), 0)
    }
    sheet.body.addView(header)
    val filters = LinearLayout(this)
    sheet.body.addView(filters)
    val grid = GridView(this).apply {
        setPadding(dp(12), dp(6), dp(12), dp(6))
        horizontalSpacing = dp(6)
        verticalSpacing = dp(6)
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
    }
    val empty = TextView(this).apply {
        gravity = Gravity.CENTER
        setTextColor(pal.muted)
    }
    val panel = FrameLayout(this).apply {
        addView(grid)
        addView(empty)
    }
    grid.emptyView = empty
    val screenHeight = resources.displayMetrics.heightPixels
    sheet.body.addView(panel, LinearLayout.LayoutParams(MATCH_PARENT, minOf(dp(360), screenHeight / 2)))
    val toggle = textButton("", pal.muted) {}.apply { gravity = Gravity.CENTER }
    sheet.body.addView(toggle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    header.addView(TextView(this).apply {
        text = "资源嗅探"
        textSize = 17f
        setTextColor(pal.text)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    var expanded = false
    val expand = textButton("展开", pal.muted) {}
    fun resize(full: Boolean) {
        expanded = full
        expand.text = if (full) "收起" else "展开"
        panel.layoutParams = panel.layoutParams.apply {
            this.height = if (full) maxOf(screenHeight / 2, screenHeight * 9 / 10 - dp(156)) else minOf(dp(360), screenHeight / 2)
        }
    }
    expand.setOnClickListener { resize(!expanded) }
    header.addView(expand)
    header.onSwipe = ::resize
    header.setOnClickListener { resize(!expanded) }
    header.addView(textButton("重新捕获", pal.accent) {
        if (valid()) {
            page.restartCapture()
            sheet.dismiss()
            toast("已清空，请播放目标视频或加载新图片")
        }
    })

    var selected: MediaKind? = null
    var displayed = MediaKind.VIDEO
    var showAll = false
    var visible = emptyList<MediaItem>()
    val adapter = object : BaseAdapter() {
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = MediaKind.entries.size
        override fun getItemViewType(position: Int) = getItem(position).kind.ordinal
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = getItem(position)
            if (item.kind == MediaKind.IMAGE) {
                val tile = convertView as? ImageTile ?: ImageTile(this@showMediaSheet)
                tile.bind(item, thumbnails)
                return tile
            }
            val actions = LinearLayout(this@showMediaSheet)
            actions.addView(textButton("复制", pal.accent) { copy(item.url) })
            actions.addView(textButton(if (item.manifest) "清单" else "下载", pal.accent) {
                if (item.manifest) details(item) else download(item)
            })
            return LinearLayout(this@showMediaSheet).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg(if (item.playing) pal.accentSoft else pal.surface2, dp(14))
                foreground = ripple()
                setPadding(dp(12), dp(10), dp(2), dp(3))
                addView(TextView(context).apply {
                    text = when {
                        item.playing -> "▶ 正在播放  ·  ${item.name()}"
                        item.manifest -> "播放清单  ·  ${item.name()}"
                        else -> item.name()
                    }
                    setTextColor(if (item.playing) pal.accent else pal.text)
                    textSize = 15f
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                })
                addView(TextView(context).apply {
                    text = item.info()
                    visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                    setTextColor(pal.muted)
                    textSize = 13f
                })
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply {
                        text = UrlTools.rawHost(item.url)
                        setTextColor(pal.muted)
                        textSize = 12f
                        setSingleLine()
                        ellipsize = TextUtils.TruncateAt.MIDDLE
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(actions)
                })
                setOnClickListener { details(item) }
            }
        }
    }
    grid.adapter = adapter
    grid.setOnItemClickListener { _, _, position, _ -> details(adapter.getItem(position)) }

    fun render() {
        if (!valid()) {
            sheet.dismiss()
            return
        }
        val groups = MediaKind.entries.associateWith { media.snapshot(it) }
        val kind = selected ?: groups.entries.firstOrNull { it.value.isNotEmpty() }?.key ?: MediaKind.VIDEO
        displayed = kind
        val all = groups.getValue(kind)
        MediaKind.entries.forEachIndexed { i, category ->
            (filters.getChildAt(i) as TextView).apply {
                text = getString(R.string.media_count, category.label, groups.getValue(category).size)
                setTextColor(if (kind == category) pal.accent else pal.muted)
                background = if (kind == category) roundBg(pal.accentSoft, dp(18)) else null
                isSelected = kind == category
            }
        }
        val hidden = all.count { it.secondary }
        val label = if (kind == MediaKind.VIDEO) "分片" else "小图"
        toggle.visibility = if (hidden > 0) View.VISIBLE else View.GONE
        toggle.text = if (showAll) "收起$label ($hidden)" else "显示$label ($hidden)"
        visible = if (showAll) all else all.filterNot { it.secondary }
        empty.text = when {
            hidden > 0 -> "仅发现$label，可在下方展开"
            kind == MediaKind.VIDEO -> "暂未发现视频，试试播放后再查看"
            else -> "暂未发现图片"
        }
        grid.numColumns = if (kind == MediaKind.VIDEO) 1 else 3
        adapter.notifyDataSetChanged()
    }
    toggle.setOnClickListener { showAll = !showAll; render() }
    for (kind in MediaKind.entries) {
        filters.addView(textButton(kind.label, pal.text) {
            selected = kind
            showAll = false
            render()
            grid.setSelection(0)
        }.apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }
    filters.addView(textButton("复制本类", pal.accent) {
        copy(media.snapshot(displayed).joinToString("\n") { it.url })
    })

    val update = { render() }
    page.onMediaChanged = update
    val refresh = object : Runnable {
        override fun run() {
            if (!valid()) return sheet.dismiss()
            page.scanMedia()
            grid.postDelayed(this, 2000)
        }
    }
    sheet.dialog.setOnDismissListener {
        grid.removeCallbacks(refresh)
        thumbnails.close()
        if (page.onMediaChanged === update) page.onMediaChanged = null
    }
    render()
    refresh.run()
}

private class ImageTile(context: android.content.Context) : LinearLayout(context) {
    private val pal = context.palette()
    private val fallback = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(pal.muted)
        textSize = 12f
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
    }
    private val preview = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private val caption = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(pal.text)
        textSize = 11f
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
    }

    init {
        orientation = VERTICAL
        background = context.roundBg(pal.surface2, context.dp(10))
        clipToOutline = true
        foreground = context.ripple()
        addView(FrameLayout(context).apply {
            addView(fallback)
            addView(preview)
        }, LayoutParams(MATCH_PARENT, context.dp(100)))
        addView(caption, LayoutParams(MATCH_PARENT, context.dp(26)))
    }

    fun bind(item: MediaItem, thumbnails: MediaThumbnails) {
        fallback.text = listOf(item.name(), UrlTools.rawHost(item.url)).joinToString("\n")
        caption.text = item.info().ifEmpty { item.name() }
        fallback.visibility = View.VISIBLE
        thumbnails.bind(preview, item) { fallback.visibility = View.GONE }
    }
}
