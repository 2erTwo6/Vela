package com.vela.browser.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

object UserscriptParser {
    private val metaRegex = Regex("(?s)==UserScript==(.*?)==/UserScript==")

    fun parse(code: String, entry: ScriptEntry = ScriptEntry()): ScriptEntry {
        val block = metaRegex.find(code)?.groupValues?.get(1) ?: ""
        for (rawLine in block.lines()) {
            var line = rawLine.trim()
            if (line.startsWith("//")) line = line.substring(2).trim()
            else if (line.startsWith("/*")) line = line.removePrefix("/*").trim().removeSuffix("*/").trim()
            if (line.isEmpty() || !line.startsWith("@")) continue
            val body = line.substring(1)
            val key = body.substringBefore(' ').substringBefore('\t').trim().lowercase()
            val value = body.substring(key.length).trim()
            when (key) {
                "name" -> entry.name = value.ifBlank { entry.name }
                "namespace" -> entry.namespace = value
                "version" -> entry.version = value
                "description" -> entry.description = value
                "author" -> entry.author = value
                "match" -> if (value.isNotEmpty()) entry.match.add(value)
                "exclude-match" -> if (value.isNotEmpty()) entry.excludeMatch.add(value)
                "include" -> if (value.isNotEmpty()) entry.include.add(value)
                "exclude" -> if (value.isNotEmpty()) entry.exclude.add(value)
                "run-at" -> entry.runAt = value.ifBlank { "document-end" }
                "require" -> if (value.isNotEmpty()) entry.requires.add(value)
                "grant" -> if (value.isNotEmpty()) entry.grants.add(value)
                "noframes" -> entry.noFrames = true
            }
        }
        entry.code = code
        return entry
    }

    fun matches(entry: ScriptEntry, url: String): Boolean {
        if (!entry.enabled || entry.code.isBlank()) return false
        if (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("file://")) return false
        if (entry.excludeMatch.any { UrlTools.matchPattern(it, url) }) return false
        if (entry.exclude.any { UrlTools.wildcardMatch(it, url) || url.contains(it) }) return false
        if (entry.match.any { UrlTools.matchPattern(it, url) }) return true
        if (entry.include.any { UrlTools.wildcardMatch(it, url) }) return true
        // A script with no @match/@include runs everywhere, like most simple userscripts.
        return entry.match.isEmpty() && entry.include.isEmpty()
    }

    fun template(): String = """
// ==UserScript==
// @name         新建脚本
// @namespace    vela
// @version      1.0
// @description  在这里填写脚本说明
// @match        *://*/*
// @run-at       document-end
// @grant        none
// ==/UserScript==

(function() {
    'use strict';
    // 在这里编写脚本代码
})();
""".trimIndent()
}

class ScriptStore(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("vela_scripts", Context.MODE_PRIVATE)
    private val gmSp: SharedPreferences = context.applicationContext.getSharedPreferences("vela_gm", Context.MODE_PRIVATE)
    val scripts: MutableList<ScriptEntry> = mutableListOf()

    init { load() }

    private fun load() {
        try {
            val a = JSONArray(sp.getString("scripts", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                fun arr(name: String): MutableList<String> {
                    val out = mutableListOf<String>()
                    val x = o.optJSONArray(name) ?: JSONArray()
                    for (j in 0 until x.length()) out.add(x.getString(j))
                    return out
                }
                scripts.add(ScriptEntry(
                    o.optLong("id"), o.optString("name"), o.optString("namespace"), o.optString("version"),
                    o.optString("description"), o.optString("author"), arr("match"), arr("excludeMatch"),
                    arr("include"), arr("exclude"), o.optString("runAt", "document-end"), arr("requires"),
                    arr("grants"), o.optBoolean("noFrames", false), o.optString("code"), o.optBoolean("enabled", true),
                    o.optLong("created"), o.optLong("updated")
                ))
            }
        } catch (_: Exception) { }
    }

    fun save() {
        try {
            val a = JSONArray()
            for (s in scripts) {
                val o = JSONObject()
                o.put("id", s.id); o.put("name", s.name); o.put("namespace", s.namespace); o.put("version", s.version)
                o.put("description", s.description); o.put("author", s.author)
                o.put("match", JSONArray(s.match)); o.put("excludeMatch", JSONArray(s.excludeMatch))
                o.put("include", JSONArray(s.include)); o.put("exclude", JSONArray(s.exclude))
                o.put("runAt", s.runAt); o.put("requires", JSONArray(s.requires)); o.put("grants", JSONArray(s.grants))
                o.put("noFrames", s.noFrames); o.put("code", s.code); o.put("enabled", s.enabled)
                o.put("created", s.created); o.put("updated", s.updated)
                a.put(o)
            }
            sp.edit().putString("scripts", a.toString()).apply()
        } catch (_: Exception) { }
    }

    fun add(code: String): ScriptEntry {
        val e = UserscriptParser.parse(code)
        if (e.id == 0L) e.id = System.currentTimeMillis()
        e.created = System.currentTimeMillis(); e.updated = e.created
        scripts.add(e)
        save()
        return e
    }

    fun saveEntry(entry: ScriptEntry, code: String) {
        // re-parse metadata but keep id / enabled / created
        val old = entry.copy(code = entry.code, match = entry.match, excludeMatch = entry.excludeMatch,
            include = entry.include, exclude = entry.exclude, requires = entry.requires, grants = entry.grants)
        entry.match.clear(); entry.excludeMatch.clear(); entry.include.clear(); entry.exclude.clear()
        entry.requires.clear(); entry.grants.clear()
        UserscriptParser.parse(code, entry)
        entry.enabled = old.enabled
        entry.updated = System.currentTimeMillis()
        save()
    }

    fun remove(id: Long) {
        scripts.removeAll { it.id == id }
        val e = gmSp.edit()
        for (k in gmSp.all.keys) if (k.startsWith("s${id}|")) e.remove(k)
        e.apply()
        save()
    }

    fun find(id: Long): ScriptEntry? = scripts.firstOrNull { it.id == id }

    fun setEnabled(id: Long, enabled: Boolean) {
        find(id)?.let { it.enabled = enabled; save() }
    }

    // ---- GM storage, keyed per script ----
    fun gmValues(scriptId: Long): JSONObject {
        val o = JSONObject()
        val prefix = "s$scriptId|"
        for ((k, v) in gmSp.all) {
            if (k.startsWith(prefix) && v is String) {
                try { o.put(k.substring(prefix.length), JSONObject("{\"v\":" + v + "}").get("v")) } catch (_: Exception) { o.put(k.substring(prefix.length), v) }
            }
        }
        return o
    }

    fun gmSet(scriptId: Long, key: String, jsonValue: String) {
        // jsonValue is already a JSON text (e.g. "\"abc\"" or "42"); store raw and decode when building.
        gmSp.edit().putString("s$scriptId|$key", jsonValue).apply()
    }

    fun gmDelete(scriptId: Long, key: String) {
        gmSp.edit().remove("s$scriptId|$key").apply()
    }

    fun gmRaw(scriptId: Long, key: String): String? = gmSp.getString("s$scriptId|$key", null)

    fun gmAllRaw(scriptId: Long): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val prefix = "s$scriptId|"
        for ((k, v) in gmSp.all) if (k.startsWith(prefix) && v is String) out[k.substring(prefix.length)] = v
        return out
    }
}
