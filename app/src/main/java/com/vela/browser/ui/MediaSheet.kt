package com.vela.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.vela.browser.*
import com.vela.browser.tabs.MediaKind

internal fun MainActivity.showMediaSheet() {
    privacyPolicy.dismissSiteInfo()
    val tab = current ?: return
    val page = tab.page
    if (page == null || tab.isHome || tab.isErrorPage || tab.readerMode || tab.internalPage) {
        toast("请先打开网页")
        return
    }
    val media = page.media
    val sheet = showSheet("资源嗅探")
    val pal = sheet.pal
    val filters = LinearLayout(this)
    sheet.body.addView(filters)
    val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            (super.getView(position, convertView, parent) as TextView).apply {
                setTextColor(pal.text)
                textSize = 13f
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.MIDDLE
            }
    }
    val list = ListView(this).apply { this.adapter = adapter }
    val empty = TextView(this).apply {
        gravity = Gravity.CENTER
        setTextColor(pal.muted)
        setPadding(dp(16), dp(32), dp(16), dp(32))
    }
    sheet.body.addView(empty)
    list.emptyView = empty
    sheet.body.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
        minOf(dp(340), resources.displayMetrics.heightPixels / 2)))

    var selected: MediaKind? = null
    fun render() {
        if (media !== page.media || tab.page !== page) {
            sheet.dismiss()
            return
        }
        val groups = MediaKind.entries.associateWith { media.snapshot(it) }
        val kind = selected ?: groups.entries.firstOrNull { it.value.isNotEmpty() }?.key ?: MediaKind.VIDEO
        if (groups.getValue(kind).isNotEmpty()) selected = kind
        MediaKind.entries.forEachIndexed { i, category ->
            (filters.getChildAt(i) as TextView).apply {
                text = getString(R.string.media_count, category.label, groups.getValue(category).size)
                setTextColor(if (kind == category) pal.accent else pal.muted)
                isSelected = kind == category
            }
        }
        empty.text = if (kind == MediaKind.VIDEO) "暂未发现视频，试试播放后再查看" else "暂未发现图片"
        adapter.setNotifyOnChange(false)
        adapter.clear()
        adapter.addAll(groups.getValue(kind))
        adapter.notifyDataSetChanged()
    }
    for (kind in MediaKind.entries) {
        filters.addView(textButton(kind.label, pal.text) {
            selected = kind
            render()
            list.setSelection(0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("资源地址", text))
        toast("已复制资源地址")
    }
    filters.addView(textButton("复制本类", pal.accent) {
        val links = (0 until adapter.count).joinToString("\n") { adapter.getItem(it).orEmpty() }
        when {
            links.isEmpty() -> toast("暂无可复制的地址")
            links.length > 240000 -> toast("地址过多，请逐条复制")
            else -> copy(links)
        }
    })
    list.setOnItemClickListener { _, _, position, _ ->
        val link = adapter.getItem(position) ?: return@setOnItemClickListener
        val manifest = Uri.parse(link).lastPathSegment?.substringAfterLast('.')?.lowercase() in setOf("m3u8", "mpd")
        pickSheet(if (manifest) "视频播放清单" else selected?.label.orEmpty(), listOf(
            "复制地址" to link,
            "在新标签页打开" to null,
            (if (manifest) "下载播放清单" else "下载资源") to (if (manifest) "仅保存清单文件，不合并视频分段" else null)
        )) { action ->
            when (action) {
                0 -> copy(link)
                1 -> { sheet.dismiss(); newTab(link, tab.incognito || prefs.incognito) }
                2 -> if (tab.page === page && page.media === media) {
                    onDownloadRequest(tab, link, tab.effectiveUa(tab.url), null, null, -1)
                }
            }
        }
    }
    val update = { render() }
    page.onMediaChanged = update
    sheet.dialog.setOnDismissListener {
        if (page.onMediaChanged === update) page.onMediaChanged = null
    }
    render()
    page.scanMedia()
}
