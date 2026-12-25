package com.vela.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.vela.browser.data.Net
import com.vela.browser.data.Prefs
import com.vela.browser.data.ScriptEntry
import com.vela.browser.data.ScriptStore
import com.vela.browser.data.UrlTools
import com.vela.browser.data.UserscriptParser

class ScriptsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var scripts: ScriptStore
    private lateinit var content: LinearLayout
    private lateinit var toolbarTitle: TextView
    private lateinit var listBar: LinearLayout
    private lateinit var editorBar: LinearLayout
    private lateinit var editorView: EditText
    private var editing: ScriptEntry? = null
    private var editingNew = false
    private var siteUrl: String? = null

    companion object { private const val REQ_FILE = 301 }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        scripts = ScriptStore(this)
                
        siteUrl = intent.getStringExtra("site_url")?.takeIf { it.isNotBlank() }
        setTheme(if (isDarkTheme()) R.style.Theme_Vela_Dark else R.style.Theme_Vela_Light)
        super.onCreate(savedInstanceState)
        applySystemBars()
        val pal = palette()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pal.bg) }
        setContentView(root)
        root.applyInsets(true)

        val toolbar = buildAppToolbar("用户脚本") { handleBack() }
        toolbar.findViewWithTag<TextView>("ui_toolbar_title")?.let { toolbarTitle = it }
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(32)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // delete/save. Both live outside the scroll area so the editor keeps a fixed action bar.
        listBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.bar); setPadding(dp(8), 0, dp(8), 0)
        }
        listBar.addView(libraryBarButton("新建", pal.accent, true) { addNewScript() })
        listBar.addView(Space(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        listBar.addView(libraryBarButton("导入", pal.accent, true) { showImportMenu() })
        root.addView(listBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        editorBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.bar); setPadding(dp(8), 0, dp(8), 0); visibility = android.view.View.GONE
        }
        editorBar.addView(libraryBarButton("删除", pal.danger, true) {
            val entry = editing ?: return@libraryBarButton
            confirm("删除脚本", "确定删除「${entry.name}」及其保存的数据吗？", "删除") {
                scripts.remove(entry.id); editing = null; editingNew = false; render()
            }
        })
        editorBar.addView(Space(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        editorBar.addView(libraryBarButton("保存", pal.accent, true) {
            val entry = editing ?: return@libraryBarButton
            val code = editorView.text.toString()
            if (code.isBlank()) { toast("脚本内容不能为空"); return@libraryBarButton }
            scripts.saveEntry(entry, code)
            toast("已保存：${entry.name}")
            editing = null
            editingNew = false
            render()
        })
        root.addView(editorBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        render()
        installAppBackHandler { handleBack() }
    }

    override fun onDestroy() {
        removeAppBackHandler()
        super.onDestroy()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
        if (editing != null) {
            // A new script is only created on 保存; opening 新建 then backing out must not leave
            // a ghost template in the list.
            if (editingNew) editing?.let { scripts.remove(it.id) }
            editing = null
            editingNew = false
            render()
            return
        }
        finish()
    }

    private fun showImportMenu() {
        pickSheet("导入用户脚本", listOf(
            "从网址安装" to "输入 .user.js 的 HTTP(S) 地址",
            "从文件导入" to "选择本地用户脚本文件",
            "从剪贴板导入" to "读取剪贴板中的 ==UserScript== 文本"
        )) { i ->
            when (i) {
                0 -> installFromUrl()
                1 -> pickFile()
                else -> installFromClipboard()
            }
        }
    }

    private fun render() {
        editing?.let { renderEditor(it); return }
        toolbarTitle.text = siteUrl?.let { "作用于 ${UrlTools.host(it).ifBlank { it }} 的脚本" } ?: "用户脚本"
        listBar.visibility = android.view.View.VISIBLE
        editorBar.visibility = android.view.View.GONE
        content.setPadding(dp(8), dp(4), dp(8), dp(32))
        renderList()
    }

    private fun renderList() {
        content.removeAllViews()
        val pal = palette()
        val filterUrl = siteUrl
        val visibleScripts = if (filterUrl == null) scripts.scripts else {
            scripts.scripts.filter { UserscriptParser.matches(it, filterUrl) }
        }
        val sw = makeSwitch(prefs.scriptsEnabled, pal) { prefs.scriptsEnabled = it; render() }
        content.addView(rowView(iconCircle(R.drawable.ic_script, 38, pal.text, pal.chip, 20), "启用用户脚本", "总开关：允许在网页中运行已安装的脚本", sw),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(rowDivider())

        if (visibleScripts.isEmpty()) {
            content.addView(TextView(this).apply {
                text = if (filterUrl == null) {
                    "还没有安装用户脚本\n\n脚本使用 ==UserScript== 元数据，支持 @match、@include、@run-at、@require 以及常用 GM_* API。"
                } else {
                    "此网站没有匹配的用户脚本\n\n可通过下方「新建」编写脚本，或「导入」安装已有脚本（@match 匹配 ${UrlTools.host(filterUrl)}）。"
                }
                textSize = 14f; setTextColor(pal.muted); gravity = Gravity.CENTER; setLineSpacing(0f, 1.4f); setPadding(dp(20), dp(40), dp(20), dp(40))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        for (s in visibleScripts.toList()) {
            val toggle = makeSwitch(s.enabled, pal) { v -> scripts.setEnabled(s.id, v); }
            val del = ImageView(this).apply {
                setImageResource(R.drawable.ic_delete); setColorFilter(pal.muted)
                setPadding(dp(9), dp(9), dp(9), dp(9))
                foreground = ripple(true)
                setOnClickListener {
                    confirm("删除脚本", "确定删除「${s.name}」及其保存的数据吗？", "删除") { scripts.remove(s.id); render() }
                }
            }
            val trailing = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            trailing.addView(del, LinearLayout.LayoutParams(dp(36), dp(36)))
            trailing.addView(toggle)
            val meta = buildString {
                if (s.version.isNotBlank()) append("v${s.version} · ")
                append("@${s.runAt} · ")
                append("${s.match.size + s.include.size} 个匹配")
            }
            content.addView(rowView(iconCircle(R.drawable.ic_script, 38, if (s.enabled) pal.accent else pal.muted, pal.chip, 20), s.name, meta, trailing,
                RowOpts(onClick = { editingNew = false; editScript(s) })), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addView(TextView(this).apply {
            text = "支持 GM_getValue / GM_setValue / GM_deleteValue / GM_listValues / GM_addStyle / GM_addElement / GM_xmlhttpRequest / GM_setClipboard / GM_notification / GM_openInTab。"
            textSize = 12f; setTextColor(pal.muted); setLineSpacing(0f, 1.35f); setPadding(dp(14), dp(18), dp(14), dp(8))
        })
    }

    private fun addNewScript() {
        editingNew = true
        val entry = scripts.add(UserscriptParser.template())
        editScript(entry)
    }

    private fun editScript(entry: ScriptEntry) {
        editing = entry
        render()
    }

    private fun renderEditor(entry: ScriptEntry) {
        val pal = palette()
        toolbarTitle.text = entry.name.ifBlank { "编辑脚本" }
        listBar.visibility = android.view.View.GONE
        editorBar.visibility = android.view.View.VISIBLE
        content.removeAllViews()
        content.setPadding(0, 0, 0, 0)
        editorView = EditText(this).apply {
            setText(entry.code)
            textSize = 13f
            setTextColor(pal.text)
            setHintTextColor(pal.muted)
            hint = "// ==UserScript== …"
            background = null
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(16), dp(14), dp(16), dp(24))
            setHorizontallyScrolling(false)
            minLines = 20
            isVerticalScrollBarEnabled = true
            setLineSpacing(0f, 1.15f)
        }
        content.addView(editorView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun installFromUrl() {
        inputDialog("从网址安装脚本", "", "https://example.com/script.user.js") { text ->
            val url = text.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) { toast("请输入有效的 HTTP(S) 地址"); return@inputDialog }
            toast("正在下载脚本…")
            Thread {
                val code = Net.fetchText(url, 20000)
                runOnUiThread {
                    if (code.isNullOrBlank()) { toast("下载脚本失败"); return@runOnUiThread }
                    installCode(code)
                }
            }.start()
        }
    }

    private fun pickFile() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQ_FILE)
        } catch (_: Exception) { toast("无法打开文件选择器") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE && resultCode == RESULT_OK && data?.data != null) {
            try {
                val text = contentResolver.openInputStream(data.data!!)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return
                installCode(text)
            } catch (e: Exception) { toast("读取文件失败") }
        }
    }

    private fun installFromClipboard() {
        val cm = getSystemService(ClipboardManager::class.java)
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (text.isNullOrBlank()) { toast("剪贴板为空"); return }
        installCode(text)
    }

    private fun installCode(code: String) {
        if (!code.contains("==UserScript==")) { toast("不是有效的用户脚本（缺少 Metadata 块）"); return }
        if (scripts.scripts.any { it.code == code }) { toast("该脚本已安装"); return }
        val entry = scripts.add(code)
        toast("已安装：${entry.name}")
        render()
    }
}
